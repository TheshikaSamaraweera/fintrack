package com.fintrack.insights.internal;

import com.fintrack.insights.DayResult;
import com.fintrack.insights.DayStatus;
import com.fintrack.shared.Money;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

@Repository
class DayResultStore {

    private final JdbcTemplate jdbc;

    DayResultStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    void upsert(UUID userId, UUID accountId, DayResult r, Instant now) {
        jdbc.update("""
                        insert into day_result (account_id, user_id, business_date, limit_amount, spent, result, status, computed_at)
                        values (?, ?, ?, ?, ?, ?, ?, ?)
                        on conflict (account_id, business_date) do update
                           set limit_amount = excluded.limit_amount, spent = excluded.spent, result = excluded.result,
                               status = excluded.status, computed_at = excluded.computed_at
                        """, accountId, userId, Date.valueOf(r.date()), r.limit().amount(), r.spent().amount(),
                r.result().amount(), r.status().name(), Timestamp.from(now));
    }

    void delete(UUID userId, UUID accountId, LocalDate date) {
        jdbc.update("delete from day_result where user_id = ? and account_id = ? and business_date = ?",
                userId, accountId, Date.valueOf(date));
    }

    List<DayResult> list(UUID userId, UUID accountId, LocalDate from, LocalDate to) {
        return jdbc.query("""
                        select business_date, limit_amount, spent, result, status from day_result
                        where user_id = ? and account_id = ? and business_date between ? and ?
                        order by business_date
                        """, (rs, i) -> new DayResult(rs.getDate(1).toLocalDate(), Money.of(rs.getBigDecimal(2)),
                        Money.of(rs.getBigDecimal(3)), Money.of(rs.getBigDecimal(4)), DayStatus.valueOf(rs.getString(5))),
                userId, accountId, Date.valueOf(from), Date.valueOf(to));
    }

    Money netResult(UUID userId, UUID accountId, LocalDate from, LocalDate to) {
        return Money.of(jdbc.queryForObject("""
                select coalesce(sum(result), 0) from day_result
                where user_id = ? and account_id = ? and business_date between ? and ?
                """, java.math.BigDecimal.class, userId, accountId, Date.valueOf(from), Date.valueOf(to)));
    }

    /** Every closed day of every account of the user, oldest first, by account (for streaks). */
    java.util.Map<UUID, List<DayResult>> allByAccount(UUID userId) {
        java.util.Map<UUID, List<DayResult>> out = new java.util.HashMap<>();
        jdbc.query("""
                select account_id, business_date, limit_amount, spent, result, status from day_result
                where user_id = ? order by account_id, business_date
                """, rs -> {
            out.computeIfAbsent(rs.getObject(1, UUID.class), k -> new java.util.ArrayList<>()).add(new DayResult(
                    rs.getDate(2).toLocalDate(), Money.of(rs.getBigDecimal(3)), Money.of(rs.getBigDecimal(4)),
                    Money.of(rs.getBigDecimal(5)), DayStatus.valueOf(rs.getString(6))));
        }, userId);
        return out;
    }
}
