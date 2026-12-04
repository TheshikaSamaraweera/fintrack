package com.fintrack.insights;

import com.fintrack.shared.Money;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class ForecastTest {

    static final LocalDate TODAY = LocalDate.of(2026, 11, 27);
    static final LocalDate END = LocalDate.of(2026, 11, 30);
    static final Instant NOW = Instant.parse("2026-11-27T06:00:00Z");

    static Map<LocalDate, Money> expected(String... perDay) {
        Map<LocalDate, Money> m = new HashMap<>();
        for (int i = 0; i < perDay.length; i++) {
            m.put(TODAY.plusDays(i), Money.of(perDay[i]));
        }
        return m;
    }

    static Forecast.Inputs inputs(String balance, String spentToday, String reserved) {
        return new Forecast.Inputs(Money.of("40000.00"), Money.of(balance), Money.of(spentToday), Money.of(reserved),
                TODAY, END);
    }

    @Test
    void addsTheExpectedRestOfTheMonthToWhatWasSpent() {
        Forecast f = Forecast.project(inputs("10000.00", "300.00", "0.00"),
                expected("1000.00", "2000.00", "2000.00", "1000.00"), NOW.minus(Duration.ofHours(5)), NOW)
                .orElseThrow();
        // Today: 700 still expected (1,000 − 300 already spent), then 5,000.
        assertThat(f.projectedSpend()).isEqualTo(Money.of("45700.00"));
        assertThat(f.projectedBalance()).isEqualTo(Money.of("4300.00"));
        assertThat(f.overspendBy()).isNull();
    }

    @Test
    void reportsLikelyOverspendIncludingBillsStillToCome() {
        Forecast f = Forecast.project(inputs("5000.00", "1500.00", "2990.00"),
                expected("1000.00", "2000.00", "2000.00", "1000.00"), NOW, NOW).orElseThrow();
        // Today is already past its forecast: nothing more expected today.
        assertThat(f.projectedSpend()).isEqualTo(Money.of("47990.00"));
        assertThat(f.projectedBalance()).isEqualTo(Money.of("-2990.00"));
        assertThat(f.overspendBy()).isEqualTo(Money.of("2990.00"));
    }

    @Test
    void staleOrIncompleteForecastsAreNotShown() {
        Map<LocalDate, Money> full = expected("1.00", "1.00", "1.00", "1.00");
        assertThat(Forecast.project(inputs("1.00", "0.00", "0.00"), full, NOW.minus(Duration.ofDays(3)).minusSeconds(1),
                NOW)).isEmpty();
        assertThat(Forecast.project(inputs("1.00", "0.00", "0.00"), expected("1.00", "1.00", "1.00"), NOW, NOW))
                .isEmpty();
        assertThat(Forecast.project(inputs("1.00", "0.00", "0.00"), Map.of(), null, NOW)).isEmpty();
    }
}
