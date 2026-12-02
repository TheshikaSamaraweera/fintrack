package com.fintrack.accounts;

import com.fintrack.support.IntegrationTest;
import com.fintrack.support.TestUser;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static com.fintrack.support.TestUser.expect;
import static com.fintrack.support.TestUser.json;
import static org.assertj.core.api.Assertions.assertThat;

/** SPEC §4.5 fixed deposits and the 7-day maturity reminder (§4.15). */
class FixedDepositApiTest extends IntegrationTest {

    @Test
    void depositTermsFiguresAndMaturityReminder() throws Exception {
        TestUser user = TestUser.onboarded(mvc, "Asia/Colombo"); // 24 Nov
        var missing = expect(user.post("/api/v1/accounts", json("name", "FD", "type", "FIXED_DEPOSIT", "color",
                "#0f766e", "icon", "wallet")), 400);
        assertThat((String) missing.read("$.errors.fd")).isNotBlank();
        expect(user.post("/api/v1/accounts", "{\"name\":\"X\",\"type\":\"SPENDING\",\"color\":\"#0f766e\","
                + "\"icon\":\"wallet\",\"fd\":" + fd("1000.00", "5.00", "2026-01-01", "2027-01-01") + "}"), 400);
        var badDates = expect(user.post("/api/v1/accounts", fdAccount("BOC FD",
                fd("1000.00", "5.00", "2026-06-01", "2026-06-01"))), 400);
        assertThat((String) badDates.read("$.errors['fd.maturityDate']")).isEqualTo("Must be after the start date");

        var created = expect(user.post("/api/v1/accounts", fdAccount("BOC FD",
                fd("100000.00", "10.50", "2026-01-01", "2026-12-01"))), 201);
        String id = created.read("$.id");
        assertThat((Integer) created.read("$.fd.termDays")).isEqualTo(334);
        assertThat((String) created.read("$.fd.expectedInterest")).isEqualTo("9608.22");
        assertThat((String) created.read("$.fd.maturityValue")).isEqualTo("109608.22");
        assertThat((Integer) created.read("$.fd.daysToMaturity")).isEqualTo(7);
        assertThat((Object) created.read("$.dailyLimit")).isNull();
        assertThat((List<String>) user.ok("/api/v1/accounts").read("$[*].fd.ratePct", List.class).stream()
                .map(String::valueOf).toList()).containsExactly("10.5");

        user.tick();
        user.tick();
        var notes = user.ok("/api/v1/notifications");
        assertThat((List<String>) notes.read("$.items[*].type")).containsExactly("FD_MATURITY");
        assertThat((String) notes.read("$.items[0].title")).isEqualTo("BOC FD matures on 2026-12-01");
        assertThat((String) notes.read("$.items[0].body"))
                .isEqualTo("Expected at maturity: 109608.22. Decide whether to renew it or move the money.");

        var renewed = expect(user.put("/api/v1/accounts/" + id, fdAccount("BOC FD",
                fd("100000.00", "11.00", "2026-12-01", "2027-01-10"))), 200);
        assertThat((String) renewed.read("$.fd.maturityDate")).isEqualTo("2027-01-10");
        clock.set(Instant.parse("2027-01-03T06:00:00Z"));
        user.tick();
        assertThat(user.notificationTypes().stream().filter("FD_MATURITY"::equals))
                .as("each maturity date reminds once").hasSize(2);
    }

    private static String fdAccount(String name, String fd) {
        return "{\"name\":\"" + name + "\",\"type\":\"FIXED_DEPOSIT\",\"color\":\"#0f766e\",\"icon\":\"wallet\","
                + "\"fd\":" + fd + "}";
    }

    private static String fd(String principal, String rate, String start, String maturity) {
        return json("principal", principal, "ratePct", rate, "startDate", start, "maturityDate", maturity);
    }
}
