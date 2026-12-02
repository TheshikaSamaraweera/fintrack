package com.fintrack.insights;

import com.fintrack.shared.Money;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** SPEC §4.13: consecutive closed days with result ≥ 0; days without a limit neither count nor break. */
class StreaksTest {

    static final LocalDate D1 = LocalDate.of(2026, 11, 1);

    @Test
    void noHistoryIsAnEmptyStreak() {
        assertThat(Streak.of(List.of())).isEqualTo(new Streak(0, 0, null, null));
    }

    @Test
    void onTargetAndSavedDaysBothCount() {
        Streak s = Streak.of(days("100.00", "0.00", "50.00"));
        assertThat(s.current()).isEqualTo(3);
        assertThat(s.best()).isEqualTo(3);
        assertThat(s.currentSince()).isEqualTo(D1);
        assertThat(s.brokenOn()).isNull();
    }

    @Test
    void anOverspentDayBreaksTheCurrentStreakButKeepsTheBest() {
        Streak s = Streak.of(days("1.00", "1.00", "1.00", "-0.01", "5.00"));
        assertThat(s.current()).isEqualTo(1);
        assertThat(s.best()).isEqualTo(3);
        assertThat(s.currentSince()).isEqualTo(D1.plusDays(4));
        assertThat(s.brokenOn()).isEqualTo(D1.plusDays(3));
    }

    @Test
    void endingOnAnOverspentDayLeavesNoCurrentStreak() {
        Streak s = Streak.of(days("1.00", "1.00", "-20.00"));
        assertThat(s.current()).isZero();
        assertThat(s.currentSince()).isNull();
        assertThat(s.best()).isEqualTo(2);
        assertThat(s.brokenOn()).isEqualTo(D1.plusDays(2));
    }

    @Test
    void daysWithoutALimitAreSkipped() {
        List<DayResult> results = new ArrayList<>(days("1.00", "1.00"));
        // no row for the 3rd and 4th (limit removed), then two more good days
        results.add(DayResult.of(D1.plusDays(4), Money.of("10.00"), Money.of("5.00")));
        results.add(DayResult.of(D1.plusDays(5), Money.of("10.00"), Money.of("5.00")));
        Streak s = Streak.of(results);
        assertThat(s.current()).isEqualTo(4);
        assertThat(s.currentSince()).isEqualTo(D1);
    }

    @Test
    void orderOfInputDoesNotMatter() {
        List<DayResult> results = new ArrayList<>(days("1.00", "-1.00", "1.00", "1.00"));
        java.util.Collections.reverse(results);
        assertThat(Streak.of(results).current()).isEqualTo(2);
    }

    /** One result per consecutive day from D1, limit 100. */
    private static List<DayResult> days(String... results) {
        List<DayResult> out = new ArrayList<>();
        for (int i = 0; i < results.length; i++) {
            Money limit = Money.of("100.00");
            out.add(DayResult.of(D1.plusDays(i), limit, limit.minus(Money.of(results[i]))));
        }
        return out;
    }
}
