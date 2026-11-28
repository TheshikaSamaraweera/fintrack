package com.fintrack.insights;

import com.fintrack.accounts.DailyLimits;
import com.fintrack.accounts.LimitRule;
import com.fintrack.shared.Money;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class DayResultTest {

    static final LocalDate DAY1 = LocalDate.of(2026, 11, 24);

    /** SPEC §4.8 worked example: opening 50,000, limit 1,500. */
    @Test
    void workedExample() {
        DailyLimits limits = new DailyLimits(List.of(new LimitRule(Money.of(1500), DAY1)));
        Money balance = Money.of(50_000);
        Money netSaved = Money.ZERO;
        String[] spent = {"1200", "2000", "900"};
        String[][] expected = {
                {"300.00", "SAVED", "48800.00"},
                {"-500.00", "EXCEEDED", "46800.00"},
                {"600.00", "SAVED", "45900.00"}};
        for (int i = 0; i < 3; i++) {
            LocalDate day = DAY1.plusDays(i);
            Money limit = limits.on(day).orElseThrow();
            assertThat(limit).as("next-day limit is never adjusted").isEqualTo(Money.of(1500));
            DayResult r = DayResult.of(day, limit, Money.of(spent[i]));
            balance = balance.minus(r.spent());
            netSaved = netSaved.plus(r.result());
            assertThat(r.result()).hasToString(expected[i][0]);
            assertThat(r.status()).hasToString(expected[i][1]);
            assertThat(balance).hasToString(expected[i][2]);
        }
        assertThat(netSaved).isEqualTo(Money.of(400));
        assertThat(limits.on(DAY1.plusDays(3))).contains(Money.of(1500));
    }

    @Test
    void exactlyOnLimitIsOnTarget() {
        assertThat(DayResult.of(DAY1, Money.of(1500), Money.of(1500)).status()).isEqualTo(DayStatus.ON_TARGET);
        assertThat(DayResult.of(DAY1, Money.of(1500), Money.ZERO).result()).isEqualTo(Money.of(1500));
    }
}
