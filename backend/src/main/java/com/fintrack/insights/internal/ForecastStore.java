package com.fintrack.insights.internal;

import com.fintrack.shared.Money;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Date;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Reads the nightly job's per-day expected spend ({@code forecast_day}). The API never writes it. */
@Repository
class ForecastStore {

    /** @param computedAt when the oldest row in range was computed; null when there are none */
    record Expected(Map<LocalDate, Money> byDay, Instant computedAt) {
    }

    private final JdbcTemplate jdbc;

    ForecastStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    Expected expected(UUID userId, UUID accountId, LocalDate from, LocalDate to) {
        Map<LocalDate, Money> byDay = new HashMap<>();
        Instant[] oldest = {null};
        jdbc.query("""
                select business_date, expected_spend, computed_at from forecast_day
                where user_id = ? and account_id = ? and business_date between ? and ?
                """, rs -> {
            byDay.put(rs.getDate(1).toLocalDate(), Money.of(rs.getBigDecimal(2)));
            Instant at = rs.getTimestamp(3).toInstant();
            if (oldest[0] == null || at.isBefore(oldest[0])) {
                oldest[0] = at;
            }
        }, userId, accountId, Date.valueOf(from), Date.valueOf(to));
        return new Expected(byDay, oldest[0]);
    }
}
