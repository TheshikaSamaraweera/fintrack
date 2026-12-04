package com.fintrack.insights;

import com.fintrack.support.IntegrationTest;
import com.fintrack.support.TestUser;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.sql.Date;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.fintrack.support.TestUser.expect;
import static com.fintrack.support.TestUser.json;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * ML alerts written by the nightly batch (SPEC §11 Phase 4): merged with the rule alert for the same day,
 * labeled together, and notified once when the rules didn't already raise them.
 */
class MlAlertsApiTest extends IntegrationTest {

    static final LocalDate YESTERDAY = LocalDate.of(2026, 11, 23);

    @Autowired
    JdbcTemplate jdbc;

    @Test
    void mergesNotifiesAndLabelsTogether() throws Exception {
        TestUser user = TestUser.onboarded(mvc, "Asia/Colombo");
        String account = user.account("Daily", "SPENDING");
        String food = user.category("Food");
        String transport = user.category("Transport");
        UUID ruleId = alert(account, food, "RULE", "Food on Monday was 3,600 — 2.8× your usual Monday (≈ 1,300).");
        alert(account, food, "ML", "Food on Monday was 3,600 — 2.8× your usual Monday (≈ 1,300).");
        UUID mlOnly = alert(account, transport, "ML", "Transport on Monday was 900 — 2.5× your usual Monday (≈ 360).");

        List<Map<String, Object>> alerts = user.ok("/api/v1/insights/anomalies?accountId=" + account).read("$");
        assertThat(alerts).hasSize(2);
        Map<String, Object> merged = alerts.stream().filter(a -> a.get("categoryId").equals(food)).findFirst()
                .orElseThrow();
        assertThat(merged.get("id")).isEqualTo(ruleId.toString());
        assertThat(merged.get("sources")).isEqualTo(List.of("RULE", "ML"));
        Map<String, Object> modelOnly = alerts.stream().filter(a -> a.get("categoryId").equals(transport))
                .findFirst().orElseThrow();
        assertThat(modelOnly.get("id")).isEqualTo(mlOnly.toString());
        assertThat(modelOnly.get("sources")).isEqualTo(List.of("ML"));

        // The next tick notifies the ML-only alert, once; the merged one was notified by the rules already.
        user.tick();
        user.tick();
        List<String> bodies = user.ok("/api/v1/notifications").read("$.items[?(@.type == 'ANOMALY')].body");
        assertThat(bodies).containsExactly("Transport on Monday was 900 — 2.5× your usual Monday (≈ 360).");

        // "One-time" on the merged alert labels both rows (both stay out of future baselines).
        var labeled = expect(user.post("/api/v1/insights/anomalies/" + ruleId + "/label", json("label", "ONE_TIME")),
                200);
        assertThat((String) labeled.read("$.label")).isEqualTo("ONE_TIME");
        assertThat((List<String>) labeled.read("$.sources")).containsExactly("RULE", "ML");
        assertThat(jdbc.queryForList("select label from anomaly_alert where account_id = ?::uuid and category_id = ?::uuid",
                String.class, account, food)).containsOnly("ONE_TIME");
    }

    @Test
    void oldMlAlertsAreNotNotified() throws Exception {
        TestUser user = TestUser.onboarded(mvc, "Asia/Colombo");
        String account = user.account("Daily", "SPENDING");
        alert(account, user.category("Food"), "ML", "old", YESTERDAY.minusDays(10));
        user.tick();
        assertThat(user.notificationTypes()).doesNotContain("ANOMALY");
        assertThat(jdbc.queryForObject("select count(*) from anomaly_alert where notified_at is null", Integer.class))
                .isZero();
    }

    private UUID alert(String account, String category, String source, String message) {
        return alert(account, category, source, message, YESTERDAY);
    }

    private UUID alert(String account, String category, String source, String message, LocalDate day) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into anomaly_alert (id, user_id, account_id, category_id, scope, business_date, observed, baseline,
                    ratio, message, source, created_at, model_version, notified_at)
                select ?, user_id, id, ?::uuid, 'DAY', ?, 3600, 1300, 2.77, ?, ?, ?, ?, ? from account where id = ?::uuid
                """, id, category, Date.valueOf(day), message, source, Timestamp.from(START),
                source.equals("ML") ? "ocsvm-test" : null, source.equals("RULE") ? Timestamp.from(START) : null,
                account);
        return id;
    }
}
