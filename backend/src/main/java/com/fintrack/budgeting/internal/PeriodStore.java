package com.fintrack.budgeting.internal;

import com.fintrack.budgeting.PeriodStatus;
import com.fintrack.budgeting.PeriodView;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.YearMonth;
import java.util.Optional;
import java.util.UUID;

@Repository
class PeriodStore {

    private static final RowMapper<PeriodView> MAPPER = (rs, i) -> new PeriodView(rs.getObject("id", UUID.class),
            YearMonth.parse(rs.getString("year_month")), PeriodStatus.valueOf(rs.getString("status")));

    private final JdbcTemplate jdbc;

    PeriodStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    Optional<PeriodView> find(UUID userId, YearMonth ym) {
        return jdbc.query("select id, year_month, status from period where user_id = ? and year_month = ?",
                MAPPER, userId, ym.toString()).stream().findFirst();
    }

    Optional<PeriodView> findOpen(UUID userId) {
        return jdbc.query("select id, year_month, status from period where user_id = ? and status = 'OPEN'",
                MAPPER, userId).stream().findFirst();
    }

    Optional<PeriodView> latest(UUID userId) {
        return jdbc.query("select id, year_month, status from period where user_id = ? order by year_month desc limit 1",
                MAPPER, userId).stream().findFirst();
    }

    /** When the user's first period was opened; day closes start from that day. */
    Optional<Instant> firstOpenedAt(UUID userId) {
        return jdbc.query("select opened_at from period where user_id = ? order by year_month limit 1",
                (rs, i) -> rs.getTimestamp(1).toInstant(), userId).stream().findFirst();
    }

    PeriodView open(UUID userId, YearMonth ym, Instant now) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into period (id, user_id, year_month, status, opened_at) values (?, ?, ?, 'OPEN', ?)",
                id, userId, ym.toString(), Timestamp.from(now));
        return new PeriodView(id, ym, PeriodStatus.OPEN);
    }

    void close(UUID periodId, Instant now) {
        jdbc.update("update period set status = 'CLOSED', closed_at = ? where id = ?", Timestamp.from(now), periodId);
    }
}
