package com.fintrack.insights;

import com.fintrack.support.Api;
import com.fintrack.support.IntegrationTest;
import com.fintrack.support.TestUser;
import org.junit.jupiter.api.Test;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;

import static com.fintrack.support.TestUser.expect;
import static com.fintrack.support.TestUser.json;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * SPEC §4.11 end to end through day and week close: the learning gate, a specific daily message, the weekly
 * check, and "One-time" labels leaving a week out of later baselines.
 *
 * <p>Six weeks from Mon 1 June 2026. Main: Food 500 every day (2,000 on Sat 4 July), Transport on Mondays
 * 1,000 for four weeks, then 3,000 (week 5) and 1,500 (week 6). Sparse: the same Mondays only (5–6 days of
 * data, so it never passes the learning gate).
 */
class AnomalyDetectionTest extends IntegrationTest {

    static final ZoneId COLOMBO = ZoneId.of("Asia/Colombo");
    static final LocalDate JUNE_1 = LocalDate.of(2026, 6, 1);
    static final LocalDate WEEK_5 = LocalDate.of(2026, 6, 29);
    static final LocalDate WEEK_6 = LocalDate.of(2026, 7, 6);

    @Test
    void detectsSpikesAfterTheLearningGateAndHonoursOneTimeLabels() throws Exception {
        clock.set(at(JUNE_1, 8));
        TestUser user = TestUser.onboarded(mvc, "Asia/Colombo");
        String main = user.account("Main", "SPENDING");
        String sparse = user.account("Sparse", "SPENDING");
        user.limit(main, "1000.00");
        user.limit(sparse, "1000.00");
        user.income("200000.00");
        user.allocate(main, "100000.00");
        user.allocate(sparse, "50000.00");

        for (LocalDate day = JUNE_1; day.isBefore(WEEK_6.plusDays(7)); day = day.plusDays(1)) {
            clock.set(at(day, 20));
            user.expense(main, "Food", day.equals(LocalDate.of(2026, 7, 4)) ? "2000.00" : "500.00", null);
            if (day.getDayOfWeek() == DayOfWeek.MONDAY) {
                String transport = day.equals(WEEK_5) ? "3000.00" : day.equals(WEEK_6) ? "1500.00" : "1000.00";
                user.expense(main, "Transport", transport, null);
                user.expense(sparse, "Transport", transport, null);
            }
            if (day.equals(JUNE_1.plusDays(9))) {
                var learning = user.overview(main);
                assertThat((Integer) learning.read("$.learning.days")).isEqualTo(10);
                assertThat((Boolean) learning.read("$.learning.ready")).isFalse();
            }
            if (day.equals(WEEK_6)) {
                // Week 5 closed this morning: label its Transport week alert "One-time".
                String id = weeklyAlert(user, main, "Transport", WEEK_5).get("id").toString();
                var labeled = expect(user.post("/api/v1/insights/anomalies/" + id + "/label",
                        json("label", "ONE_TIME")), 200);
                assertThat((String) labeled.read("$.label")).isEqualTo("ONE_TIME");
            }
        }
        clock.set(at(WEEK_6.plusDays(7), 8)); // closes Sun 12 July and week 6

        assertThat((Boolean) user.overview(main).read("$.learning.ready")).isTrue();
        List<String> messages = user.ok("/api/v1/insights/anomalies?from=2026-06-01&to=2026-07-12&accountId=" + main)
                .read("$[*].message");
        assertThat(messages).contains(
                "Food on Saturday was 2,000 — 4.0× your usual Saturday (≈ 500).",
                "Transport this week is 200% higher than your 4-week average (3,000 vs 1,000).");

        // Without the label, weeks 2–5 average 1,500 and week 6 (1,500) wouldn't be flagged.
        assertThat(weeklyAlert(user, main, "Transport", WEEK_6).get("message"))
                .isEqualTo("Transport this week is 50% higher than your 4-week average (1,500 vs 1,000).");

        assertThat((List<?>) user.ok("/api/v1/insights/anomalies?from=2026-06-01&to=2026-07-12&accountId=" + sparse)
                .read("$")).as("learning gate: Sparse has only 6 days with expenses").isEmpty();
        assertThat((Integer) user.overview(sparse).read("$.learning.days")).isEqualTo(6);

        List<String> types = user.ok("/api/v1/notifications?limit=100").read("$.items[*].type");
        assertThat(types).contains("ANOMALY");

        expect(user.post("/api/v1/insights/anomalies/" + java.util.UUID.randomUUID() + "/label",
                json("label", "EXPECTED")), 404);
        TestUser other = TestUser.onboarded(mvc, "Asia/Colombo");
        assertThat((List<?>) other.ok("/api/v1/insights/anomalies?from=2026-06-01&to=2026-07-12").read("$")).isEmpty();
    }

    @Test
    void sensitivityIsAProfileSetting() throws Exception {
        TestUser user = TestUser.onboarded(mvc, "Asia/Colombo");
        assertThat((String) user.ok("/api/v1/profile").read("$.anomalySensitivity")).isEqualTo("NORMAL");
        String body = Api.profileJson("Test", "LKR", "Asia/Colombo").replace("}", ",\"anomalySensitivity\":\"HIGH\"}");
        assertThat((String) expect(user.put("/api/v1/profile", body), 200).read("$.anomalySensitivity"))
                .isEqualTo("HIGH");
        // Omitting it keeps the current value.
        assertThat((String) expect(user.put("/api/v1/profile", Api.profileJson("Test", "LKR", "Asia/Colombo")), 200)
                .read("$.anomalySensitivity")).isEqualTo("HIGH");
    }

    private static Map<String, Object> weeklyAlert(TestUser user, String account, String category, LocalDate week)
            throws Exception {
        List<Map<String, Object>> found = user.ok("/api/v1/insights/anomalies?from=" + week + "&to=" + week.plusDays(6)
                        + "&accountId=" + account)
                .read("$[?(@.scope == 'WEEK' && @.categoryName == '" + category + "' && @.businessDate == '" + week
                        + "')]");
        assertThat(found).as("weekly %s alert for %s", category, week).hasSize(1);
        return found.get(0);
    }

    private static Instant at(LocalDate day, int hour) {
        return day.atTime(hour, 0).atZone(COLOMBO).toInstant();
    }
}
