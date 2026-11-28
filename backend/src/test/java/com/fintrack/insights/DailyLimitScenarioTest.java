package com.fintrack.insights;

import com.fintrack.support.IntegrationTest;
import com.fintrack.support.TestUser;
import com.jayway.jsonpath.DocumentContext;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static com.fintrack.support.TestUser.expect;
import static com.fintrack.support.TestUser.json;
import static org.assertj.core.api.Assertions.assertThat;

/** SPEC §10 daily-limit and time-zone requirements, end to end through the API. */
class DailyLimitScenarioTest extends IntegrationTest {

    static final Duration DAY = Duration.ofDays(1);

    /** SPEC §4.8 worked example: opening 50,000; limit 1,500; spends 1,200 / 2,000 / 900. */
    @Test
    void workedExampleEndToEnd() throws Exception {
        TestUser user = TestUser.onboarded(mvc, "Asia/Colombo"); // 11:30 on 24 Nov local
        String acc = user.account("Personal", "SPENDING");
        user.income("60000.00");
        user.allocate(acc, "50000.00");
        user.limit(acc, "1500.00");

        user.expense(acc, "1200.00", null);
        clock.advance(DAY);
        user.expense(acc, "2000.00", null);
        clock.advance(DAY);
        user.expense(acc, "900.00", null);
        clock.advance(DAY); // 27 Nov: day 3 has ended

        DocumentContext overview = user.overview(acc);
        assertThat((String) overview.read("$.openingAmount")).isEqualTo("50000.00");
        assertThat((String) overview.read("$.spentThisPeriod")).isEqualTo("4100.00");
        assertThat((String) overview.read("$.balance")).isEqualTo("45900.00");
        assertThat((String) overview.read("$.netSavedThisPeriod")).isEqualTo("400.00");
        assertThat((String) overview.read("$.today.limit")).as("next-day limit is never adjusted").isEqualTo("1500.00");
        assertThat((String) overview.read("$.today.remaining")).isEqualTo("1500.00");
        assertThat((Integer) overview.read("$.daysLeft")).isEqualTo(4);
        assertThat((Object) overview.read("$.runway")).isNull();

        List<Map<String, Object>> days = user.ok("/api/v1/accounts/" + acc + "/day-results").read("$");
        assertThat(days).extracting(d -> d.get("date"), d -> d.get("spent"), d -> d.get("result"), d -> d.get("status"))
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple("2026-11-24", "1200.00", "300.00", "SAVED"),
                        org.assertj.core.groups.Tuple.tuple("2026-11-25", "2000.00", "-500.00", "EXCEEDED"),
                        org.assertj.core.groups.Tuple.tuple("2026-11-26", "900.00", "600.00", "SAVED"));
    }

    @Test
    void limitChangeAppliesFromTodayAndPastDaysKeepTheirLimit() throws Exception {
        TestUser user = TestUser.onboarded(mvc, "Asia/Colombo");
        String acc = user.account("Personal", "SPENDING");
        user.income("10000.00");
        user.allocate(acc, "10000.00");
        user.limit(acc, "1500.00");
        user.expense(acc, "1200.00", null);
        clock.advance(DAY);
        user.limit(acc, "1000.00");
        user.expense(acc, "1200.00", null);
        clock.advance(DAY);

        List<Map<String, Object>> days = user.ok("/api/v1/accounts/" + acc + "/day-results").read("$");
        assertThat(days).extracting(d -> d.get("limit"), d -> d.get("result"))
                .containsExactly(org.assertj.core.groups.Tuple.tuple("1500.00", "300.00"),
                        org.assertj.core.groups.Tuple.tuple("1000.00", "-200.00"));
        DocumentContext limit = user.ok("/api/v1/accounts/" + acc + "/daily-limit");
        assertThat((String) limit.read("$.amount")).isEqualTo("1000.00");
        assertThat((String) limit.read("$.effectiveFrom")).isEqualTo("2026-11-25");
        assertThat((List<?>) limit.read("$.history")).hasSize(2);
    }

    @Test
    void excludedExpensesReduceBalanceButNotTheDayResult() throws Exception {
        TestUser user = TestUser.onboarded(mvc, "Asia/Colombo");
        String acc = user.account("Personal", "SPENDING");
        user.income("20000.00");
        user.allocate(acc, "20000.00");
        user.limit(acc, "1500.00");
        user.expense(acc, "500.00", null);
        user.expense(acc, "8000.00", null, true);

        DocumentContext today = user.overview(acc);
        assertThat((String) today.read("$.today.spent")).isEqualTo("500.00");
        assertThat((String) today.read("$.today.status")).isEqualTo("SAVED");
        assertThat((String) today.read("$.spentThisPeriod")).isEqualTo("8500.00");
        assertThat((String) today.read("$.balance")).isEqualTo("11500.00");

        clock.advance(DAY);
        assertThat((String) user.ok("/api/v1/accounts/" + acc + "/day-results").read("$[0].result")).isEqualTo("1000.00");
    }

    @Test
    void editingOrDeletingAPastDayExpenseRecomputesThatDay() throws Exception {
        TestUser user = TestUser.onboarded(mvc, "Asia/Colombo");
        String acc = user.account("Personal", "SPENDING");
        user.income("10000.00");
        user.allocate(acc, "10000.00");
        user.limit(acc, "1500.00");
        String expense = user.expense(acc, "1200.00", null);
        clock.advance(DAY);
        String dayResults = "/api/v1/accounts/" + acc + "/day-results";
        assertThat((String) user.ok(dayResults).read("$[0].status")).isEqualTo("SAVED");

        String edited = expect(user.put("/api/v1/expenses/" + expense, json("accountId", acc, "amount", "1600.00",
                "categoryId", user.category("Food"))), 200).read("$.id");
        assertThat((String) user.ok(dayResults).read("$[0].result")).isEqualTo("-100.00");
        assertThat((String) user.ok(dayResults).read("$[0].status")).isEqualTo("EXCEEDED");
        assertThat(user.balance(acc)).isEqualTo("8400.00");

        expect(user.delete("/api/v1/expenses/" + edited), 204);
        assertThat((String) user.ok(dayResults).read("$[0].result")).isEqualTo("1500.00");
        assertThat(user.balance(acc)).isEqualTo("10000.00");
        assertThat((String) user.overview(acc).read("$.netSavedThisPeriod")).isEqualTo("1500.00");
    }

    @Test
    void expensesAt2330And0030InColomboLandOnDifferentBusinessDates() throws Exception {
        clock.set(Instant.parse("2026-11-26T03:00:00Z")); // 08:30 on 26 Nov in Colombo
        TestUser user = TestUser.onboarded(mvc, "Asia/Colombo");
        String acc = user.account("Personal", "SPENDING");
        String late = user.expense(acc, "10.00", "2026-11-25T23:30:00+05:30");
        String early = user.expense(acc, "20.00", "2026-11-26T00:30:00+05:30");
        assertThat((String) user.ok("/api/v1/expenses/" + late).read("$.businessDate")).isEqualTo("2026-11-25");
        assertThat((String) user.ok("/api/v1/expenses/" + early).read("$.businessDate")).isEqualTo("2026-11-26");
        // The same instants are one calendar day earlier for a user in UTC−8.
        TestUser la = TestUser.onboarded(mvc, "America/Los_Angeles");
        String l = la.account("Personal", "SPENDING");
        String laLate = la.expense(l, "10.00", "2026-11-25T23:30:00+05:30");
        assertThat((String) la.ok("/api/v1/expenses/" + laLate).read("$.businessDate")).isEqualTo("2026-11-25");
        String laEarly = la.expense(l, "10.00", "2026-11-26T00:30:00+05:30");
        assertThat((String) la.ok("/api/v1/expenses/" + laEarly).read("$.businessDate")).isEqualTo("2026-11-25");
    }

    @Test
    void dayCloseHappensAtEachUsersOwnMidnight() throws Exception {
        TestUser colombo = TestUser.onboarded(mvc, "Asia/Colombo");     // 24 Nov 11:30 local (UTC+5:30)
        TestUser la = TestUser.onboarded(mvc, "America/Los_Angeles");   // 23 Nov 22:00 local (UTC−8)
        String c = colombo.account("Personal", "SPENDING");
        String l = la.account("Personal", "SPENDING");
        colombo.limit(c, "1500.00");
        la.limit(l, "1500.00");

        clock.set(Instant.parse("2026-11-24T19:00:00Z")); // Colombo 25 Nov 00:30, LA 24 Nov 11:00
        assertThat(dates(colombo, c)).containsExactly("2026-11-24");
        assertThat(dates(la, l)).containsExactly("2026-11-23");

        clock.set(Instant.parse("2026-11-25T08:30:00Z")); // LA 25 Nov 00:30
        assertThat(dates(la, l)).containsExactly("2026-11-23", "2026-11-24");
    }

    private static List<String> dates(TestUser user, String acc) throws Exception {
        return user.ok("/api/v1/accounts/" + acc + "/day-results?from=2026-11-01&to=2026-11-30").read("$[*].date");
    }
}
