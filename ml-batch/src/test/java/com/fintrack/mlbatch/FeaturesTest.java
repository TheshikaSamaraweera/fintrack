package com.fintrack.mlbatch;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class FeaturesTest {

    static final UUID FOOD = UUID.fromString("00000000-0000-0000-0000-00000000000f");
    static final LocalDate SAT = LocalDate.of(2026, 11, 14);

    @Test
    void describesOneExpenseInItsContext() {
        Features.Context ctx = new Features.Context(
                Map.of(SAT.minusDays(1), new BigDecimal("1000"), SAT.minusDays(7), new BigDecimal("500"),
                        SAT.minusDays(8), new BigDecimal("9999"), SAT, new BigDecimal("3000")),
                d -> new BigDecimal("2500"),
                List.of(SAT.minusDays(20), SAT.minusDays(3), SAT.plusDays(2)));

        Features.Row row = Features.of(new BigDecimal("1200"), FOOD, SAT, ctx);

        assertThat(row.numeric().get("amount")).isCloseTo(Math.log1p(1200), within(1e-9));
        assertThat(row.numeric().get("weekday_sin")).isCloseTo(Math.sin(2 * Math.PI * 5 / 7), within(1e-9));
        assertThat(row.numeric().get("day_of_month")).isCloseTo(13 / 30.0, within(1e-9));
        assertThat(row.numeric().get("days_since_income")).isEqualTo(3); // latest income on or before the day
        assertThat(row.numeric().get("rolling_7")).isCloseTo(1500 / 2500.0, within(1e-9)); // the 7 days before
        assertThat(row.numeric().get("limit_used")).isCloseTo(3000 / 2500.0, within(1e-9));
        assertThat(row.category()).isEqualTo("cat:" + FOOD);
    }

    @Test
    void noIncomeYetAndNoLimitHaveSafeValues() {
        Features.Context ctx = new Features.Context(Map.of(), d -> null, List.of());
        Features.Row row = Features.of(new BigDecimal("100"), FOOD, SAT, ctx);
        assertThat(row.numeric().get("days_since_income")).isEqualTo(Features.MAX_DAYS_SINCE_INCOME);
        assertThat(row.numeric().get("limit_used")).isZero();
        assertThat(row.numeric().get("rolling_7")).isZero();
    }

    @Test
    void scalingUsesTrainingMeanAndSpread() {
        Features.Scaler s = Features.Scaler.fit(List.of(Map.of("amount", 1.0), Map.of("amount", 3.0)));
        assertThat(s.scale("amount", 3.0)).isCloseTo(1.0, within(1e-9));
        assertThat(s.scale("amount", 2.0)).isCloseTo(0.0, within(1e-9));
        // A constant feature doesn't divide by zero.
        Features.Scaler flat = Features.Scaler.fit(List.of(Map.of("amount", 5.0), Map.of("amount", 5.0)));
        assertThat(flat.scale("amount", 5.0)).isZero();
        assertThat(Features.Scaler.fromJson(s.toJson()).scale("amount", 3.0)).isCloseTo(1.0, within(1e-9));
    }
}
