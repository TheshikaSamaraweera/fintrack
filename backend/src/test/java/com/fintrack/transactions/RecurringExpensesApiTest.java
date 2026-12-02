package com.fintrack.transactions;

import com.fintrack.support.IntegrationTest;
import com.fintrack.support.TestUser;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static com.fintrack.support.TestUser.expect;
import static com.fintrack.support.TestUser.json;
import static org.assertj.core.api.Assertions.assertThat;

/** SPEC §4.14 recurring bills: due-day confirmation, never auto-posted, excluded from the daily limit. */
class RecurringExpensesApiTest extends IntegrationTest {

    @Test
    void dueDayCreatesOnePendingConfirmationThatPostsAnExcludedExpense() throws Exception {
        TestUser user = TestUser.onboarded(mvc, "Asia/Colombo"); // 24 Nov
        String acc = user.account("Personal", "SPENDING");
        user.limit(acc, "1000.00");
        user.income("100000.00");
        user.allocate(acc, "80000.00");
        String rent = bill(user, "Rent", acc, "50000.00", 26);

        expect(user.post("/api/v1/recurring-expenses", json("name", "", "accountId", acc, "categoryId",
                user.category("Rent"), "amount", "1.00", "dayOfMonth", 0)), 400);
        assertThat((String) user.overview(acc).read("$.reservedForBills")).isEqualTo("50000.00");
        assertThat((String) user.ok("/api/v1/recurring-expenses").read("$[0].nextDueDate")).isEqualTo("2026-11-26");

        user.tick();
        assertThat((List<?>) user.ok("/api/v1/recurring-dues").read("$")).as("not due yet").isEmpty();

        clock.set(Instant.parse("2026-11-26T06:00:00Z"));
        user.tick();
        user.tick();
        var dues = user.ok("/api/v1/recurring-dues");
        assertThat((List<?>) dues.read("$")).hasSize(1);
        assertThat((String) dues.read("$[0].recurringId")).isEqualTo(rent);
        assertThat((String) dues.read("$[0].status")).isEqualTo("PENDING");
        assertThat(user.notificationTypes()).containsExactly("BILL_DUE");
        assertThat(user.balance(acc)).as("nothing posted by itself").isEqualTo("80000.00");

        String dueId = dues.read("$[0].id");
        var expense = expect(user.post("/api/v1/recurring-dues/" + dueId + "/confirm", json("amount", "49500.00"),
                "rent-nov"), 201);
        assertThat((Boolean) expense.read("$.excludedFromLimit")).isTrue();
        assertThat((String) expense.read("$.businessDate")).isEqualTo("2026-11-26");
        assertThat((String) expense.read("$.note")).isEqualTo("Rent");
        String again = expect(user.post("/api/v1/recurring-dues/" + dueId + "/confirm", null), 201).read("$.id");
        assertThat(again).as("confirming twice returns the first").isEqualTo(expense.read("$.id"));
        assertThat(user.balance(acc)).isEqualTo("30500.00");
        assertThat((String) user.overview(acc).read("$.today.spent")).as("not against the limit").isEqualTo("0.00");
        assertThat((String) user.overview(acc).read("$.reservedForBills")).isEqualTo("0.00");
        assertThat((List<?>) user.ok("/api/v1/recurring-dues").read("$")).isEmpty();
        assertThat((String) user.ok("/api/v1/recurring-dues?status=CONFIRMED").read("$[0].expenseId"))
                .isEqualTo(expense.read("$.id"));

        TestUser other = TestUser.onboarded(mvc, "Asia/Colombo");
        expect(other.post("/api/v1/recurring-dues/" + dueId + "/confirm", null), 404);
        expect(other.delete("/api/v1/recurring-expenses/" + rent), 404);
    }

    @Test
    void skippedAndUnansweredBills() throws Exception {
        TestUser user = TestUser.onboarded(mvc, "Asia/Colombo");
        String acc = user.account("Personal", "SPENDING");
        bill(user, "Gym", acc, "3000.00", 25);
        bill(user, "Phone", acc, "1500.00", 28);
        String late = bill(user, "Water", acc, "900.00", 5); // created after this month's 5th

        assertThat((String) user.overview(acc).read("$.reservedForBills")).isEqualTo("4500.00");
        assertThat((String) user.ok("/api/v1/recurring-expenses").read("$[?(@.id == '" + late + "')].nextDueDate",
                List.class).get(0)).isEqualTo("2026-12-05");

        clock.set(Instant.parse("2026-11-28T06:00:00Z"));
        user.tick();
        var dues = user.ok("/api/v1/recurring-dues");
        assertThat((List<String>) dues.read("$[*].name")).containsExactly("Phone", "Gym");
        String gym = dues.read("$[1].id");
        assertThat((String) expect(user.post("/api/v1/recurring-dues/" + gym + "/skip", null), 200)
                .read("$.status")).isEqualTo("SKIPPED");
        var conflict = expect(user.post("/api/v1/recurring-dues/" + gym + "/confirm", null), 409);
        assertThat((String) conflict.read("$.code")).isEqualTo("DUE_NOT_PENDING");
        assertThat((String) user.overview(acc).read("$.reservedForBills")).isEqualTo("1500.00");

        // Phone is never answered: the November close marks it missed.
        clock.set(Instant.parse("2026-12-01T06:00:00Z"));
        user.tick();
        assertThat((List<String>) user.ok("/api/v1/recurring-dues?status=MISSED").read("$[*].name"))
                .containsExactly("Phone");
        assertThat((List<?>) user.ok("/api/v1/recurring-dues").read("$")).isEmpty();
        assertThat((String) user.overview(acc).read("$.reservedForBills")).isEqualTo("5400.00");
        expect(user.get("/api/v1/recurring-dues?status=NOPE"), 400);
    }

    @Test
    void pausedBillsAndArchivedAccountsCreateNoDues() throws Exception {
        TestUser user = TestUser.onboarded(mvc, "Asia/Colombo");
        String acc = user.account("Personal", "SPENDING");
        String id = bill(user, "Netflix", acc, "2000.00", 26);
        var paused = expect(user.put("/api/v1/recurring-expenses/" + id, json("name", "Netflix", "accountId", acc,
                "categoryId", user.category("Entertainment"), "amount", "2000.00", "dayOfMonth", 26, "active", false)),
                200);
        assertThat((Object) paused.read("$.nextDueDate")).isNull();
        clock.set(Instant.parse("2026-11-26T06:00:00Z"));
        user.tick();
        assertThat((List<?>) user.ok("/api/v1/recurring-dues").read("$")).isEmpty();
        expect(user.delete("/api/v1/recurring-expenses/" + id), 204);
        assertThat((List<?>) user.ok("/api/v1/recurring-expenses").read("$")).isEmpty();
    }

    private static String bill(TestUser user, String name, String acc, String amount, int day) throws Exception {
        String category = "Rent".equals(name) ? "Rent" : "Bills & Utilities";
        return expect(user.post("/api/v1/recurring-expenses", json("name", name, "accountId", acc, "categoryId",
                user.category(category), "amount", amount, "dayOfMonth", day)), 201).read("$.id");
    }
}
