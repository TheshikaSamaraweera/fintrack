package com.fintrack.goals;

import com.fintrack.shared.Money;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

/** SPEC §4.12 / §10: required-per-month math, projected date, status line. */
class GoalProjectionTest {

    static final LocalDate TODAY = LocalDate.of(2026, 11, 30);
    static final Money TARGET = Money.of("100000.00");

    @Test
    void savedRemainingAndProgress() {
        GoalProjection p = GoalProjection.of(TARGET, Money.of("25500.00"), null, TODAY, Money.ZERO);
        assertThat(p.remaining()).isEqualTo(Money.of("74500.00"));
        assertThat(p.progressPercent()).isEqualTo(25);
        assertThat(p.requiredPerMonth()).isNull();
        assertThat(p.requiredPerDay()).isNull();
    }

    @Test
    void requiredPerMonthRoundsMonthsUp() {
        // 30 Nov → 15 Apr is 4 months and 16 days → 5 months.
        GoalProjection p = GoalProjection.of(TARGET, Money.of("50000.00"), LocalDate.of(2027, 4, 15), TODAY,
                Money.ZERO);
        assertThat(p.requiredPerMonth()).isEqualTo(Money.of("10000.00"));
        assertThat(p.requiredPerDay()).isEqualTo(Money.of("50000.00").dividedBy(136));
        assertThat(GoalProjection.monthsLeft(TODAY, LocalDate.of(2027, 1, 30))).isEqualTo(2);
        assertThat(GoalProjection.monthsLeft(TODAY, LocalDate.of(2027, 1, 31))).isEqualTo(3);
    }

    @Test
    void monthsAndDaysLeftAreAtLeastOne() {
        GoalProjection tomorrow = GoalProjection.of(TARGET, Money.of("90000.00"), TODAY.plusDays(1), TODAY, Money.ZERO);
        assertThat(tomorrow.requiredPerMonth()).isEqualTo(Money.of("10000.00"));
        assertThat(tomorrow.requiredPerDay()).isEqualTo(Money.of("10000.00"));
        GoalProjection overdue = GoalProjection.of(TARGET, Money.of("90000.00"), TODAY.minusDays(10), TODAY, Money.ZERO);
        assertThat(overdue.requiredPerMonth()).isEqualTo(Money.of("10000.00"));
        assertThat(overdue.requiredPerDay()).isEqualTo(Money.of("10000.00"));
    }

    @Test
    void projectedDateUsesThirtyDayPaceExactly() {
        // 9,000 in 30 days = 300/day; 10,000 remaining → ⌈33.33⌉ = 34 days.
        GoalProjection p = GoalProjection.of(TARGET, Money.of("90000.00"), null, TODAY, Money.of("9000.00"));
        assertThat(p.pacePerDay()).isEqualTo(Money.of("300.00"));
        assertThat(p.projectedDate()).isEqualTo(TODAY.plusDays(34));
        assertThat(p.pace()).isEqualTo(GoalProjection.Pace.NO_TARGET_DATE);
    }

    @Test
    void noPaceMeansNotEnoughData() {
        GoalProjection none = GoalProjection.of(TARGET, Money.of("10.00"), TODAY.plusDays(90), TODAY, Money.ZERO);
        assertThat(none.projectedDate()).isNull();
        assertThat(none.pace()).isEqualTo(GoalProjection.Pace.NOT_ENOUGH_DATA);
        assertThat(none.statusLine()).isEqualTo("Not enough data yet");
        GoalProjection withdrawn = GoalProjection.of(TARGET, Money.of("10.00"), null, TODAY, Money.of("-500.00"));
        assertThat(withdrawn.pacePerDay()).isEqualTo(Money.ZERO);
        assertThat(withdrawn.pace()).isEqualTo(GoalProjection.Pace.NOT_ENOUGH_DATA);
    }

    @Test
    void statusLineComparesProjectionWithTargetDate() {
        Money pace = Money.of("3000.00"); // 100/day; 10,000 remaining → 100 days
        LocalDate projected = TODAY.plusDays(100);

        GoalProjection onTrack = GoalProjection.of(TARGET, Money.of("90000.00"), projected, TODAY, pace);
        assertThat(onTrack.pace()).isEqualTo(GoalProjection.Pace.ON_TRACK);
        assertThat(onTrack.statusLine()).isEqualTo("On track");

        GoalProjection ahead = GoalProjection.of(TARGET, Money.of("90000.00"), projected.plusDays(12), TODAY, pace);
        assertThat(ahead.pace()).isEqualTo(GoalProjection.Pace.AHEAD);
        assertThat(ahead.days()).isEqualTo(12);
        assertThat(ahead.statusLine()).isEqualTo("Ahead by 12 days");

        GoalProjection behind = GoalProjection.of(TARGET, Money.of("90000.00"), projected.minusDays(1), TODAY, pace);
        assertThat(behind.statusLine()).isEqualTo("Behind by 1 day");
    }

    @Test
    void reachedGoal() {
        GoalProjection p = GoalProjection.of(TARGET, Money.of("120000.00"), TODAY.plusDays(5), TODAY, Money.ZERO);
        assertThat(p.remaining()).isEqualTo(Money.ZERO);
        assertThat(p.progressPercent()).isEqualTo(100);
        assertThat(p.pace()).isEqualTo(GoalProjection.Pace.ACHIEVED);
        assertThat(p.requiredPerMonth()).isEqualTo(Money.ZERO);
    }

    @Test
    void progressFloorsAndNeverRoundsUpTo100() {
        assertThat(GoalProjection.progressPercent(Money.of("99999.99"), TARGET)).isEqualTo(99);
        assertThat(GoalProjection.progressPercent(Money.ZERO, TARGET)).isZero();
    }
}
