package com.fintrack.insights;

import com.fintrack.support.IntegrationTest;
import com.fintrack.support.TestUser;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.sql.Date;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The account overview's month-end projection from the nightly forecast (SPEC §11 Phase 4). Today is
 * Tue 24 Nov 2026 in Colombo, so 7 days are left (24–30).
 */
class ForecastOverviewTest extends IntegrationTest {

    static final LocalDate TODAY = LocalDate.of(2026, 11, 24);

    @Autowired
    JdbcTemplate jdbc;

    @Test
    void projectsLiveFromTheNightlyForecast() throws Exception {
        TestUser user = TestUser.onboarded(mvc, "Asia/Colombo");
        String account = user.account("Daily", "SPENDING");
        user.limit(account, "2000.00");
        user.income("20000.00");
        user.allocate(account, "12000.00");
        user.expense(account, "Food", "1500.00", null);

        assertThat((Object) user.overview(account).read("$.forecast")).isNull(); // no nightly run yet

        forecast(account, "1000.00", Duration.ofHours(4));
        var f = user.overview(account);
        // Spent 1,500; today's 1,000 is already passed; 6 more days × 1,000.
        assertThat((String) f.read("$.forecast.projectedSpend")).isEqualTo("7500.00");
        assertThat((String) f.read("$.forecast.projectedBalance")).isEqualTo("4500.00");
        assertThat((Object) f.read("$.forecast.overspendBy")).isNull();

        // A new expense moves the projection at once, without waiting for the next night.
        user.expense(account, "Food", "6000.00", null);
        var after = user.overview(account);
        assertThat((String) after.read("$.forecast.projectedSpend")).isEqualTo("13500.00");
        assertThat((String) after.read("$.forecast.projectedBalance")).isEqualTo("-1500.00");
        assertThat((String) after.read("$.forecast.overspendBy")).isEqualTo("1500.00");
    }

    @Test
    void hidesStaleForecasts() throws Exception {
        TestUser user = TestUser.onboarded(mvc, "Asia/Colombo");
        String account = user.account("Daily", "SPENDING");
        forecast(account, "1000.00", Duration.ofDays(4));
        assertThat((Object) user.overview(account).read("$.forecast")).isNull();
    }

    private void forecast(String account, String perDay, Duration age) {
        jdbc.update("delete from forecast_day where account_id = ?::uuid", account);
        for (LocalDate d = TODAY; !d.isAfter(LocalDate.of(2026, 11, 30)); d = d.plusDays(1)) {
            jdbc.update("""
                    insert into forecast_day (account_id, user_id, business_date, expected_spend, model_version, computed_at)
                    select id, user_id, ?, ?::numeric, 'hw-test', ? from account where id = ?::uuid
                    """, Date.valueOf(d), perDay, Timestamp.from(START.minus(age)), account);
        }
    }
}
