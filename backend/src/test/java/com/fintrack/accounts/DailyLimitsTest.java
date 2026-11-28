package com.fintrack.accounts;

import com.fintrack.shared.Money;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class DailyLimitsTest {

    static final LocalDate D1 = LocalDate.of(2026, 11, 1);

    @Test
    void pastDaysKeepTheLimitInForceThen() {
        DailyLimits limits = new DailyLimits(List.of(
                new LimitRule(Money.of(1000), D1.plusDays(10)),
                new LimitRule(Money.of(1500), D1),
                new LimitRule(null, D1.plusDays(20))));
        assertThat(limits.on(D1.minusDays(1))).isEmpty();
        assertThat(limits.on(D1)).contains(Money.of(1500));
        assertThat(limits.on(D1.plusDays(9))).contains(Money.of(1500));
        assertThat(limits.on(D1.plusDays(10))).contains(Money.of(1000));
        assertThat(limits.on(D1.plusDays(19))).contains(Money.of(1000));
        assertThat(limits.on(D1.plusDays(20))).isEmpty();
    }
}
