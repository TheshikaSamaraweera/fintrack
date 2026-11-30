package com.fintrack.notifications;

import com.fintrack.support.IntegrationTest;
import com.fintrack.support.TestUser;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static com.fintrack.support.TestUser.expect;
import static com.fintrack.support.TestUser.json;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** SPEC §4.15 in-app notification center. */
class NotificationsTest extends IntegrationTest {

    @Test
    void dailyLimitAlertsFireOncePerDayAndCanBeRead() throws Exception {
        TestUser user = TestUser.onboarded(mvc, "Asia/Colombo");
        String acc = user.account("Personal", "SPENDING");
        user.limit(acc, "1000.00");
        user.income("5000.00");
        user.allocate(acc, "5000.00");

        user.expense(acc, "700.00", null);
        assertThat(types(user)).isEmpty();
        user.expense(acc, "100.00", null); // 80%
        user.expense(acc, "100.00", null);
        assertThat(types(user)).containsExactly("LIMIT_NEAR");
        clock.advance(Duration.ofMinutes(1));
        user.expense(acc, "200.00", null); // 1,100 > 1,000
        user.expense(acc, "50.00", null);
        var page = user.ok("/api/v1/notifications");
        assertThat((List<String>) page.read("$.items[*].type")).containsExactly("LIMIT_EXCEEDED", "LIMIT_NEAR");
        assertThat((String) page.read("$.items[0].body")).isEqualTo("Personal: spent 1100.00 of 1000.00 today.");
        assertThat((String) page.read("$.items[0].link")).isEqualTo("/accounts/" + acc);
        assertThat((Integer) page.read("$.unreadCount")).isEqualTo(2);

        String id = page.read("$.items[1].id");
        expect(user.post("/api/v1/notifications/" + id + "/read", null), 204);
        assertThat((Integer) user.ok("/api/v1/notifications").read("$.unreadCount")).isEqualTo(1);
        assertThat((Boolean) user.ok("/api/v1/notifications").read("$.items[1].read")).isTrue();
        expect(user.post("/api/v1/notifications/read-all", null), 204);
        assertThat((Integer) user.ok("/api/v1/notifications").read("$.unreadCount")).isZero();

        TestUser other = TestUser.onboarded(mvc, "Asia/Colombo");
        expect(other.post("/api/v1/notifications/" + id + "/read", null), 404);
        assertThat(types(other)).isEmpty();

        // Next day: a new day, new alerts.
        clock.set(Instant.parse("2026-11-25T06:00:00Z"));
        user.expense(acc, "1200.00", null);
        assertThat(types(user)).containsExactly("LIMIT_EXCEEDED", "LIMIT_EXCEEDED", "LIMIT_NEAR");
    }

    @Test
    void pagesWithACursor() throws Exception {
        TestUser user = TestUser.onboarded(mvc, "Asia/Colombo");
        String acc = user.account("Personal", "SPENDING");
        user.limit(acc, "100.00");
        for (String day : new String[]{"2026-11-24", "2026-11-25", "2026-11-26"}) {
            clock.set(Instant.parse(day + "T06:00:00Z"));
            user.expense(acc, "500.00", null);
        }
        var first = user.ok("/api/v1/notifications?limit=2");
        assertThat((List<?>) first.read("$.items")).hasSize(2);
        String cursor = first.read("$.nextCursor");
        var second = user.ok("/api/v1/notifications?limit=2&cursor=" + cursor);
        assertThat((List<?>) second.read("$.items")).hasSize(1);
        assertThat((Object) second.read("$.nextCursor")).isNull();
        expect(user.get("/api/v1/notifications?cursor=garbage"), 400);
        expect(user.get("/api/v1/notifications?limit=0"), 400);
    }

    @Test
    void salaryReminderOnceWhenTheDayComesWithoutIncome() throws Exception {
        TestUser user = TestUser.onboarded(mvc, "Asia/Colombo"); // 24 Nov
        expect(user.post("/api/v1/income-sources", json("name", "Salary", "type", "SALARY", "expectedAmount",
                "150000.00", "recurrence", "MONTHLY", "dayOfMonth", 26)), 201);
        String paid = expect(user.post("/api/v1/income-sources", json("name", "Rent", "type", "RENTAL",
                "recurrence", "MONTHLY", "dayOfMonth", 26)), 201).read("$.id");
        expect(user.post("/api/v1/incomes", json("incomeSourceId", paid, "amount", "20000.00")), 201);

        tick();
        assertThat(types(user)).as("not due yet").isEmpty();

        clock.set(Instant.parse("2026-11-26T06:00:00Z"));
        tick();
        tick();
        var page = user.ok("/api/v1/notifications");
        assertThat((List<String>) page.read("$.items[*].type")).containsExactly("SALARY_EXPECTED");
        assertThat((String) page.read("$.items[0].title")).isEqualTo("Did you receive your Salary?");
        assertThat((String) page.read("$.items[0].body"))
                .isEqualTo("Salary (150000.00) was expected on 2026-11-26. Record it when it arrives.");
    }

    private void tick() throws Exception {
        mvc.perform(post("/internal/jobs/tick").header("X-Job-Token", "test-job-token"))
                .andExpect(status().isAccepted());
    }

    private static List<String> types(TestUser user) throws Exception {
        return user.ok("/api/v1/notifications").read("$.items[*].type");
    }
}
