package com.fintrack.transactions;

import com.fintrack.support.IntegrationTest;
import com.fintrack.support.TestUser;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import static com.fintrack.support.TestUser.expect;
import static com.fintrack.support.TestUser.json;
import static org.assertj.core.api.Assertions.assertThat;

class ExpensesApiTest extends IntegrationTest {

    @Test
    void defaultCategoriesAreSeededOnceOnOnboarding() throws Exception {
        TestUser user = TestUser.onboarded(mvc, "Asia/Colombo");
        List<String> names = user.ok("/api/v1/categories").read("$[*].name");
        assertThat(names).hasSize(15).startsWith("Food", "Groceries").contains("Bills & Utilities", "Other");
        expect(user.post("/api/v1/profile/onboarding", com.fintrack.support.Api.profileJson("T", "LKR", "UTC")), 200);
        assertThat((List<?>) user.ok("/api/v1/categories").read("$")).hasSize(15);
    }

    @Test
    void categoriesCrudArchivesUsedOnes() throws Exception {
        TestUser user = TestUser.onboarded(mvc, "Asia/Colombo");
        String coffee = expect(user.post("/api/v1/categories", json("name", "Coffee", "icon", "cup")), 201).read("$.id");
        expect(user.post("/api/v1/categories", json("name", "coffee", "icon", "cup")), 400);
        expect(user.put("/api/v1/categories/" + coffee, json("name", "Cafés", "icon", "cup")), 200);
        String acc = user.account("Personal", "SPENDING");
        expect(user.post("/api/v1/expenses", json("accountId", acc, "amount", "3.50", "categoryId", coffee)), 201);
        var listed = user.ok("/api/v1/categories").read("$[?(@.name == 'Cafés')].recentUses");
        assertThat(listed.toString()).isEqualTo("[1]");

        expect(user.delete("/api/v1/categories/" + coffee), 204);
        assertThat((List<String>) user.ok("/api/v1/categories").read("$[*].name")).doesNotContain("Cafés");
        assertThat((List<String>) user.ok("/api/v1/categories?includeArchived=true").read("$[*].name")).contains("Cafés");
        expect(user.post("/api/v1/expenses", json("accountId", acc, "amount", "1.00", "categoryId", coffee)), 400);

        String unused = expect(user.post("/api/v1/categories", json("name", "Tmp", "icon", "x")), 201).read("$.id");
        expect(user.delete("/api/v1/categories/" + unused), 204);
        assertThat((List<String>) user.ok("/api/v1/categories?includeArchived=true").read("$[*].name")).doesNotContain("Tmp");
    }

    @Test
    void createValidatesAndMayDriveTheBalanceNegative() throws Exception {
        TestUser user = TestUser.onboarded(mvc, "Asia/Colombo");
        String acc = user.account("Personal", "SPENDING");
        var bad = expect(user.post("/api/v1/expenses", json("accountId", acc, "amount", "0", "categoryId", "nope",
                "note", "x".repeat(201), "occurredAt", "yesterday")), 400);
        assertThat((Map<String, Object>) bad.read("$.errors")).containsKeys("amount", "categoryId", "note", "occurredAt");
        expect(user.post("/api/v1/expenses", json("accountId", acc, "amount", "1.00", "categoryId",
                user.category("Food"), "occurredAt", "2026-11-24T12:00:00Z")), 400); // future (now is 06:00Z)

        var created = expect(user.post("/api/v1/expenses", json("accountId", acc, "amount", "250.00", "categoryId",
                user.category("Food"), "note", " lunch ")), 201);
        assertThat((String) created.read("$.note")).isEqualTo("lunch");
        assertThat((String) created.read("$.businessDate")).isEqualTo("2026-11-24");
        assertThat(user.balance(acc)).isEqualTo("-250.00");
    }

    @Test
    void retriedCreateWithTheSameKeyRecordsOnce() throws Exception {
        TestUser user = TestUser.onboarded(mvc, "Asia/Colombo");
        String acc = user.account("Personal", "SPENDING");
        String body = json("accountId", acc, "amount", "99.00", "categoryId", user.category("Food"));
        String a = expect(user.post("/api/v1/expenses", body, "quick-add-1"), 201).read("$.id");
        String b = expect(user.post("/api/v1/expenses", body, "quick-add-1"), 201).read("$.id");
        assertThat(b).isEqualTo(a);
        assertThat(user.balance(acc)).isEqualTo("-99.00");
    }

    @Test
    void editReplacesAndDeleteReverses() throws Exception {
        TestUser user = TestUser.onboarded(mvc, "Asia/Colombo");
        String acc = user.account("Personal", "SPENDING");
        String other = user.account("Family", "FAMILY");
        String id = user.expense(acc, "100.00", null);
        var edited = expect(user.put("/api/v1/expenses/" + id, json("accountId", other, "amount", "80.00",
                "categoryId", user.category("Groceries"), "note", "fixed")), 200);
        String newId = edited.read("$.id");
        assertThat(newId).isNotEqualTo(id);
        assertThat((String) edited.read("$.replaces")).isEqualTo(id);
        assertThat(user.balance(acc)).isEqualTo("0.00");
        assertThat(user.balance(other)).isEqualTo("-80.00");
        expect(user.get("/api/v1/expenses/" + id), 404);
        expect(user.put("/api/v1/expenses/" + id, json("accountId", acc, "amount", "1.00",
                "categoryId", user.category("Food"))), 404);

        expect(user.delete("/api/v1/expenses/" + newId), 204);
        expect(user.delete("/api/v1/expenses/" + newId), 404);
        assertThat(user.balance(other)).isEqualTo("0.00");
        assertThat((List<?>) user.ok("/api/v1/accounts/" + other + "/expenses").read("$.items")).isEmpty();
    }

    @Test
    void listIsNewestFirstWithCursorPagingAndFilters() throws Exception {
        TestUser user = TestUser.onboarded(mvc, "Asia/Colombo");
        String acc = user.account("Personal", "SPENDING");
        for (int i = 1; i <= 5; i++) {
            user.expense(acc, i + ".00", null);
            clock.advance(Duration.ofMinutes(1));
        }
        String url = "/api/v1/accounts/" + acc + "/expenses?limit=2";
        var page1 = user.ok(url);
        assertThat((List<String>) page1.read("$.items[*].amount")).containsExactly("5.00", "4.00");
        var page2 = user.ok(url + "&cursor=" + page1.read("$.nextCursor"));
        assertThat((List<String>) page2.read("$.items[*].amount")).containsExactly("3.00", "2.00");
        var page3 = user.ok(url + "&cursor=" + page2.read("$.nextCursor"));
        assertThat((List<String>) page3.read("$.items[*].amount")).containsExactly("1.00");
        assertThat((Object) page3.read("$.nextCursor")).isNull();
        assertThat((List<?>) user.ok("/api/v1/accounts/" + acc + "/expenses?category=" + user.category("Rent"))
                .read("$.items")).isEmpty();
        assertThat((List<?>) user.ok("/api/v1/accounts/" + acc + "/expenses?from=2026-11-25").read("$.items")).isEmpty();
        expect(user.get("/api/v1/accounts/" + acc + "/expenses?cursor=garbage"), 400);
    }

    @Test
    void categoryBreakdownForTheMonth() throws Exception {
        TestUser user = TestUser.onboarded(mvc, "Asia/Colombo");
        String acc = user.account("Personal", "SPENDING");
        user.expense(acc, "100.00", null);
        user.expense(acc, "50.00", null);
        expect(user.post("/api/v1/expenses", json("accountId", acc, "amount", "300.00", "categoryId",
                user.category("Rent"))), 201);
        var breakdown = user.ok("/api/v1/insights/category-breakdown?month=2026-11&accountId=" + acc);
        assertThat((String) breakdown.read("$.total")).isEqualTo("450.00");
        assertThat((List<String>) breakdown.read("$.categories[*].name")).containsExactly("Rent", "Food");
        assertThat((List<String>) breakdown.read("$.categories[*].amount")).containsExactly("300.00", "150.00");
        assertThat((String) user.ok("/api/v1/insights/category-breakdown").read("$.total")).isEqualTo("450.00");
        expect(user.get("/api/v1/insights/category-breakdown?month=nov"), 400);
    }

    @Test
    void usersCannotSeeOrChangeEachOthersExpensesOrCategories() throws Exception {
        TestUser alice = TestUser.onboarded(mvc, "Asia/Colombo");
        TestUser bob = TestUser.onboarded(mvc, "Asia/Colombo");
        String acc = alice.account("Personal", "SPENDING");
        String expense = alice.expense(acc, "10.00", null);
        String food = alice.category("Food");
        expect(bob.get("/api/v1/expenses/" + expense), 404);
        expect(bob.delete("/api/v1/expenses/" + expense), 404);
        String bobAcc = bob.account("Bob", "SPENDING");
        expect(bob.put("/api/v1/expenses/" + expense, json("accountId", bobAcc, "amount", "1.00",
                "categoryId", bob.category("Food"))), 404);
        // Bob can't book into Alice's account or with Alice's category.
        expect(bob.post("/api/v1/expenses", json("accountId", acc, "amount", "1.00", "categoryId",
                bob.category("Food"))), 404);
        expect(bob.post("/api/v1/expenses", json("accountId", bobAcc, "amount", "1.00", "categoryId", food)), 400);
        expect(bob.put("/api/v1/categories/" + food, json("name", "Mine", "icon", "x")), 404);
        expect(bob.delete("/api/v1/categories/" + food), 404);
        assertThat(alice.balance(acc)).isEqualTo("-10.00");
        expect(bob.get("/api/v1/insights/category-breakdown?accountId=" + acc), 404);
    }
}
