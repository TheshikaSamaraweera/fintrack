package com.fintrack.mlbatch;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

/**
 * Plain JDBC over the API's schema. Reads only what the jobs need; writes only the ML tables
 * ({@code ml_model}, {@code forecast_day}, {@code category_token_stats}, {@code category_prior}, {@code ml_run})
 * and ML rows of {@code anomaly_alert}. Every query is scoped by user or account.
 */
final class Store {

    record User(UUID id, ZoneId zone) {
    }

    /** A live expense that counts against the daily limit. */
    record Expense(UUID categoryId, BigDecimal amount, LocalDate date) {
    }

    record Note(UUID categoryId, String note) {
    }

    record StoredModel(String version, double threshold, byte[] payload, String featureStats) {
    }

    record Alert(UUID userId, UUID accountId, UUID categoryId, LocalDate date, BigDecimal observed,
                 BigDecimal baseline, BigDecimal ratio, String message, String modelVersion, Instant createdAt) {
    }

    private final Connection db;

    Store(Connection db) {
        this.db = db;
    }

    Connection connection() {
        return db;
    }

    List<User> users() throws SQLException {
        return list("select user_id, time_zone from profile order by user_id",
                rs -> new User(rs.getObject(1, UUID.class), ZoneId.of(rs.getString(2))));
    }

    /** Active accounts with daily limits (SPENDING, FAMILY): the only ones with anomalies and forecasts. */
    List<UUID> limitAccounts(UUID userId) throws SQLException {
        return list("select id from account where user_id = ? and not archived and type in ('SPENDING', 'FAMILY')"
                + " order by sort_order, created_at", rs -> rs.getObject(1, UUID.class), userId);
    }

    /** Live, limit-counting expenses of the account up to {@code through}, oldest first. */
    List<Expense> limitExpenses(UUID userId, UUID accountId, LocalDate through) throws SQLException {
        return list("""
                select category_id, amount, business_date from expense_detail
                where user_id = ? and account_id = ? and reversed_at is null and not excluded_from_limit
                  and business_date <= ?
                order by business_date, occurred_at, journal_id
                """, rs -> new Expense(rs.getObject(1, UUID.class), rs.getBigDecimal(2),
                rs.getDate(3).toLocalDate()), userId, accountId, Date.valueOf(through));
    }

    /** Daily limit rules by start date (a null amount means "no limit from then on"). */
    TreeMap<LocalDate, Optional<BigDecimal>> limitRules(UUID accountId) throws SQLException {
        TreeMap<LocalDate, Optional<BigDecimal>> rules = new TreeMap<>();
        for (Object[] r : list("select effective_from, amount from daily_limit_rule where account_id = ?",
                rs -> new Object[]{rs.getDate(1).toLocalDate(), rs.getBigDecimal(2)}, accountId)) {
            rules.put((LocalDate) r[0], Optional.ofNullable((BigDecimal) r[1]));
        }
        return rules;
    }

    /** Business dates of the user's income journals that were not reversed. */
    List<LocalDate> incomeDates(UUID userId) throws SQLException {
        return list("""
                select j.business_date from journal j
                where j.user_id = ? and j.type = 'INCOME'
                  and not exists (select 1 from journal r where r.reversal_of = j.id)
                """, rs -> rs.getDate(1).toLocalDate(), userId);
    }

    /** Category/day pairs the user labeled "One-time": left out of training and baselines. */
    Set<String> oneTimeDays(UUID accountId) throws SQLException {
        return new HashSet<>(list("""
                select category_id, business_date from anomaly_alert
                where account_id = ? and scope = 'DAY' and label = 'ONE_TIME'
                """, rs -> key(rs.getObject(1, UUID.class), rs.getDate(2).toLocalDate()), accountId));
    }

    static String key(UUID categoryId, LocalDate date) {
        return categoryId + "@" + date;
    }

    Map<UUID, String> categoryNames(UUID userId) throws SQLException {
        Map<UUID, String> names = new HashMap<>();
        for (Object[] r : list("select id, name from category where user_id = ?",
                rs -> new Object[]{rs.getObject(1, UUID.class), rs.getString(2)}, userId)) {
            names.put((UUID) r[0], (String) r[1]);
        }
        return names;
    }

    /** Live expenses with a note, oldest first. */
    List<Note> notes(UUID userId) throws SQLException {
        return list("""
                select category_id, note from expense_detail
                where user_id = ? and reversed_at is null and note is not null and btrim(note) <> ''
                order by occurred_at, journal_id
                """, rs -> new Note(rs.getObject(1, UUID.class), rs.getString(2)), userId);
    }

    void replaceCategoryStats(UUID userId, NaiveBayes nb) throws SQLException {
        update("delete from category_token_stats where user_id = ?", userId);
        update("delete from category_prior where user_id = ?", userId);
        try (PreparedStatement ps = db.prepareStatement(
                "insert into category_token_stats (user_id, token, category_id, count) values (?, ?, ?, ?)")) {
            for (Map.Entry<String, Map<UUID, Integer>> t : nb.counts().entrySet()) {
                for (Map.Entry<UUID, Integer> c : t.getValue().entrySet()) {
                    ps.setObject(1, userId);
                    ps.setString(2, t.getKey());
                    ps.setObject(3, c.getKey());
                    ps.setInt(4, c.getValue());
                    ps.addBatch();
                }
            }
            ps.executeBatch();
        }
        try (PreparedStatement ps = db.prepareStatement(
                "insert into category_prior (user_id, category_id, docs) values (?, ?, ?)")) {
            for (Map.Entry<UUID, Integer> c : nb.priors().entrySet()) {
                ps.setObject(1, userId);
                ps.setObject(2, c.getKey());
                ps.setInt(3, c.getValue());
                ps.addBatch();
            }
            ps.executeBatch();
        }
    }

    void saveModel(UUID userId, UUID accountId, AnomalyModel m, Instant at) throws SQLException {
        update("""
                insert into ml_model (account_id, user_id, model_version, trained_at, threshold, payload, feature_stats)
                values (?, ?, ?, ?, ?, ?, ?::jsonb)
                on conflict (account_id) do update set model_version = excluded.model_version,
                    trained_at = excluded.trained_at, threshold = excluded.threshold, payload = excluded.payload,
                    feature_stats = excluded.feature_stats
                """, accountId, userId, m.version(), Timestamp.from(at), m.threshold(), m.toBytes(),
                m.scaler().toJson());
    }

    /** Drops models of accounts that are no longer eligible (archived, deleted, retyped). */
    void deleteModelsExcept(UUID userId, List<UUID> keep) throws SQLException {
        update("delete from ml_model where user_id = ? and not (account_id = any (?))", userId,
                db.createArrayOf("uuid", keep.toArray()));
    }

    Optional<StoredModel> model(UUID userId, UUID accountId) throws SQLException {
        return list("select model_version, threshold, payload, feature_stats::text from ml_model"
                        + " where account_id = ? and user_id = ?",
                rs -> new StoredModel(rs.getString(1), rs.getDouble(2), rs.getBytes(3), rs.getString(4)),
                accountId, userId).stream().findFirst();
    }

    /** @return true if written; false when this account/category/day already has an ML alert */
    boolean insertAlert(Alert a) throws SQLException {
        return update("""
                insert into anomaly_alert (id, user_id, account_id, category_id, scope, business_date, observed,
                    baseline, ratio, message, label, source, created_at, model_version)
                values (?, ?, ?, ?, 'DAY', ?, ?, ?, ?, ?, null, 'ML', ?, ?)
                on conflict (account_id, category_id, scope, business_date, source) do nothing
                """, UUID.randomUUID(), a.userId(), a.accountId(), a.categoryId(), Date.valueOf(a.date()),
                a.observed(), a.baseline(), a.ratio(), a.message(), Timestamp.from(a.createdAt()),
                a.modelVersion()) == 1;
    }

    void replaceForecast(UUID userId, UUID accountId, LocalDate first, List<BigDecimal> expected, String version,
                         Instant at) throws SQLException {
        update("delete from forecast_day where account_id = ? and user_id = ?", accountId, userId);
        try (PreparedStatement ps = db.prepareStatement("""
                insert into forecast_day (account_id, user_id, business_date, expected_spend, model_version, computed_at)
                values (?, ?, ?, ?, ?, ?)
                """)) {
            for (int i = 0; i < expected.size(); i++) {
                ps.setObject(1, accountId);
                ps.setObject(2, userId);
                ps.setDate(3, Date.valueOf(first.plusDays(i)));
                ps.setBigDecimal(4, expected.get(i));
                ps.setString(5, version);
                ps.setTimestamp(6, Timestamp.from(at));
                ps.addBatch();
            }
            ps.executeBatch();
        }
    }

    /** Forecasts of accounts that no longer qualify are removed so the API doesn't show stale numbers. */
    void deleteForecastsExcept(UUID userId, List<UUID> keep) throws SQLException {
        update("delete from forecast_day where user_id = ? and not (account_id = any (?))", userId,
                db.createArrayOf("uuid", keep.toArray()));
    }

    UUID startRun(String job, Instant at) throws SQLException {
        UUID id = UUID.randomUUID();
        update("insert into ml_run (id, job, started_at, status) values (?, ?, ?, 'RUNNING')", id, job,
                Timestamp.from(at));
        return id;
    }

    void finishRun(UUID id, String status, String metricsJson, Instant at) throws SQLException {
        update("update ml_run set status = ?, metrics = ?::jsonb, finished_at = ? where id = ?", status, metricsJson,
                Timestamp.from(at), id);
    }

    @FunctionalInterface
    interface RowReader<T> {
        T read(ResultSet rs) throws SQLException;
    }

    private <T> List<T> list(String sql, RowReader<T> reader, Object... args) throws SQLException {
        try (PreparedStatement ps = db.prepareStatement(sql)) {
            bind(ps, args);
            try (ResultSet rs = ps.executeQuery()) {
                List<T> out = new ArrayList<>();
                while (rs.next()) {
                    out.add(reader.read(rs));
                }
                return out;
            }
        }
    }

    private int update(String sql, Object... args) throws SQLException {
        try (PreparedStatement ps = db.prepareStatement(sql)) {
            bind(ps, args);
            return ps.executeUpdate();
        }
    }

    private static void bind(PreparedStatement ps, Object[] args) throws SQLException {
        for (int i = 0; i < args.length; i++) {
            ps.setObject(i + 1, args[i]);
        }
    }
}
