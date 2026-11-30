package com.fintrack.insights;

import com.fintrack.support.IntegrationTest;
import com.fintrack.support.TestUser;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static com.fintrack.support.TestUser.expect;
import static com.fintrack.support.TestUser.json;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * SPEC §4.10 summaries: weekly and monthly snapshots equal a live computation, rebuild after a past edit;
 * heatmap, daily view, isolation.
 *
 * <p>Account limit 1,000 from Tue 24 Nov: 24th spends 500 (Food 300 + Transport 200), 25th 1,500, then nothing.
 */
class SummariesApiTest extends IntegrationTest {

    static final Instant NOV_25 = Instant.parse("2026-11-25T06:00:00Z");
    static final Instant NOV_30 = Instant.parse("2026-11-30T06:00:00Z"); // Monday: closes the week of 23 Nov
    static final Instant DEC_1 = Instant.parse("2026-12-01T06:00:00Z");

    @Autowired
    JdbcTemplate jdbc;

    @Test
    void weeklyAndMonthlySummaries() throws Exception {
        TestUser user = TestUser.onboarded(mvc, "Asia/Colombo");
        String acc = user.account("Personal", "SPENDING");
        user.limit(acc, "1000.00");
        user.income("10000.00");
        user.allocate(acc, "7000.00");
        user.expense(acc, "Food", "300.00", null);
        user.expense(acc, "Transport", "200.00", null);
        clock.set(NOV_25);
        String big = user.expense(acc, "Food", "1500.00", null);

        var live = user.ok("/api/v1/insights/weekly?accountId=" + acc);
        assertThat((Boolean) live.read("$.closed")).isFalse();
        assertThat((String) live.read("$.summary.weekStart")).isEqualTo("2026-11-23");
        assertThat((String) live.read("$.summary.accounts[0].days[2].spent")).as("today, live").isEqualTo("1500.00");
        assertThat((Object) live.read("$.summary.accounts[0].days[2].status")).isNull();

        clock.set(NOV_30);
        var week = user.ok("/api/v1/insights/weekly?weekStart=2026-11-26");
        assertThat((Boolean) week.read("$.closed")).isTrue();
        assertThat((String) week.read("$.summary.weekStart")).as("aligned to the week start").isEqualTo("2026-11-23");
        assertThat((String) week.read("$.summary.totalSpent")).isEqualTo("2000.00");
        assertThat((String) week.read("$.summary.netResult")).isEqualTo("4000.00");
        assertThat((Integer) week.read("$.summary.savedDays")).isEqualTo(5);
        assertThat((Integer) week.read("$.summary.exceededDays")).isEqualTo(1);
        assertThat((List<String>) week.read("$.summary.accounts[0].days[*].status"))
                .containsExactly(null, "SAVED", "EXCEEDED", "SAVED", "SAVED", "SAVED", "SAVED");
        assertThat((List<String>) week.read("$.summary.topCategories[*].name")).containsExactly("Food", "Transport");
        assertThat((Object) week.read("$.summary.topCategories[0].changePercent")).isNull();

        // The snapshot is what a live computation gives.
        String snapshot = user.ok("/api/v1/insights/weekly?weekStart=2026-11-23&accountId=" + acc).jsonString();
        jdbc.update("delete from period_summary where scope = 'WEEK' and account_id = ?::uuid", acc);
        assertThat(user.ok("/api/v1/insights/weekly?weekStart=2026-11-23&accountId=" + acc).jsonString())
                .isEqualTo(snapshot);
        assertThat((List<String>) user.ok("/api/v1/notifications").read("$.items[*].type")).contains("WEEKLY_SUMMARY");

        // Editing a day in a closed week rebuilds its snapshot.
        expect(user.put("/api/v1/expenses/" + big, json("accountId", acc, "amount", "500.00", "categoryId",
                user.category("Food"))), 200);
        var rebuilt = user.ok("/api/v1/insights/weekly?weekStart=2026-11-23");
        assertThat((Integer) rebuilt.read("$.summary.savedDays")).isEqualTo(6);
        assertThat((String) rebuilt.read("$.summary.totalSpent")).isEqualTo("1000.00");

        clock.set(DEC_1);
        var month = user.ok("/api/v1/insights/monthly?month=2026-11");
        assertThat((Boolean) month.read("$.closed")).isTrue();
        assertThat((String) month.read("$.summary.totals.income")).isEqualTo("10000.00");
        assertThat((String) month.read("$.summary.totals.allocated")).isEqualTo("7000.00");
        assertThat((String) month.read("$.summary.totals.spent")).isEqualTo("1000.00");
        assertThat((String) month.read("$.summary.totals.saved")).isEqualTo("6000.00"); // 500 + 500 + 5 × 1,000
        assertThat((String) month.read("$.summary.totals.poolChange")).isEqualTo("3000.00");
        assertThat((String) month.read("$.summary.accounts[0].allocated")).isEqualTo("7000.00");
        assertThat((String) month.read("$.summary.bestDay.date")).isEqualTo("2026-11-26");
        assertThat((String) month.read("$.summary.worstDay.result")).isEqualTo("500.00");
        assertThat((List<String>) month.read("$.summary.trend[*].month"))
                .containsExactly("2026-06", "2026-07", "2026-08", "2026-09", "2026-10", "2026-11");
        assertThat((String) month.read("$.summary.trend[5].spent")).isEqualTo("1000.00");
        assertThat((List<String>) month.read("$.summary.categories[*].amount")).containsExactly("800.00", "200.00");

        String monthSnapshot = user.ok("/api/v1/insights/monthly?month=2026-11").jsonString();
        jdbc.update("delete from period_summary where scope = 'MONTH'");
        assertThat(user.ok("/api/v1/insights/monthly?month=2026-11").jsonString()).isEqualTo(monthSnapshot);
        assertThat((List<String>) user.ok("/api/v1/notifications").read("$.items[*].type")).contains("MONTHLY_SUMMARY");
    }

    @Test
    void heatmapAndDailyView() throws Exception {
        TestUser user = TestUser.onboarded(mvc, "Asia/Colombo");
        String acc = user.account("Personal", "SPENDING");
        user.limit(acc, "1000.00");
        user.income("5000.00");
        user.allocate(acc, "5000.00");
        user.expense(acc, "Food", "500.00", null);
        clock.set(NOV_25);
        user.expense(acc, "Food", "1900.00", null);
        clock.set(Instant.parse("2026-11-27T06:00:00Z"));

        var heat = user.ok("/api/v1/insights/heatmap?month=2026-11&accountId=" + acc);
        List<Map<String, Object>> days = heat.read("$.days");
        assertThat(days).hasSize(30);
        assertThat(days.get(22).get("kind")).isEqualTo("NO_LIMIT");        // 23 Nov, before the account
        assertThat(days.get(23)).containsEntry("kind", "SAVED").containsEntry("intensity", 2);    // +500
        assertThat(days.get(24)).containsEntry("kind", "EXCEEDED").containsEntry("intensity", 4); // −900
        assertThat(days.get(25)).containsEntry("kind", "SAVED").containsEntry("intensity", 4);    // +1,000
        assertThat(days.get(26).get("kind")).isEqualTo("TODAY");
        assertThat(days.get(27).get("kind")).isEqualTo("FUTURE");

        var daily = user.ok("/api/v1/insights/daily?date=2026-11-24&accountId=" + acc);
        assertThat((Boolean) daily.read("$.closed")).isTrue();
        assertThat((String) daily.read("$.status")).isEqualTo("SAVED");
        assertThat((String) daily.read("$.result")).isEqualTo("500.00");
        assertThat((String) daily.read("$.categories[0].name")).isEqualTo("Food");
        var today = user.ok("/api/v1/insights/daily?accountId=" + acc);
        assertThat((String) today.read("$.date")).isEqualTo("2026-11-27");
        assertThat((Object) today.read("$.status")).isNull();
    }

    @Test
    void summariesAreIsolatedPerUser() throws Exception {
        TestUser alice = TestUser.onboarded(mvc, "Asia/Colombo");
        TestUser bob = TestUser.onboarded(mvc, "Asia/Colombo");
        String acc = alice.account("Personal", "SPENDING");
        expect(bob.get("/api/v1/insights/weekly?accountId=" + acc), 404);
        expect(bob.get("/api/v1/insights/heatmap?accountId=" + acc), 404);
        expect(bob.get("/api/v1/insights/daily?accountId=" + acc), 404);
        expect(bob.get("/api/v1/insights/anomalies?accountId=" + acc), 404);
        assertThat((List<?>) bob.ok("/api/v1/insights/weekly").read("$.summary.accounts")).isEmpty();
        expect(bob.get("/api/v1/insights/monthly?month=nope"), 400);
    }
}
