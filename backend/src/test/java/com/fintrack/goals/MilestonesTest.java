package com.fintrack.goals;

import com.fintrack.shared.Money;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/** SPEC §10: milestones fire once each. */
class MilestonesTest {

    static final Money TARGET = Money.of("1000.00");

    @Test
    void crossingSeveralAtOnceReportsEachLowestFirst() {
        assertThat(Milestones.newlyReached(Money.of("800.00"), TARGET, Set.of())).containsExactly(25, 50, 75);
    }

    @Test
    void exactBoundaryCounts() {
        assertThat(Milestones.newlyReached(Money.of("250.00"), TARGET, Set.of())).containsExactly(25);
        assertThat(Milestones.newlyReached(Money.of("249.99"), TARGET, Set.of())).isEmpty();
    }

    @Test
    void alreadyReachedNeverFiresAgain() {
        // e.g. withdrawn below 50% and topped up again
        assertThat(Milestones.newlyReached(Money.of("600.00"), TARGET, Set.of(25, 50))).isEmpty();
        assertThat(Milestones.newlyReached(Money.of("1000.00"), TARGET, Set.of(25, 50))).containsExactly(75, 100);
    }

    @Test
    void overshootingReachesOneHundred() {
        assertThat(Milestones.newlyReached(Money.of("5000.00"), TARGET, Set.of(25, 50, 75))).containsExactly(100);
    }
}
