package com.fintrack.insights;

import com.fintrack.support.IntegrationTest;
import com.fintrack.support.TestUser;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static com.fintrack.support.TestUser.expect;
import static org.assertj.core.api.Assertions.assertThat;

/** SPEC §4.13 streaks, from closed day results; a past edit updates them. */
class StreaksApiTest extends IntegrationTest {

    @Test
    void streaksFollowClosedDaysAndPastEdits() throws Exception {
        TestUser user = TestUser.onboarded(mvc, "Asia/Colombo");
        String acc = user.account("Daily", "SPENDING");
        String savings = user.account("Savings", "SAVINGS");
        user.limit(acc, "100.00");
        user.income("10000.00");
        user.allocate(acc, "5000.00");

        user.expense(acc, "50.00", "2026-11-24T10:00:00+05:30");
        clock.set(Instant.parse("2026-11-26T06:00:00Z"));
        String over = user.expense(acc, "150.00", "2026-11-26T10:00:00+05:30");
        clock.set(Instant.parse("2026-11-28T06:00:00Z"));

        var streak = user.overview(acc);
        assertThat((Integer) streak.read("$.streak.current")).isEqualTo(1); // 27th
        assertThat((Integer) streak.read("$.streak.best")).isEqualTo(2);    // 24th, 25th
        assertThat((String) streak.read("$.streak.brokenOn")).isEqualTo("2026-11-26");
        assertThat((String) streak.read("$.streak.currentSince")).isEqualTo("2026-11-27");
        assertThat((Object) user.overview(savings).read("$.streak")).isNull();

        expect(user.delete("/api/v1/expenses/" + over), 204);
        var all = user.ok("/api/v1/streaks");
        assertThat((List<?>) all.read("$")).hasSize(1);
        assertThat((Integer) all.read("$[0].current")).isEqualTo(4);
        assertThat((Integer) all.read("$[0].best")).isEqualTo(4);
        assertThat((Object) all.read("$[0].brokenOn")).isNull();
    }
}
