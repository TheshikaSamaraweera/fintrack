package com.fintrack.accounts;

import com.fintrack.support.IntegrationTest;
import com.fintrack.support.TestUser;
import org.junit.jupiter.api.Test;

import java.util.List;

import static com.fintrack.support.TestUser.expect;
import static com.fintrack.support.TestUser.json;
import static org.assertj.core.api.Assertions.assertThat;

class AccountsApiTest extends IntegrationTest {

    static String body(String name, String type) {
        return json("name", name, "type", type, "color", "#0f766e", "icon", "wallet");
    }

    @Test
    void createListUpdate() throws Exception {
        TestUser user = TestUser.onboarded(mvc, "Asia/Colombo");
        var created = expect(user.post("/api/v1/accounts", body(" Personal ", "SPENDING")), 201);
        assertThat((String) created.read("$.name")).isEqualTo("Personal");
        assertThat((String) created.read("$.balance")).isEqualTo("0.00");
        assertThat((String) created.read("$.leftoverPolicy")).isEqualTo("CARRY_FORWARD");
        String id = created.read("$.id");
        user.account("Family", "FAMILY");

        assertThat((List<String>) user.ok("/api/v1/accounts").read("$[*].name")).containsExactly("Personal", "Family");
        var updated = expect(user.put("/api/v1/accounts/" + id, json("name", "Me", "type", "FAMILY", "color", "#123456",
                "icon", "user", "leftoverPolicy", "SWEEP_TO_POOL")), 200);
        assertThat((String) updated.read("$.type")).isEqualTo("FAMILY");
        assertThat((String) updated.read("$.leftoverPolicy")).isEqualTo("SWEEP_TO_POOL");
    }

    @Test
    void validatesFields() throws Exception {
        TestUser user = TestUser.onboarded(mvc, "Asia/Colombo");
        user.account("Personal", "SPENDING");
        var bad = expect(user.post("/api/v1/accounts", json("name", "personal", "type", "CRYPTO", "color", "teal",
                "icon", "Wallet!", "leftoverPolicy", "SWEEP_TO_GOAL")), 400);
        assertThat((String) bad.read("$.code")).isEqualTo("VALIDATION_FAILED");
        assertThat((java.util.Map<String, Object>) bad.read("$.errors")).containsKeys("type");
        var goalSweep = expect(user.post("/api/v1/accounts", json("name", "Y", "type", "SPENDING",
                "color", "#000000", "icon", "x", "leftoverPolicy", "SWEEP_TO_GOAL")), 400);
        assertThat((String) goalSweep.read("$.errors.leftoverTargetId")).isEqualTo("Choose the goal to sweep into");
        var dup = expect(user.post("/api/v1/accounts", body("PERSONAL", "SPENDING")), 400);
        assertThat((String) dup.read("$.errors.name")).contains("already");
        var sweep = expect(user.post("/api/v1/accounts", json("name", "X", "type", "SPENDING", "color", "#000000",
                "icon", "x", "leftoverPolicy", "SWEEP_TO_ACCOUNT")), 400);
        assertThat((String) sweep.read("$.errors.leftoverTargetId")).isNotBlank();
    }

    @Test
    void typeIsLockedOnceTheAccountHasPostings() throws Exception {
        TestUser user = TestUser.onboarded(mvc, "Asia/Colombo");
        String id = user.account("Personal", "SPENDING");
        user.income("100.00");
        user.allocate(id, "100.00");
        assertThat((String) expect(user.put("/api/v1/accounts/" + id, body("Personal", "SAVINGS")), 409)
                .read("$.code")).isEqualTo("ACCOUNT_TYPE_LOCKED");
        expect(user.put("/api/v1/accounts/" + id, body("Renamed", "SPENDING")), 200);
    }

    @Test
    void deleteHardDeletesUnusedArchivesEmptyAndRefusesNonEmpty() throws Exception {
        TestUser user = TestUser.onboarded(mvc, "Asia/Colombo");
        String unused = user.account("Unused", "SPENDING");
        expect(user.delete("/api/v1/accounts/" + unused), 204);
        expect(user.get("/api/v1/accounts/" + unused), 404);

        String used = user.account("Used", "SPENDING");
        user.income("100.00");
        user.allocate(used, "100.00");
        assertThat((String) expect(user.delete("/api/v1/accounts/" + used), 409).read("$.code"))
                .isEqualTo("ACCOUNT_NOT_EMPTY");
        expect(user.post("/api/v1/transfers", json("from", used, "to", "pool", "amount", "100.00")), 201);
        expect(user.delete("/api/v1/accounts/" + used), 204);
        assertThat((Boolean) user.ok("/api/v1/accounts/" + used).read("$.archived")).isTrue();
        assertThat((List<?>) user.ok("/api/v1/accounts").read("$")).isEmpty();
        assertThat((List<?>) user.ok("/api/v1/accounts?includeArchived=true").read("$")).hasSize(1);
        // Archived accounts take no new money.
        expect(user.post("/api/v1/allocations", json("toType", "ACCOUNT", "toId", used, "amount", "1.00")), 404);
    }

    @Test
    void dailyLimitOnlyForSpendingAndFamilyAndCanBeRemoved() throws Exception {
        TestUser user = TestUser.onboarded(mvc, "Asia/Colombo");
        String savings = user.account("Savings", "SAVINGS");
        expect(user.put("/api/v1/accounts/" + savings + "/daily-limit", json("amount", "100.00")), 400);
        String spending = user.account("Personal", "SPENDING");
        expect(user.put("/api/v1/accounts/" + spending + "/daily-limit", json("amount", "100.555")), 400);
        user.limit(spending, "1500.00");
        assertThat((String) user.ok("/api/v1/accounts/" + spending).read("$.dailyLimit")).isEqualTo("1500.00");
        expect(user.put("/api/v1/accounts/" + spending + "/daily-limit", json("amount", null)), 200);
        assertThat((Object) user.ok("/api/v1/accounts/" + spending).read("$.dailyLimit")).isNull();
    }

    @Test
    void usersCannotSeeOrTouchEachOthersAccounts() throws Exception {
        TestUser alice = TestUser.onboarded(mvc, "Asia/Colombo");
        TestUser bob = TestUser.onboarded(mvc, "Asia/Colombo");
        String acc = alice.account("Personal", "SPENDING");
        expect(bob.get("/api/v1/accounts/" + acc), 404);
        expect(bob.get("/api/v1/accounts/" + acc + "/overview"), 404);
        expect(bob.get("/api/v1/accounts/" + acc + "/day-results"), 404);
        expect(bob.get("/api/v1/accounts/" + acc + "/expenses"), 404);
        expect(bob.get("/api/v1/accounts/" + acc + "/daily-limit"), 404);
        expect(bob.put("/api/v1/accounts/" + acc, body("Mine", "SPENDING")), 404);
        expect(bob.put("/api/v1/accounts/" + acc + "/daily-limit", json("amount", "1.00")), 404);
        expect(bob.delete("/api/v1/accounts/" + acc), 404);
        assertThat((List<?>) bob.ok("/api/v1/accounts").read("$")).isEmpty();
        expect(alice.get("/api/v1/accounts/" + acc), 200);
    }
}
