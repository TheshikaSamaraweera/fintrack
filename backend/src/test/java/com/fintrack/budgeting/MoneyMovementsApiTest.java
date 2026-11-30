package com.fintrack.budgeting;

import com.fintrack.support.IntegrationTest;
import com.fintrack.support.TestUser;
import org.junit.jupiter.api.Test;

import java.util.List;

import static com.fintrack.support.TestUser.expect;
import static com.fintrack.support.TestUser.json;
import static org.assertj.core.api.Assertions.assertThat;

class MoneyMovementsApiTest extends IntegrationTest {

    @Test
    void incomeSourcesCrud() throws Exception {
        TestUser user = TestUser.onboarded(mvc, "Asia/Colombo");
        String id = user.incomeSource();
        expect(user.put("/api/v1/income-sources/" + id, json("name", "Side gig", "type", "FREELANCE",
                "recurrence", "ONE_TIME")), 200);
        assertThat((List<String>) user.ok("/api/v1/income-sources").read("$[*].name")).containsExactly("Side gig");
        var bad = expect(user.post("/api/v1/income-sources", json("name", "", "recurrence", "MONTHLY",
                "expectedAmount", "-5")), 400);
        assertThat((java.util.Map<String, Object>) bad.read("$.errors")).containsKeys("name", "dayOfMonth", "expectedAmount");
        expect(user.delete("/api/v1/income-sources/" + id), 204);
        assertThat((List<?>) user.ok("/api/v1/income-sources").read("$")).isEmpty();
        expect(user.post("/api/v1/incomes", json("incomeSourceId", id, "amount", "1.00")), 404);
    }

    @Test
    void incomeFillsThePoolAndAllocationsDrainIt() throws Exception {
        TestUser user = TestUser.onboarded(mvc, "Asia/Colombo");
        String acc = user.account("Personal", "SPENDING");
        var income = expect(user.post("/api/v1/incomes", json("incomeSourceId", user.incomeSource(),
                "amount", "150000.00", "date", "2026-11-20")), 201);
        assertThat((String) income.read("$.businessDate")).isEqualTo("2026-11-20");
        user.allocate(acc, "50000.00");

        var pool = user.ok("/api/v1/pool");
        assertThat((String) pool.read("$.balance")).isEqualTo("100000.00");
        assertThat((String) pool.read("$.incomeThisPeriod")).isEqualTo("150000.00");
        assertThat((String) pool.read("$.allocatedThisPeriod")).isEqualTo("50000.00");
        assertThat(user.balance(acc)).isEqualTo("50000.00");

        var tooMuch = expect(user.post("/api/v1/allocations", json("toType", "ACCOUNT", "toId", acc,
                "amount", "100000.01")), 422);
        assertThat((String) tooMuch.read("$.code")).isEqualTo("INSUFFICIENT_POOL");
        expect(user.post("/api/v1/allocations", json("toType", "GOAL", "toId", acc, "amount", "1.00")), 404);
        expect(user.post("/api/v1/allocations", json("toType", "FD", "toId", acc, "amount", "1.00")), 400);
        expect(user.post("/api/v1/incomes", json("incomeSourceId", user.incomeSource(), "amount", "1.00",
                "date", "2026-11-25")), 400);
    }

    @Test
    void transfersBetweenAccountsAndThePool() throws Exception {
        TestUser user = TestUser.onboarded(mvc, "Asia/Colombo");
        String a = user.account("A", "SPENDING");
        String b = user.account("B", "SAVINGS");
        user.income("1000.00");
        expect(user.post("/api/v1/transfers", json("from", "pool", "to", a, "amount", "600.00")), 201);
        var t = expect(user.post("/api/v1/transfers", json("from", a, "to", b, "amount", "250.00", "note", "save")), 201);
        assertThat((String) t.read("$.from")).isEqualTo(a);
        expect(user.post("/api/v1/transfers", json("from", b, "to", "POOL", "amount", "50.00")), 201);
        assertThat(user.balance(a)).isEqualTo("350.00");
        assertThat(user.balance(b)).isEqualTo("200.00");
        assertThat(user.pool()).isEqualTo("450.00");

        assertThat((String) expect(user.post("/api/v1/transfers", json("from", a, "to", b, "amount", "350.01")), 422)
                .read("$.code")).isEqualTo("INSUFFICIENT_BALANCE");
        assertThat((String) expect(user.post("/api/v1/transfers", json("from", "pool", "to", b, "amount", "999.00")), 422)
                .read("$.code")).isEqualTo("INSUFFICIENT_POOL");
        expect(user.post("/api/v1/transfers", json("from", a, "to", a, "amount", "1.00")), 400);
    }

    @Test
    void idempotencyKeyReplaysAndRejectsReuseWithADifferentBody() throws Exception {
        TestUser user = TestUser.onboarded(mvc, "Asia/Colombo");
        String acc = user.account("Personal", "SPENDING");
        user.income("1000.00");
        String body = json("toType", "ACCOUNT", "toId", acc, "amount", "1000.00");
        String first = expect(user.post("/api/v1/allocations", body, "alloc-1"), 201).read("$.journalId");
        // The pool is now empty, but a retry returns the original result instead of INSUFFICIENT_POOL.
        String replay = expect(user.post("/api/v1/allocations", body, "alloc-1"), 201).read("$.journalId");
        assertThat(replay).isEqualTo(first);
        assertThat(user.balance(acc)).isEqualTo("1000.00");
        assertThat((String) expect(user.post("/api/v1/allocations",
                json("toType", "ACCOUNT", "toId", acc, "amount", "1.00"), "alloc-1"), 409).read("$.code"))
                .isEqualTo("DUPLICATE_REQUEST");
    }

    @Test
    void poolAndMovementsAreIsolatedPerUser() throws Exception {
        TestUser alice = TestUser.onboarded(mvc, "Asia/Colombo");
        TestUser bob = TestUser.onboarded(mvc, "Asia/Colombo");
        String source = alice.incomeSource();
        String acc = alice.account("Personal", "SPENDING");
        alice.income("500.00");
        assertThat(bob.pool()).isEqualTo("0.00");
        expect(bob.post("/api/v1/incomes", json("incomeSourceId", source, "amount", "1.00")), 404);
        expect(bob.put("/api/v1/income-sources/" + source, json("name", "x", "recurrence", "ONE_TIME")), 404);
        bob.income("10.00");
        expect(bob.post("/api/v1/allocations", json("toType", "ACCOUNT", "toId", acc, "amount", "1.00")), 404);
        expect(bob.post("/api/v1/transfers", json("from", "pool", "to", acc, "amount", "1.00")), 404);
        // Same Idempotency-Key in two accounts is independent.
        String bobAcc = bob.account("Bob", "SPENDING");
        expect(bob.post("/api/v1/allocations", json("toType", "ACCOUNT", "toId", bobAcc, "amount", "1.00"), "k"), 201);
        expect(alice.post("/api/v1/allocations", json("toType", "ACCOUNT", "toId", acc, "amount", "1.00"), "k"), 201);
        assertThat(alice.pool()).isEqualTo("499.00");
    }
}
