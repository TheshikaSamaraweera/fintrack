package com.fintrack.insights.internal;

import com.fintrack.shared.Money;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@Repository
class AnomalyStore {

    enum Scope { DAY, WEEK }

    enum Label { EXPECTED, ONE_TIME }

    /** @param businessDate the day (DAY) or the week's first day (WEEK) */
    record Alert(UUID id, UUID userId, UUID accountId, UUID categoryId, Scope scope, LocalDate businessDate,
                 Money observed, Money baseline, BigDecimal ratio, String message, Label label, Instant createdAt) {
    }

    private static final String COLUMNS = "id, user_id, account_id, category_id, scope, business_date, observed, "
            + "baseline, ratio, message, label, created_at";

    private static final RowMapper<Alert> MAPPER = (rs, i) -> new Alert(rs.getObject("id", UUID.class),
            rs.getObject("user_id", UUID.class), rs.getObject("account_id", UUID.class),
            rs.getObject("category_id", UUID.class), Scope.valueOf(rs.getString("scope")),
            rs.getDate("business_date").toLocalDate(), Money.of(rs.getBigDecimal("observed")),
            Money.of(rs.getBigDecimal("baseline")), rs.getBigDecimal("ratio"), rs.getString("message"),
            rs.getString("label") == null ? null : Label.valueOf(rs.getString("label")),
            rs.getTimestamp("created_at").toInstant());

    private final JdbcTemplate jdbc;

    AnomalyStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** @return true if inserted; false if this account/category/scope/date already has an alert */
    boolean insertIfAbsent(Alert a) {
        return jdbc.update("insert into anomaly_alert (" + COLUMNS + ") values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)"
                        + " on conflict (account_id, category_id, scope, business_date, source) do nothing",
                a.id(), a.userId(), a.accountId(), a.categoryId(), a.scope().name(), Date.valueOf(a.businessDate()),
                a.observed().amount(), a.baseline().amount(), a.ratio(), a.message(),
                a.label() == null ? null : a.label().name(), Timestamp.from(a.createdAt())) == 1;
    }

    Optional<Alert> find(UUID userId, UUID id) {
        return jdbc.query("select " + COLUMNS + " from anomaly_alert where id = ? and user_id = ?", MAPPER, id, userId)
                .stream().findFirst();
    }

    /** Newest first. {@code accountId} null = all accounts. */
    List<Alert> list(UUID userId, LocalDate from, LocalDate to, UUID accountId) {
        return jdbc.query("select " + COLUMNS + " from anomaly_alert where user_id = ? and business_date between ? and ?"
                        + " and (?::uuid is null or account_id = ?::uuid)"
                        + " order by business_date desc, created_at desc, id", MAPPER, userId, Date.valueOf(from),
                Date.valueOf(to), accountId, accountId);
    }

    void label(UUID userId, UUID id, Label label, Instant now) {
        jdbc.update("update anomaly_alert set label = ?, labeled_at = ? where id = ? and user_id = ?",
                label == null ? null : label.name(), label == null ? null : Timestamp.from(now), id, userId);
    }

    /** Dates (day or week start) whose alert for this category was labeled "One-time". */
    Set<LocalDate> oneTimeDates(UUID accountId, UUID categoryId, Scope scope) {
        return new HashSet<>(jdbc.query("""
                        select business_date from anomaly_alert
                        where account_id = ? and category_id = ? and scope = ? and label = 'ONE_TIME'
                        """, (rs, i) -> rs.getDate(1).toLocalDate(), accountId, categoryId, scope.name()));
    }
}
