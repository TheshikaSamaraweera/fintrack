package com.fintrack.mlbatch;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ExplanationTest {

    static List<BigDecimal> amounts(int... xs) {
        return java.util.Arrays.stream(xs).mapToObj(BigDecimal::valueOf).toList();
    }

    static final BigDecimal MIN = new BigDecimal("250.00");

    @Test
    void explainsWithTheSameWordingAsRuleAlerts() {
        Explanation.Finding f = Explanation.daily(new BigDecimal("3600"), amounts(1200, 1300, 1400, 1300), MIN)
                .orElseThrow();
        assertThat(f.baseline()).isEqualByComparingTo("1300");
        assertThat(f.ratio()).isEqualByComparingTo("2.77");
        assertThat(Explanation.message("Food", DayOfWeek.SATURDAY, f))
                .isEqualTo("Food on Saturday was 3,600 — 2.8× your usual Saturday (≈ 1,300).");
    }

    @Test
    void dropsAFlagWithoutANumericExplanation() {
        // The model found it odd, but it is only 1.2× the usual: no alert.
        assertThat(Explanation.daily(new BigDecimal("1560"), amounts(1200, 1300, 1400, 1300), MIN)).isEmpty();
        // 1.5× but only 150 more than usual: below the minimum difference.
        assertThat(Explanation.daily(new BigDecimal("450"), amounts(300, 300, 300), MIN)).isEmpty();
        // Not enough history to say what "usual" is.
        assertThat(Explanation.daily(new BigDecimal("5000"), amounts(300, 300), MIN)).isEmpty();
    }

    @Test
    void usuallyNothingOnThatDay() {
        Explanation.Finding f = Explanation.daily(new BigDecimal("2400"), amounts(0, 0, 0, 0), MIN).orElseThrow();
        assertThat(f.ratio()).isNull();
        assertThat(Explanation.message("Entertainment", DayOfWeek.WEDNESDAY, f))
                .isEqualTo("Entertainment on Wednesday was 2,400 — usually nothing on a Wednesday.");
    }

    @Test
    void catchesWhatTheRuleMissesOnAVolatileDay() {
        // Saturdays swing a lot (wide spread), so the rule's median + 3 × MAD bar is 1,800; the model's flag
        // still has a plain explanation: 2.5× the usual.
        List<BigDecimal> history = amounts(0, 600, 900, 0, 1100, 600, 0, 700);
        Explanation.Finding f = Explanation.daily(new BigDecimal("1500"), history, MIN).orElseThrow();
        assertThat(f.baseline()).isEqualByComparingTo("600");
    }
}
