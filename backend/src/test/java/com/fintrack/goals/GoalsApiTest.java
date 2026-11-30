package com.fintrack.goals;

import com.fintrack.support.IntegrationTest;
import com.fintrack.support.TestUser;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import static com.fintrack.support.TestUser.expect;
import static com.fintrack.support.TestUser.json;
import static org.assertj.core.api.Assertions.assertThat;

/** SPEC §4.12 goals API: CRUD, contributions/withdrawals, milestones, delete rules, idempotency, isolation. */
class GoalsApiTest extends IntegrationTest {

    @Test
    void createsAGoalWithDerivedValues() throws Exception {
        TestUser user = TestUser.onboarded(mvc, "Asia/Colombo"); // today 2026-11-24
        var created = expect(user.post("/api/v1/goals", json("name", "Laptop", "icon", "target",
                "targetAmount", "120000.00", "targetDate", "2027-05-24")), 201);
        assertThat((String) created.read("$.status")).isEqualTo("ACTIVE");
        assertThat((Integer) created.read("$.priority")).isEqualTo(1);
        assertThat((String) created.read("$.projection.saved")).isEqualTo("0.00");
        assertThat((String) created.read("$.projection.remaining")).isEqualTo("120000.00");
        assertThat((String) created.read("$.projection.requiredPerMonth")).isEqualTo("20000.00");
        assertThat((String) created.read("$.projection.pace")).isEqualTo("NOT_ENOUGH_DATA");

        var errors = expect(user.post("/api/v1/goals", json("name", "", "targetAmount", "-1", "targetDate",
                "2026-11-24")), 400);
        assertThat((Map<String, String>) errors.read("$.errors")).containsKeys("name", "targetAmount");
        var past = expect(user.post("/api/v1/goals", json("name", "Trip", "targetAmount", "10.00", "targetDate",
                "2026-11-24")), 400);
        assertThat((String) past.read("$.errors.targetDate")).isEqualTo("Choose a date after today");
        var dup = expect(user.post("/api/v1/goals", json("name", "laptop", "targetAmount", "10.00")), 400);
        assertThat((String) dup.read("$.errors.name")).contains("already");

        String second = user.goal("Trip", "50000.00");
        assertThat((Integer) user.ok("/api/v1/goals/" + second).read("$.goal.priority")).isEqualTo(2);
    }

    @Test
    void contributesFromPoolOrAccountAndWithdraws() throws Exception {
        TestUser user = TestUser.onboarded(mvc, "Asia/Colombo");
        String acc = user.account("Personal", "SPENDING");
        user.income("10000.00");
        user.allocate(acc, "3000.00");
        String goal = user.goal("Bike", "20000.00");

        user.contribute(goal, "pool", "5000.00");
        user.contribute(goal, acc, "1000.00");
        assertThat(user.pool()).isEqualTo("2000.00");
        assertThat(user.balance(acc)).isEqualTo("2000.00");

        var tooMuchPool = expect(user.post("/api/v1/goals/" + goal + "/contributions",
                json("from", "pool", "amount", "2000.01")), 422);
        assertThat((String) tooMuchPool.read("$.code")).isEqualTo("INSUFFICIENT_POOL");
        var tooMuchAccount = expect(user.post("/api/v1/goals/" + goal + "/contributions",
                json("from", acc, "amount", "2000.01")), 422);
        assertThat((String) tooMuchAccount.read("$.code")).isEqualTo("INSUFFICIENT_BALANCE");

        var withdrawal = expect(user.post("/api/v1/goals/" + goal + "/withdrawals", json("to", acc, "amount",
                "500.00")), 201);
        assertThat((String) withdrawal.read("$.from")).isEqualTo("goal:" + goal);
        assertThat((String) withdrawal.read("$.to")).isEqualTo(acc);
        assertThat(user.balance(acc)).isEqualTo("2500.00");
        assertThat((String) expect(user.post("/api/v1/goals/" + goal + "/withdrawals", json("to", "pool", "amount",
                "5500.01")), 422).read("$.code")).isEqualTo("INSUFFICIENT_BALANCE");

        var detail = user.ok("/api/v1/goals/" + goal);
        assertThat((String) detail.read("$.goal.projection.saved")).isEqualTo("5500.00");
        assertThat((Integer) detail.read("$.goal.projection.progressPercent")).isEqualTo(27);
        List<String> amounts = detail.read("$.history[*].amount");
        assertThat(amounts).containsExactly("-500.00", "1000.00", "5000.00");
        assertThat((String) detail.read("$.history[2].counterparty")).isEqualTo("pool");
        // 5,500 net in the last 30 days → 183.33/day; 14,500 remaining → ⌈14500 × 30 / 5500⌉ = 80 days
        assertThat((String) detail.read("$.goal.contributedLast30Days")).isEqualTo("5500.00");
        assertThat((String) detail.read("$.goal.projection.projectedDate")).isEqualTo("2027-02-12");
    }

    @Test
    void allocatesFromThePoolToAGoal() throws Exception {
        TestUser user = TestUser.onboarded(mvc, "Asia/Colombo");
        user.income("1000.00");
        String goal = user.goal("Bike", "2000.00");
        var allocation = expect(user.post("/api/v1/allocations", json("toType", "GOAL", "toId", goal, "amount",
                "400.00")), 201);
        assertThat((String) allocation.read("$.to")).isEqualTo("goal:" + goal);
        assertThat((String) user.ok("/api/v1/pool").read("$.allocatedThisPeriod")).isEqualTo("400.00");
        assertThat((String) user.ok("/api/v1/goals/" + goal).read("$.goal.projection.saved")).isEqualTo("400.00");
        expect(user.post("/api/v1/allocations", json("toType", "GOAL", "toId", java.util.UUID.randomUUID().toString(),
                "amount", "1.00")), 404);
    }

    @Test
    void milestonesFireOnceEachAndTheGoalIsAchieved() throws Exception {
        TestUser user = TestUser.onboarded(mvc, "Asia/Colombo");
        user.income("5000.00");
        String goal = user.goal("Phone", "1000.00");

        user.contribute(goal, "pool", "800.00");
        assertThat(reached(user, goal)).containsExactly(25, 50, 75);
        user.withdraw(goal, "pool", "500.00");
        user.contribute(goal, "pool", "200.00");
        assertThat(reached(user, goal)).as("no repeats after dipping below").containsExactly(25, 50, 75);
        user.contribute(goal, "pool", "500.00");
        assertThat(reached(user, goal)).containsExactly(25, 50, 75, 100);
        var detail = user.ok("/api/v1/goals/" + goal);
        assertThat((String) detail.read("$.goal.status")).isEqualTo("ACHIEVED");
        assertThat((String) detail.read("$.goal.projection.pace")).isEqualTo("ACHIEVED");

        List<String> types = user.ok("/api/v1/notifications").read("$.items[*].type");
        assertThat(types.stream().filter("GOAL_MILESTONE"::equals)).hasSize(4);

        // Raising the target re-opens it; reached milestones stay reached.
        var raised = expect(user.put("/api/v1/goals/" + goal, json("name", "Phone", "icon", "target",
                "targetAmount", "4000.00")), 200);
        assertThat((String) raised.read("$.status")).isEqualTo("ACTIVE");
        assertThat(reached(user, goal)).containsExactly(25, 50, 75, 100);
    }

    @Test
    void deleteRules() throws Exception {
        TestUser user = TestUser.onboarded(mvc, "Asia/Colombo");
        user.income("1000.00");
        String unused = user.goal("Unused", "100.00");
        expect(user.delete("/api/v1/goals/" + unused), 204);
        expect(user.get("/api/v1/goals/" + unused), 404);

        String used = user.goal("Used", "100.00");
        user.contribute(used, "pool", "50.00");
        assertThat((String) expect(user.delete("/api/v1/goals/" + used), 409).read("$.code"))
                .isEqualTo("GOAL_NOT_EMPTY");
        user.withdraw(used, "pool", "50.00");
        expect(user.delete("/api/v1/goals/" + used), 204);
        assertThat((List<?>) user.ok("/api/v1/goals").read("$")).isEmpty();
        assertThat((String) user.ok("/api/v1/goals?includeArchived=true").read("$[0].status")).isEqualTo("ARCHIVED");
        expect(user.post("/api/v1/goals/" + used + "/contributions", json("from", "pool", "amount", "1.00")), 404);
    }

    @Test
    void contributionsAreIdempotent() throws Exception {
        TestUser user = TestUser.onboarded(mvc, "Asia/Colombo");
        user.income("1000.00");
        String goal = user.goal("Bike", "2000.00");
        String body = json("from", "pool", "amount", "100.00");
        var first = expect(user.post("/api/v1/goals/" + goal + "/contributions", body, "key-1"), 201);
        var again = expect(user.post("/api/v1/goals/" + goal + "/contributions", body, "key-1"), 201);
        assertThat((String) again.read("$.journalId")).isEqualTo(first.read("$.journalId"));
        assertThat(user.pool()).isEqualTo("900.00");
        assertThat((String) expect(user.post("/api/v1/goals/" + goal + "/contributions",
                json("from", "pool", "amount", "101.00"), "key-1"), 409).read("$.code")).isEqualTo("DUPLICATE_REQUEST");
    }

    @Test
    void reordersPriorities() throws Exception {
        TestUser user = TestUser.onboarded(mvc, "Asia/Colombo");
        String a = user.goal("A", "100.00");
        String b = user.goal("B", "100.00");
        String c = user.goal("C", "100.00");
        var list = expect(user.put("/api/v1/goals/priorities", "{\"goalIds\":[\"" + c + "\",\"" + a + "\",\"" + b
                + "\"]}"), 200);
        assertThat((List<String>) list.read("$[*].name")).containsExactly("C", "A", "B");
        expect(user.put("/api/v1/goals/priorities", "{\"goalIds\":[\"" + c + "\",\"" + a + "\"]}"), 400);
    }

    @Test
    void goalsAreIsolatedPerUser() throws Exception {
        TestUser alice = TestUser.onboarded(mvc, "Asia/Colombo");
        TestUser bob = TestUser.onboarded(mvc, "Asia/Colombo");
        bob.income("100.00");
        String goal = alice.goal("Private", "100.00");
        expect(bob.get("/api/v1/goals/" + goal), 404);
        expect(bob.put("/api/v1/goals/" + goal, json("name", "Mine", "targetAmount", "1.00")), 404);
        expect(bob.post("/api/v1/goals/" + goal + "/contributions", json("from", "pool", "amount", "1.00")), 404);
        expect(bob.delete("/api/v1/goals/" + goal), 404);
        assertThat((List<?>) bob.ok("/api/v1/goals").read("$")).isEmpty();
        // Bob can't sweep into Alice's goal either.
        var sweep = expect(bob.post("/api/v1/accounts", json("name", "X", "type", "SPENDING", "color", "#000000",
                "icon", "x", "leftoverPolicy", "SWEEP_TO_GOAL", "leftoverTargetId", goal)), 400);
        assertThat((String) sweep.read("$.errors.leftoverTargetId")).isEqualTo("Choose an open goal");
    }

    @Test
    void paceUsesTheLast30Days() throws Exception {
        TestUser user = TestUser.onboarded(mvc, "Asia/Colombo");
        user.income("10000.00");
        String goal = user.goal("Bike", "10000.00");
        user.contribute(goal, "pool", "3000.00");
        clock.advance(Duration.ofDays(31));
        var p = user.ok("/api/v1/goals/" + goal);
        assertThat((String) p.read("$.goal.contributedLast30Days")).isEqualTo("0.00");
        assertThat((String) p.read("$.goal.projection.pace")).isEqualTo("NOT_ENOUGH_DATA");
    }

    private static List<Integer> reached(TestUser user, String goal) throws Exception {
        return user.ok("/api/v1/goals/" + goal).read("$.milestones[*].percent");
    }
}
