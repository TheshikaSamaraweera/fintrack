package com.fintrack.budgeting;

import com.fintrack.support.IntegrationTest;
import com.fintrack.support.TestUser;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static com.fintrack.support.TestUser.expect;
import static com.fintrack.support.TestUser.json;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** SPEC §4.9 / §10 month close: every leftover policy, negative carry, idempotency, closed-period writes. */
class MonthCloseTest extends IntegrationTest {

    static final Instant NOV_30 = Instant.parse("2026-11-30T06:00:00Z"); // 11:30 local in Colombo
    static final Instant DEC_1 = Instant.parse("2026-12-01T06:00:00Z");

    @Test
    void appliesEachLeftoverPolicyAndOpensTheNextPeriod() throws Exception {
        clock.set(NOV_30);
        TestUser user = TestUser.onboarded(mvc, "Asia/Colombo");
        String keep = user.account("Keep", "SPENDING");
        String target = user.account("Target", "SAVINGS");
        String toPool = user.account("ToPool", "SPENDING", "SWEEP_TO_POOL", null);
        String toAccount = user.account("ToAccount", "FAMILY", "SWEEP_TO_ACCOUNT", target);
        String negative = user.account("Negative", "SPENDING", "SWEEP_TO_POOL", null);
        user.income("10000.00");
        user.allocate(keep, "500.00");
        user.allocate(target, "100.00");
        user.allocate(toPool, "1000.00");
        user.allocate(toAccount, "2000.00");
        user.allocate(negative, "100.00");
        user.expense(toPool, "250.00", null);
        user.expense(negative, "300.00", null);
        assertThat(user.pool()).isEqualTo("6300.00");

        clock.set(DEC_1);
        var current = user.ok("/api/v1/periods/current");
        assertThat((String) current.read("$.yearMonth")).isEqualTo("2026-12");
        assertThat((String) current.read("$.status")).isEqualTo("OPEN");
        assertThat((String) user.ok("/api/v1/periods/2026-11").read("$.status")).isEqualTo("CLOSED");

        assertThat(user.balance(keep)).as("CARRY_FORWARD").isEqualTo("500.00");
        assertThat(user.balance(toPool)).as("SWEEP_TO_POOL").isEqualTo("0.00");
        assertThat(user.balance(toAccount)).as("SWEEP_TO_ACCOUNT").isEqualTo("0.00");
        assertThat(user.balance(target)).isEqualTo("2100.00");
        assertThat(user.balance(negative)).as("negative balances are carried, never swept").isEqualTo("-200.00");
        assertThat(user.pool()).isEqualTo("7050.00");

        // Opening amount in December = balance carried in (sweeps are dated 30 Nov).
        assertThat((String) user.overview(target).read("$.openingAmount")).isEqualTo("2100.00");
        assertThat((String) user.overview(toPool).read("$.openingAmount")).isEqualTo("0.00");

        // Re-running (tick + lazy catch-up) changes nothing.
        mvc.perform(post("/internal/jobs/tick").header("X-Job-Token", "test-job-token")).andExpect(status().isAccepted());
        assertThat(user.pool()).isEqualTo("7050.00");
        assertThat(user.balance(target)).isEqualTo("2100.00");
    }

    @Test
    void writesIntoAClosedMonthAreRejected() throws Exception {
        clock.set(NOV_30);
        TestUser user = TestUser.onboarded(mvc, "Asia/Colombo");
        String acc = user.account("Personal", "SPENDING");
        user.income("1000.00");
        user.allocate(acc, "1000.00");
        String expense = user.expense(acc, "100.00", null);

        clock.set(DEC_1);
        assertThat((String) expect(user.post("/api/v1/expenses", json("accountId", acc, "amount", "5.00",
                "categoryId", user.category("Food"), "occurredAt", "2026-11-30T20:00:00+05:30")), 409).read("$.code"))
                .isEqualTo("PERIOD_CLOSED");
        assertThat((String) expect(user.delete("/api/v1/expenses/" + expense), 409).read("$.code"))
                .isEqualTo("PERIOD_CLOSED");
        assertThat((String) expect(user.put("/api/v1/expenses/" + expense, json("accountId", acc, "amount", "1.00",
                "categoryId", user.category("Food"))), 409).read("$.code")).isEqualTo("PERIOD_CLOSED");
        // December is open.
        user.expense(acc, "5.00", null);
        assertThat(user.balance(acc)).isEqualTo("895.00");
    }

    @Test
    void catchesUpSeveralMissedMonthsInOrder() throws Exception {
        clock.set(NOV_30);
        TestUser user = TestUser.onboarded(mvc, "Asia/Colombo");
        String acc = user.account("Sweeper", "SPENDING", "SWEEP_TO_POOL", null);
        user.income("1000.00");
        user.allocate(acc, "400.00");

        clock.set(Instant.parse("2027-02-10T06:00:00Z"));
        assertThat((String) user.ok("/api/v1/periods/current").read("$.yearMonth")).isEqualTo("2027-02");
        for (String ym : new String[]{"2026-11", "2026-12", "2027-01"}) {
            assertThat((String) user.ok("/api/v1/periods/" + ym).read("$.status")).isEqualTo("CLOSED");
        }
        assertThat(user.balance(acc)).isEqualTo("0.00");
        assertThat(user.pool()).isEqualTo("1000.00");
    }

    @Test
    void manualCloseInNonProdClosesTheCurrentMonthOnce() throws Exception {
        TestUser user = TestUser.onboarded(mvc, "Asia/Colombo");
        String acc = user.account("Sweeper", "SPENDING", "SWEEP_TO_POOL", null);
        user.income("1000.00");
        user.allocate(acc, "400.00");

        assertThat((String) expect(user.post("/api/v1/periods/2026-11/close", null), 200).read("$.status"))
                .isEqualTo("CLOSED");
        expect(user.post("/api/v1/periods/2026-11/close", null), 200);
        assertThat(user.pool()).isEqualTo("1000.00");
        assertThat((String) expect(user.post("/api/v1/expenses", json("accountId", acc, "amount", "1.00",
                "categoryId", user.category("Food"))), 409).read("$.code")).isEqualTo("PERIOD_CLOSED");
        expect(user.post("/api/v1/periods/1999-01/close", null), 404);
    }

}
