package com.fintrack.demo;

import com.fintrack.support.Api;
import com.fintrack.support.IntegrationTest;
import com.fintrack.support.MutableClock;
import com.jayway.jsonpath.DocumentContext;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Phase 2 acceptance (SPEC §11): the seeded demo dataset (100 days since Phase 4) produces correct summaries,
 * at least one specific anomaly message, and goal projections. Runs the seeder over real HTTP with a movable clock.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "app.auth.rate-limit-per-minute=10000")
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(IntegrationTest.Config.class)
class DemoDatasetTest {

    static final Instant NOW = Instant.parse("2026-11-30T06:00:00Z"); // Mon 30 Nov, 11:30 in Colombo

    @Autowired
    DemoSeeder seeder;

    @Autowired
    MutableClock clock;

    @Autowired
    MockMvc mvc;

    @LocalServerPort
    int port;

    @Test
    void demoDataProducesSummariesAnomaliesAndProjections() throws Exception {
        clock.set(NOW);
        String email = "demo-" + System.nanoTime() + "@fintrack.local";
        DemoSeeder.Result result = seeder.seed("http://localhost:" + port, email, "demo-password-123");
        assertThat(result.created()).isTrue();
        assertThat(result.firstDay()).hasToString("2026-08-22");
        assertThat(result.lastDay()).hasToString("2026-11-29");
        assertThat(result.expenses()).isGreaterThan(250);
        assertThat(clock.instant()).as("clock back to the present").isEqualTo(NOW);
        assertThat(seeder.seed("http://localhost:" + port, email, "demo-password-123").created())
                .as("idempotent").isFalse();

        String bearer = login(email);
        List<Map<String, Object>> accounts = fetch(bearer, "/api/v1/accounts").read("$");
        String daily = accounts.stream().filter(a -> a.get("name").equals("Daily spending")).findFirst().orElseThrow()
                .get("id").toString();

        // Anomalies: specific, number-based messages.
        List<String> messages = fetch(bearer, "/api/v1/insights/anomalies?from=2026-10-01&to=2026-11-29")
                .read("$[*].message");
        assertThat(messages).anyMatch(m -> m.startsWith("Food on Saturday was 3,600 — ") && m.contains("× your usual Saturday (≈ "));
        assertThat(messages).anyMatch(m -> m.startsWith("Shopping on ") && m.contains("usually nothing"));
        assertThat(messages).anyMatch(m -> m.startsWith("Entertainment on ") && m.contains(" was 2,400 — "));
        assertThat(messages).anyMatch(m -> m.startsWith("Transport this week is ") && m.contains("% higher than your 4-week average"));

        // Monthly summary for October (closed): one salary, one template; totals agree with each other.
        DocumentContext october = fetch(bearer, "/api/v1/insights/monthly?month=2026-10");
        assertThat((Boolean) october.read("$.closed")).isTrue();
        assertThat((String) october.read("$.summary.totals.income")).isEqualTo("180000.00");
        assertThat((String) october.read("$.summary.totals.allocated")).isEqualTo("165000.00");
        BigDecimal spent = new BigDecimal((String) october.read("$.summary.totals.spent"));
        List<String> categoryAmounts = october.read("$.summary.categories[*].amount");
        assertThat(categoryAmounts.stream().map(BigDecimal::new).reduce(BigDecimal.ZERO, BigDecimal::add))
                .isEqualByComparingTo(spent);
        assertThat(new BigDecimal((String) october.read("$.summary.trend[5].spent"))).isEqualByComparingTo(spent);
        assertThat((Object) october.read("$.summary.bestDay")).isNotNull();
        assertThat((List<?>) october.read("$.summary.goals")).hasSize(1);

        // Weekly summary for the last full week: 7 closed days per account.
        DocumentContext week = fetch(bearer, "/api/v1/insights/weekly?weekStart=2026-11-23&accountId=" + daily);
        assertThat((Boolean) week.read("$.closed")).isTrue();
        int saved = week.read("$.summary.savedDays");
        int exceeded = week.read("$.summary.exceededDays");
        assertThat(saved + exceeded).isBetween(6, 7);
        assertThat((List<?>) week.read("$.anomalies")).isNotEmpty();

        // Heatmap for November: every past day has a result.
        List<String> kinds = fetch(bearer, "/api/v1/insights/heatmap?month=2026-11&accountId=" + daily)
                .read("$.days[*].kind");
        assertThat(kinds.subList(0, 29)).allMatch(k -> k.equals("SAVED") || k.equals("EXCEEDED"));
        assertThat(kinds.get(29)).isEqualTo("TODAY");

        // Goal projection from real contributions (allocations + accepted sweep prompts).
        DocumentContext goals = fetch(bearer, "/api/v1/goals");
        assertThat(new BigDecimal((String) goals.read("$[0].projection.saved"))).isGreaterThan(new BigDecimal("20000"));
        assertThat((String) goals.read("$[0].projection.projectedDate")).isNotNull();
        assertThat((String) goals.read("$[0].projection.pace")).isIn("ON_TRACK", "AHEAD", "BEHIND");
        String goalId = goals.read("$[0].id");
        List<String> historyTypes = fetch(bearer, "/api/v1/goals/" + goalId).read("$.history[*].type");
        assertThat(historyTypes).contains("ALLOCATION", "GOAL_CONTRIBUTION");

        List<String> notificationTypes = fetch(bearer, "/api/v1/notifications?limit=100").read("$.items[*].type");
        assertThat(notificationTypes).contains("ANOMALY", "WEEKLY_SUMMARY", "MONTHLY_SUMMARY", "GOAL_MILESTONE",
                "BILL_DUE", "FD_MATURITY");

        // Phase 3: bills confirmed through the API, one waiting, a template, a fixed deposit near maturity.
        List<String> confirmed = fetch(bearer, "/api/v1/recurring-dues?status=CONFIRMED").read("$[*].name");
        assertThat(confirmed).containsOnly("Electricity").hasSizeGreaterThanOrEqualTo(2);
        assertThat((List<String>) fetch(bearer, "/api/v1/recurring-dues").read("$[*].name")).containsExactly("Internet");
        assertThat((List<?>) fetch(bearer, "/api/v1/allocation-templates").read("$")).hasSize(1);
        List<Integer> daysToMaturity = fetch(bearer, "/api/v1/accounts").read("$[?(@.type == 'FIXED_DEPOSIT')].fd.daysToMaturity");
        assertThat(daysToMaturity).containsExactly(5);
        assertThat((List<?>) fetch(bearer, "/api/v1/streaks").read("$")).hasSize(2);

        // Phase 4: notes the category model can learn from (the nightly job itself runs in ml-batch).
        List<String> notes = fetch(bearer, "/api/v1/accounts/" + daily + "/expenses?limit=50").read("$.items[*].note");
        assertThat(notes).contains("concert tickets").allMatch(n -> n != null && !n.isBlank());
        assertThat((String) fetch(bearer, "/api/v1/categories/suggest?note=kottu").read("$.source")).isEqualTo("KEYWORD");
    }

    private String login(String email) throws Exception {
        String body = mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(Api.credentials(email, "demo-password-123"))).andReturn().getResponse().getContentAsString();
        return "Bearer " + JsonPath.read(body, "$.accessToken");
    }

    private DocumentContext fetch(String bearer, String url) throws Exception {
        var response = mvc.perform(get(url).header("Authorization", bearer)).andReturn().getResponse();
        assertThat(response.getStatus()).as(url + ": " + response.getContentAsString()).isEqualTo(200);
        return JsonPath.parse(response.getContentAsString());
    }
}
