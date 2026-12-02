package com.fintrack.budgeting;

import com.fintrack.support.IntegrationTest;
import com.fintrack.support.TestUser;
import org.junit.jupiter.api.Test;

import java.util.List;

import static com.fintrack.support.TestUser.expect;
import static com.fintrack.support.TestUser.json;
import static org.assertj.core.api.Assertions.assertThat;

/** SPEC §4.6 allocation templates: all lines or none, one Idempotency-Key for the whole apply. */
class AllocationTemplatesApiTest extends IntegrationTest {

    @Test
    void appliesEveryLineOnceAndAtomically() throws Exception {
        TestUser user = TestUser.onboarded(mvc, "Asia/Colombo");
        String daily = user.account("Daily", "SPENDING");
        String family = user.account("Family", "FAMILY");
        String goal = user.goal("Trip", "500000.00");
        user.income("100000.00");

        String body = "{\"name\":\"Usual split\",\"lines\":[" + line("ACCOUNT", daily, "30000.00") + ","
                + line("ACCOUNT", family, "20000.00") + "," + line("GOAL", goal, "10000.00") + "]}";
        var created = expect(user.post("/api/v1/allocation-templates", body), 201);
        String id = created.read("$.id");
        assertThat((String) created.read("$.total")).isEqualTo("60000.00");
        expect(user.post("/api/v1/allocation-templates", body), 400); // same name
        expect(user.post("/api/v1/allocation-templates", "{\"name\":\"Dup\",\"lines\":[" + line("ACCOUNT", daily,
                "1.00") + "," + line("ACCOUNT", daily, "2.00") + "]}"), 400);

        var applied = expect(user.post("/api/v1/allocation-templates/" + id + "/apply", null, "nov-split"), 201);
        assertThat((List<?>) applied.read("$.movements")).hasSize(3);
        assertThat(user.pool()).isEqualTo("40000.00");
        assertThat(user.balance(daily)).isEqualTo("30000.00");
        assertThat((String) user.ok("/api/v1/goals/" + goal).read("$.goal.projection.saved")).isEqualTo("10000.00");

        var replay = expect(user.post("/api/v1/allocation-templates/" + id + "/apply", null, "nov-split"), 201);
        assertThat((List<String>) replay.read("$.movements[*].journalId"))
                .isEqualTo(applied.read("$.movements[*].journalId"));
        assertThat(user.pool()).as("a retry moves nothing").isEqualTo("40000.00");
        expect(user.post("/api/v1/allocation-templates/" + id + "/apply", "{\"amounts\":[\"1.00\",null,null]}",
                "nov-split"), 409);

        // One-off amounts; 0 skips a line.
        var partial = expect(user.post("/api/v1/allocation-templates/" + id + "/apply",
                "{\"amounts\":[\"0\",\"5000.00\",\"0.00\"]}", "top-up"), 201);
        assertThat((List<?>) partial.read("$.movements")).hasSize(1);
        assertThat(user.pool()).isEqualTo("35000.00");

        var tooMuch = expect(user.post("/api/v1/allocation-templates/" + id + "/apply", null, "again"), 422);
        assertThat((String) tooMuch.read("$.code")).isEqualTo("INSUFFICIENT_POOL");
        assertThat(user.pool()).as("nothing moved").isEqualTo("35000.00");

        TestUser other = TestUser.onboarded(mvc, "Asia/Colombo");
        expect(other.post("/api/v1/allocation-templates/" + id + "/apply", null), 404);
        assertThat((List<?>) other.ok("/api/v1/allocation-templates").read("$")).isEmpty();
    }

    @Test
    void anArchivedTargetBlocksTheApplyUntilTheTemplateIsEdited() throws Exception {
        TestUser user = TestUser.onboarded(mvc, "Asia/Colombo");
        String daily = user.account("Daily", "SPENDING");
        String old = user.account("Old", "SAVINGS");
        user.income("10000.00");
        String id = expect(user.post("/api/v1/allocation-templates", "{\"name\":\"Split\",\"lines\":["
                + line("ACCOUNT", daily, "100.00") + "," + line("ACCOUNT", old, "100.00") + "]}"), 201).read("$.id");
        expect(user.delete("/api/v1/accounts/" + old), 204);

        var stale = expect(user.post("/api/v1/allocation-templates/" + id + "/apply", null), 400);
        assertThat((String) stale.read("$.errors['lines[1].toId']")).contains("edit the template");
        assertThat(user.pool()).isEqualTo("10000.00");

        expect(user.put("/api/v1/allocation-templates/" + id, "{\"name\":\"Split\",\"lines\":["
                + line("ACCOUNT", daily, "100.00") + "]}"), 200);
        expect(user.post("/api/v1/allocation-templates/" + id + "/apply", null), 201);
        assertThat(user.pool()).isEqualTo("9900.00");
        expect(user.delete("/api/v1/allocation-templates/" + id), 204);
        expect(user.delete("/api/v1/allocation-templates/" + id), 404);
    }

    private static String line(String type, String id, String amount) {
        return json("toType", type, "toId", id, "amount", amount);
    }
}
