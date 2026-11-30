package com.fintrack.goals;

import com.fintrack.support.IntegrationTest;
import com.fintrack.support.TestUser;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static com.fintrack.support.TestUser.expect;
import static com.fintrack.support.TestUser.json;
import static org.assertj.core.api.Assertions.assertThat;

/** SPEC §4.9 SWEEP_TO_GOAL and §4.12 sweep-to-goal suggestions. */
class SweepToGoalTest extends IntegrationTest {

    static final Instant NOV_30 = Instant.parse("2026-11-30T06:00:00Z");
    static final Instant DEC_1 = Instant.parse("2026-12-01T06:00:00Z");

    @Test
    void monthCloseSweepsLeftoversIntoAGoal() throws Exception {
        clock.set(NOV_30);
        TestUser user = TestUser.onboarded(mvc, "Asia/Colombo");
        user.income("3000.00");
        String goal = user.goal("Holiday", "1000.00");
        String gone = user.goal("Gone", "1000.00");
        String toGoal = user.account("ToGoal", "SPENDING", "SWEEP_TO_GOAL", goal);
        String toGone = user.account("ToGone", "SPENDING", "SWEEP_TO_GOAL", gone);
        user.allocate(toGoal, "1000.00");
        user.allocate(toGone, "500.00");
        user.expense(toGoal, "200.00", null);
        // Archive the second goal (used, then emptied): its sweep must carry forward instead.
        user.contribute(gone, "pool", "10.00");
        user.withdraw(gone, "pool", "10.00");
        expect(user.delete("/api/v1/goals/" + gone), 204);

        clock.set(DEC_1);
        assertThat(user.balance(toGoal)).isEqualTo("0.00");
        assertThat(user.balance(toGone)).as("archived goal → carried").isEqualTo("500.00");
        var detail = user.ok("/api/v1/goals/" + goal);
        assertThat((String) detail.read("$.goal.projection.saved")).isEqualTo("800.00");
        assertThat((String) detail.read("$.history[0].type")).isEqualTo("SWEEP");
        assertThat((String) detail.read("$.history[0].businessDate")).isEqualTo("2026-11-30");
        assertThat((List<Integer>) detail.read("$.milestones[*].percent")).containsExactly(25, 50, 75);
    }

    @Test
    void savedDaysSuggestMovingTheMoneyToTheTopGoal() throws Exception {
        TestUser user = TestUser.onboarded(mvc, "Asia/Colombo"); // Tue 24 Nov, 11:30 local
        String acc = user.account("Personal", "SPENDING");
        user.limit(acc, "1000.00");
        user.income("10000.00");
        user.allocate(acc, "5000.00");
        String first = user.goal("First", "50000.00");
        String second = user.goal("Second", "50000.00");
        user.expense(acc, "300.00", null);

        clock.set(Instant.parse("2026-11-25T06:00:00Z"));
        List<String> ids = user.ok("/api/v1/sweep-suggestions").read("$[*].id");
        assertThat(ids).hasSize(1);
        var s = user.ok("/api/v1/sweep-suggestions");
        assertThat((String) s.read("$[0].amount")).isEqualTo("700.00");
        assertThat((String) s.read("$[0].goalId")).isEqualTo(first);
        assertThat((String) s.read("$[0].businessDate")).isEqualTo("2026-11-24");
        assertThat((String) s.read("$[0].expiresOn")).isEqualTo("2026-11-27");
        assertThat((String) s.read("$[0].message")).isEqualTo(
                "You saved 700.00 yesterday in Personal. Move it to First?");
        user.expense(acc, "1200.00", null); // 25 Nov exceeded → no suggestion

        clock.set(Instant.parse("2026-11-26T06:00:00Z"));
        assertThat((List<?>) user.ok("/api/v1/sweep-suggestions").read("$")).hasSize(1);

        // "Change goal" → Second
        String id = ids.get(0);
        var accepted = expect(user.post("/api/v1/sweep-suggestions/" + id + "/accept", json("goalId", second)), 200);
        assertThat((String) accepted.read("$.status")).isEqualTo("ACCEPTED");
        assertThat((String) accepted.read("$.goalId")).isEqualTo(second);
        assertThat(user.balance(acc)).isEqualTo("2800.00");
        assertThat((String) user.ok("/api/v1/goals/" + second).read("$.goal.projection.saved")).isEqualTo("700.00");
        var again = expect(user.post("/api/v1/sweep-suggestions/" + id + "/accept", null), 200);
        assertThat((String) again.read("$.journalId")).isEqualTo(accepted.read("$.journalId"));
        assertThat(user.balance(acc)).as("accepting twice moves money once").isEqualTo("2800.00");
        assertThat((String) expect(user.post("/api/v1/sweep-suggestions/" + id + "/dismiss", null), 409)
                .read("$.code")).isEqualTo("SUGGESTION_NOT_PENDING");
        assertThat((List<?>) user.ok("/api/v1/sweep-suggestions").read("$")).isEmpty();
    }

    @Test
    void suggestionsExpireAfterThreeDaysAndCanBeDismissed() throws Exception {
        TestUser user = TestUser.onboarded(mvc, "Asia/Colombo");
        String acc = user.account("Personal", "SPENDING");
        user.limit(acc, "1000.00");
        user.income("10000.00");
        user.allocate(acc, "5000.00");
        user.goal("Goal", "50000.00");

        clock.set(Instant.parse("2026-11-25T06:00:00Z"));
        String forNov24 = user.ok("/api/v1/sweep-suggestions").read("$[0].id");

        clock.set(Instant.parse("2026-11-28T06:00:00Z")); // 24 + 3 = 27 → expired
        List<String> dates = user.ok("/api/v1/sweep-suggestions").read("$[*].businessDate");
        assertThat(dates).containsExactly("2026-11-27", "2026-11-26", "2026-11-25");
        assertThat((String) expect(user.post("/api/v1/sweep-suggestions/" + forNov24 + "/accept", null), 409)
                .read("$.code")).isEqualTo("SUGGESTION_NOT_PENDING");

        String latest = user.ok("/api/v1/sweep-suggestions").read("$[0].id");
        var dismissed = expect(user.post("/api/v1/sweep-suggestions/" + latest + "/dismiss", null), 200);
        assertThat((String) dismissed.read("$.status")).isEqualTo("DISMISSED");
        expect(user.post("/api/v1/sweep-suggestions/" + latest + "/dismiss", null), 200);
        assertThat((List<?>) user.ok("/api/v1/sweep-suggestions").read("$")).hasSize(2);

        TestUser other = TestUser.onboarded(mvc, "Asia/Colombo");
        expect(other.post("/api/v1/sweep-suggestions/" + latest + "/accept", null), 404);
    }

    @Test
    void noGoalMeansNoSuggestion() throws Exception {
        TestUser user = TestUser.onboarded(mvc, "Asia/Colombo");
        String acc = user.account("Personal", "SPENDING");
        user.limit(acc, "1000.00");
        clock.set(Instant.parse("2026-11-25T06:00:00Z"));
        assertThat((List<?>) user.ok("/api/v1/sweep-suggestions").read("$")).isEmpty();
    }
}
