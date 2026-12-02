package com.fintrack.accounts;

import com.fintrack.shared.Money;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

/** SPEC §4.5 fixed deposits: display-only figures, simple interest on actual/365 days. */
class FixedDepositTest {

    static final FixedDeposit FD = new FixedDeposit(Money.of("100000.00"), new BigDecimal("10.50"),
            LocalDate.of(2026, 1, 1), LocalDate.of(2027, 1, 1), false);

    @Test
    void expectedInterestIsSimpleInterestOverTheTerm() {
        assertThat(FD.termDays()).isEqualTo(365);
        assertThat(FD.expectedInterest()).isEqualTo(Money.of("10500.00"));
        assertThat(FD.maturityValue()).isEqualTo(Money.of("110500.00"));
    }

    @Test
    void roundsHalfEvenToCents() {
        FixedDeposit fd = new FixedDeposit(Money.of("1000.00"), new BigDecimal("7.00"),
                LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 11), false);
        // 1000 × 0.07 × 10 / 365 = 1.917808…
        assertThat(fd.expectedInterest()).isEqualTo(Money.of("1.92"));
    }

    @Test
    void daysToMaturityNeverGoesNegative() {
        assertThat(FD.daysToMaturity(LocalDate.of(2026, 12, 25))).isEqualTo(7);
        assertThat(FD.daysToMaturity(LocalDate.of(2027, 1, 1))).isZero();
        assertThat(FD.daysToMaturity(LocalDate.of(2027, 3, 1))).isZero();
    }

    @Test
    void reminderDateIsSevenDaysBeforeMaturity() {
        assertThat(FD.reminderDate()).isEqualTo(LocalDate.of(2026, 12, 25));
    }
}
