package com.fintrack.mlbatch;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.Date;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Runs the jobs end to end against PostgreSQL migrated with the backend's own Flyway files: one user with
 * 120 days of history (and a big Food day yesterday), one user with only 10 days.
 */
@Testcontainers
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class MlJobsDatabaseTest {

    @Container
    static final PostgreSQLContainer<?> PG = new PostgreSQLContainer<>("postgres:16-alpine");

    static final ZoneId ZONE = ZoneId.of("Asia/Colombo");
    /** 07:00 in Colombo on 20 Nov 2026, when the nightly workflow runs. */
    static final Clock CLOCK = Clock.fixed(Instant.parse("2026-11-20T01:30:00Z"), ZoneOffset.UTC);
    static final LocalDate TODAY = LocalDate.of(2026, 11, 20);

    final UUID user = UUID.randomUUID();
    final UUID account = UUID.randomUUID();
    final UUID food = UUID.randomUUID();
    final UUID transport = UUID.randomUUID();
    final UUID newUser = UUID.randomUUID();
    final UUID newAccount = UUID.randomUUID();

    @BeforeAll
    void migrateAndSeed() throws SQLException {
        Flyway.configure().dataSource(PG.getJdbcUrl(), PG.getUsername(), PG.getPassword())
                .locations("filesystem:" + Path.of("../backend/src/main/resources/db/migration").toAbsolutePath())
                .load().migrate();
        try (Connection db = connect()) {
            seedUser(db, user, account, 120);
            seedUser(db, newUser, newAccount, 10);
            exec(db, "insert into category values (?, ?, 'Food', 'utensils', 0, false, now())", food, user);
            exec(db, "insert into category values (?, ?, 'Transport', 'bus', 1, false, now())", transport, user);
            Random random = new Random(1);
            String[] foodNotes = {"lunch", "rice and curry", "kottu", "dinner", "coffee"};
            String[] busNotes = {"bus fare", "pickme ride", "train ticket"};
            for (LocalDate d = TODAY.minusDays(120); d.isBefore(TODAY); d = d.plusDays(1)) {
                boolean weekend = d.getDayOfWeek().getValue() >= 6;
                int foodAmount = d.equals(TODAY.minusDays(1)) ? 4000
                        : weekend ? 1000 + random.nextInt(400) : 600 + random.nextInt(250);
                expense(db, user, account, food, foodAmount, d, foodNotes[random.nextInt(foodNotes.length)]);
                if (!weekend) {
                    expense(db, user, account, transport, 250 + random.nextInt(150), d,
                            busNotes[random.nextInt(busNotes.length)]);
                }
                if (d.getDayOfMonth() == 25) {
                    exec(db, "insert into journal (id, user_id, type, business_date, occurred_at, period_id, created_at)"
                            + " values (?, ?, 'INCOME', ?, ?, ?, now())", UUID.randomUUID(), user, Date.valueOf(d),
                            Timestamp.from(d.atTime(9, 0).atZone(ZONE).toInstant()), UUID.randomUUID());
                }
            }
            UUID newFood = UUID.randomUUID();
            exec(db, "insert into category values (?, ?, 'Food', 'utensils', 0, false, now())", newFood, newUser);
            for (LocalDate d = TODAY.minusDays(10); d.isBefore(TODAY); d = d.plusDays(1)) {
                expense(db, newUser, newAccount, newFood, 700, d, "lunch");
            }
        }
    }

    @Test
    void nightlyTrainRunsAllJobsAndIsSafeToRepeat() throws SQLException {
        var out = new ByteArrayOutputStream();
        assertThat(train(out)).as(out.toString()).isZero();

        try (Connection db = connect()) {
            // Category model: the user's own words, and accuracy on the newest 20% of notes.
            assertThat(count(db, "select count(*) from category_token_stats where user_id = ? and token = 'kottu'"
                    + " and category_id = ?", user, food)).isEqualTo(1);
            assertThat(count(db, "select count(*) from category_prior where user_id = ?", user)).isEqualTo(2);
            assertThat(metric(db, "train-category", "accuracy")).isEqualTo("1.0");

            // Anomaly model only for the account with 90+ days.
            assertThat(count(db, "select count(*) from ml_model where account_id = ?", account)).isEqualTo(1);
            assertThat(count(db, "select count(*) from ml_model where account_id = ?", newAccount)).isZero();

            // Yesterday's 4,000 Food (a Thursday) is flagged and explained in plain numbers.
            List<String> alerts = strings(db, "select message from anomaly_alert where account_id = ? and source = 'ML'",
                    account);
            assertThat(TODAY.minusDays(1).getDayOfWeek()).isEqualTo(DayOfWeek.THURSDAY);
            assertThat(alerts).anySatisfy(m -> assertThat(m).startsWith("Food on Thursday was 4,000 — "));
            assertThat(strings(db, "select model_version from anomaly_alert where source = 'ML'"))
                    .allSatisfy(v -> assertThat(v).isEqualTo("ocsvm-v1-20261120"));

            // Forecast for every day left in November, for both accounts (10 days is too few: none).
            assertThat(count(db, "select count(*) from forecast_day where account_id = ?", account)).isEqualTo(11);
            assertThat(count(db, "select count(*) from forecast_day where account_id = ? and business_date = ?",
                    account, Date.valueOf(TODAY))).isEqualTo(1);
            assertThat(count(db, "select count(*) from forecast_day where account_id = ?", newAccount)).isZero();
            assertThat(new BigDecimal(metric(db, "forecast", "mae"))).isPositive();
            assertThat(metric(db, "forecast", "naiveMae")).isNotEqualTo("null");

            assertThat(strings(db, "select job || ':' || status from ml_run order by job")).containsExactlyInAnyOrder(
                    "train-category:SUCCESS", "train-anomaly:SUCCESS", "score-anomaly:SUCCESS", "forecast:SUCCESS");
        }

        int alertsBefore;
        try (Connection db = connect()) {
            alertsBefore = count(db, "select count(*) from anomaly_alert");
        }
        assertThat(train(new ByteArrayOutputStream())).isZero();
        try (Connection db = connect()) {
            assertThat(count(db, "select count(*) from anomaly_alert")).isEqualTo(alertsBefore);
            assertThat(count(db, "select count(*) from ml_model")).isEqualTo(1);
            assertThat(count(db, "select count(*) from forecast_day where account_id = ?", account)).isEqualTo(11);
            assertThat(count(db, "select count(*) from ml_run where status = 'SUCCESS'")).isEqualTo(8);
        }
    }

    private int train(ByteArrayOutputStream out) {
        return MlBatch.run(new String[]{"train"}, Map.of("ML_DATABASE_URL", PG.getJdbcUrl(),
                "ML_DATABASE_USERNAME", PG.getUsername(), "ML_DATABASE_PASSWORD", PG.getPassword()), CLOCK,
                new PrintStream(out), new PrintStream(out));
    }

    private void seedUser(Connection db, UUID id, UUID accountId, int days) throws SQLException {
        exec(db, "insert into app_user values (?, ?, 'x', now())", id, id + "@test.local");
        exec(db, "insert into profile (user_id, display_name, currency, time_zone, onboarded_at, updated_at)"
                + " values (?, 'T', 'LKR', ?, now(), now())", id, ZONE.getId());
        exec(db, "insert into account (id, user_id, name, type, color, icon, created_at)"
                + " values (?, ?, 'Daily', 'SPENDING', '#000000', 'wallet', now())", accountId, id);
        exec(db, "insert into daily_limit_rule values (?, ?, 2500.00, ?, now())", UUID.randomUUID(), accountId,
                Date.valueOf(TODAY.minusDays(days)));
    }

    private static void expense(Connection db, UUID user, UUID account, UUID category, int amount, LocalDate d,
                                String note) throws SQLException {
        exec(db, "insert into expense_detail (journal_id, user_id, account_id, category_id, amount, business_date,"
                        + " occurred_at, note) values (?, ?, ?, ?, ?, ?, ?, ?)", UUID.randomUUID(), user, account,
                category, BigDecimal.valueOf(amount), Date.valueOf(d),
                Timestamp.from(d.atTime(12, 0).atZone(ZONE).toInstant()), note);
    }

    private static Connection connect() throws SQLException {
        return DriverManager.getConnection(PG.getJdbcUrl(), PG.getUsername(), PG.getPassword());
    }

    private static void exec(Connection db, String sql, Object... args) throws SQLException {
        try (PreparedStatement ps = db.prepareStatement(sql)) {
            for (int i = 0; i < args.length; i++) {
                ps.setObject(i + 1, args[i]);
            }
            ps.executeUpdate();
        }
    }

    private static List<String> strings(Connection db, String sql, Object... args) throws SQLException {
        try (PreparedStatement ps = db.prepareStatement(sql)) {
            for (int i = 0; i < args.length; i++) {
                ps.setObject(i + 1, args[i]);
            }
            List<String> out = new ArrayList<>();
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.add(rs.getString(1));
                }
            }
            return out;
        }
    }

    private static int count(Connection db, String sql, Object... args) throws SQLException {
        return Integer.parseInt(strings(db, sql, args).get(0));
    }

    private static String metric(Connection db, String job, String name) throws SQLException {
        return strings(db, "select metrics ->> ? from ml_run where job = ? order by started_at desc limit 1", name,
                job).get(0);
    }
}
