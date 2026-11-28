package com.fintrack.insights;

import com.fintrack.shared.Money;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

class RunwayTest {

    static final LocalDate TODAY = LocalDate.of(2026, 11, 20);

    @Test
    void noWarningWhenBalanceLastsThePeriod() {
        assertThat(Runway.runOutDate(Money.of(16_500), Money.of(1500), TODAY, 11)).isEmpty();
        assertThat(Runway.runOutDate(Money.of(100), null, TODAY, 11)).isEmpty();
    }

    @Test
    void projectsRunOutDateWithFloorDivision() {
        // 11 days left need 16,500; 10,000 lasts floor(10000/1500) = 6 more days.
        assertThat(Runway.runOutDate(Money.of(10_000), Money.of(1500), TODAY, 11)).contains(TODAY.plusDays(6));
        assertThat(Runway.runOutDate(Money.of("1499.99"), Money.of(1500), TODAY, 11)).contains(TODAY);
        assertThat(Runway.runOutDate(Money.of(-200), Money.of(1500), TODAY, 11)).contains(TODAY);
    }

    @Test
    void safeToSpendIsBalanceOverDaysLeft() {
        assertThat(Runway.safeToSpendPerDay(Money.of(10_000), 3)).hasToString("3333.33");
        assertThat(Runway.safeToSpendPerDay(Money.of(-5), 3)).isEqualTo(Money.ZERO);
    }
}
