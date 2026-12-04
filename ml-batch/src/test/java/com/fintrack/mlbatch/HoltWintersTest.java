package com.fintrack.mlbatch;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class HoltWintersTest {

    /** Weekdays 700, weekends 1,500: a clean weekly pattern. */
    static double[] weekly(int days) {
        double[] xs = new double[days];
        for (int i = 0; i < days; i++) {
            xs[i] = i % 7 >= 5 ? 1500 : 700;
        }
        return xs;
    }

    @Test
    void recoversAWeeklyPattern() {
        double[] f = HoltWinters.fit(weekly(56)).forecast(14);
        assertThat(f).hasSize(14);
        for (int h = 0; h < 14; h++) {
            assertThat(f[h]).isCloseTo((56 + h) % 7 >= 5 ? 1500 : 700, within(25.0));
        }
    }

    @Test
    void forecastsAreNeverNegative() {
        double[] falling = new double[28];
        for (int i = 0; i < 28; i++) {
            falling[i] = Math.max(0, 2000 - i * 90.0);
        }
        for (double v : HoltWinters.fit(falling).forecast(30)) {
            assertThat(v).isGreaterThanOrEqualTo(0);
        }
    }

    @Test
    void needsTwoWeeks() {
        assertThat(HoltWinters.canFit(13)).isFalse();
        assertThat(HoltWinters.canFit(14)).isTrue();
    }

    @Test
    void backtestMeasuresMeanAbsoluteErrorOnTheLastWeek() {
        double[] xs = weekly(42);
        xs[41] += 700; // one surprise in the held-out week
        HoltWinters.Backtest b = HoltWinters.backtest(xs, 7);
        assertThat(b.mae()).isCloseTo(100.0, within(10.0)); // 700 / 7 days
        assertThat(b.naiveMae()).isCloseTo(100.0, within(0.01)); // same weekday last week
    }

    @Test
    void noBacktestWithoutEnoughHistory() {
        assertThat(HoltWinters.backtest(weekly(20), 7)).isNull();
    }
}
