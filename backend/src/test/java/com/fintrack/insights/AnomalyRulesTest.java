package com.fintrack.insights;

import com.fintrack.shared.Money;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/** SPEC §4.11 / §10: learning gate, MAD = 0 fallback, minimum absolute threshold, weekly check, messages. */
class AnomalyRulesTest {

    static final BigDecimal NORMAL = new BigDecimal("3");
    static final Money MIN_ABS = AnomalyRules.minAbsolute(Money.of("2000.00")); // 200

    static List<Money> money(String... values) {
        return Stream.of(values).map(Money::of).toList();
    }

    @Test
    void learningGateNeeds21DaysWithExpenses() {
        assertThat(AnomalyRules.learned(20)).isFalse();
        assertThat(AnomalyRules.learned(21)).isTrue();
        assertThat(MIN_ABS).isEqualTo(Money.of("200.00"));
    }

    @Test
    void flagsASpikeWellAboveTheUsualWeekday() {
        // median 800, MAD 35 → threshold 800 + 3 × max(35, 80) = 1,040
        var history = money("750", "800", "850", "800", "700", "900", "800", "780");
        var finding = AnomalyRules.daily(Money.of("2100"), history, MIN_ABS, NORMAL);
        assertThat(finding).isPresent();
        assertThat(finding.get().baseline()).isEqualTo(Money.of("800.00"));
        assertThat(finding.get().ratio()).isEqualByComparingTo("2.62");
        assertThat(AnomalyMessages.daily("Food", DayOfWeek.SATURDAY, finding.get()))
                .isEqualTo("Food on Saturday was 2,100 — 2.6× your usual Saturday (≈ 800).");
    }

    @Test
    void ordinaryDaysAreNotFlagged() {
        var history = money("750", "800", "850", "800", "700", "900", "800", "780");
        assertThat(AnomalyRules.daily(Money.of("1000"), history, MIN_ABS, NORMAL)).isEmpty();
    }

    @Test
    void zeroMadFallsBackToTenPercentOfTheMedian() {
        // Every Saturday exactly 1,000: MAD = 0, spread = 100 → threshold 1,300 (and ≥ 1,500 by the ratio rule).
        var history = money("1000", "1000", "1000", "1000", "1000", "1000", "1000", "1000");
        assertThat(AnomalyRules.daily(Money.of("1400"), history, MIN_ABS, NORMAL)).as("under 1.5×").isEmpty();
        assertThat(AnomalyRules.daily(Money.of("1500"), history, MIN_ABS, NORMAL)).isPresent();
        // Lower sensitivity raises the threshold: k=4 → 1,400; k=6 → 1,600.
        assertThat(AnomalyRules.daily(Money.of("1500"), history, MIN_ABS, new BigDecimal("4"))).isPresent();
        assertThat(AnomalyRules.daily(Money.of("1500"), history, MIN_ABS, new BigDecimal("6")))
                .isEmpty();
    }

    @Test
    void minimumAbsoluteDifferenceAvoidsTrivialAlerts() {
        // Coffee: usually 40; 150 is 3.75× but only 110 more than usual (< 200).
        var history = money("40", "40", "45", "35", "40", "40", "42", "38");
        assertThat(AnomalyRules.daily(Money.of("150"), history, MIN_ABS, NORMAL)).isEmpty();
        assertThat(AnomalyRules.daily(Money.of("240"), history, MIN_ABS, NORMAL)).isPresent();
    }

    @Test
    void sensitivityChangesTheThreshold() {
        // median 800, MAD 100 → threshold 800 + k × 100
        var history = money("700", "800", "900", "700", "900", "800", "700", "900");
        Money today = Money.of("1250");
        assertThat(AnomalyRules.daily(today, history, MIN_ABS, new BigDecimal("2.5"))).as("HIGH: 1,050").isPresent();
        assertThat(AnomalyRules.daily(today, history, MIN_ABS, new BigDecimal("3"))).as("NORMAL: 1,100").isPresent();
        assertThat(AnomalyRules.daily(today, history, MIN_ABS, new BigDecimal("4"))).as("LOW: 1,200").isPresent();
        assertThat(AnomalyRules.daily(Money.of("1150"), history, MIN_ABS, new BigDecimal("4"))).isEmpty();
        assertThat(AnomalyRules.daily(Money.of("1150"), history, MIN_ABS, new BigDecimal("2.5"))).as("under 1.5×")
                .isEmpty();
    }

    @Test
    void zeroMedianStillNeedsTheMinimumAmount() {
        var history = money("0", "0", "0", "0", "0", "0", "0", "0");
        assertThat(AnomalyRules.daily(Money.of("150"), history, MIN_ABS, NORMAL)).isEmpty();
        var finding = AnomalyRules.daily(Money.of("1200"), history, MIN_ABS, NORMAL).orElseThrow();
        assertThat(finding.ratio()).isNull();
        assertThat(AnomalyMessages.daily("Gifts", DayOfWeek.MONDAY, finding))
                .isEqualTo("Gifts on Monday was 1,200 — usually nothing on a Monday.");
    }

    @Test
    void tooLittleHistoryMeansNoCheck() {
        assertThat(AnomalyRules.daily(Money.of("5000"), money("100", "100"), MIN_ABS, NORMAL)).isEmpty();
    }

    @Test
    void weeklyCheckComparesWithThePreviousWeeksAverage() {
        var previous = money("2400", "2600", "2500", "2500"); // average 2,500
        var finding = AnomalyRules.weekly(Money.of("3500"), previous, MIN_ABS).orElseThrow();
        assertThat(finding.baseline()).isEqualTo(Money.of("2500.00"));
        assertThat(AnomalyMessages.weekly("Transport", 4, finding))
                .isEqualTo("Transport this week is 40% higher than your 4-week average (3,500 vs 2,500).");
        assertThat(AnomalyRules.weekly(Money.of("3250"), previous, MIN_ABS)).as("exactly 30% is not more").isEmpty();
        // 40% higher but only 400 more: needs ≥ 3 × 200
        assertThat(AnomalyRules.weekly(Money.of("1400"), money("1000", "1000", "1000", "1000"), MIN_ABS)).isEmpty();
    }

    @Test
    void amountsAreFormattedForPeople() {
        assertThat(AnomalyMessages.amount(Money.of("2100.00"))).isEqualTo("2,100");
        assertThat(AnomalyMessages.amount(Money.of("2100.50"))).isEqualTo("2,100.50");
        assertThat(AnomalyMessages.approx(Money.of("812.50"))).isEqualTo("812");
    }
}
