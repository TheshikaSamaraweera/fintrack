package com.fintrack.insights;

import com.fintrack.shared.Money;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Rule-based overspend detection (SPEC §4.11). Pure: callers pass the history.
 * Expenses excluded from the daily limit are never part of these numbers.
 */
public final class AnomalyRules {

    public static final int LEARNING_DAYS = 21;
    /** Daily check: same weekday, last 8 occurrences (zeros included). */
    public static final int DAILY_OCCURRENCES = 8;
    /** Fewer usable occurrences than this (a new account) → no daily check. */
    public static final int MIN_DAILY_OCCURRENCES = 3;
    public static final int WEEKLY_HISTORY = 4;
    public static final int MIN_WEEKLY_HISTORY = 2;

    private static final BigDecimal MAD_FLOOR = new BigDecimal("0.1");
    private static final BigDecimal MIN_RATIO = new BigDecimal("1.5");
    private static final BigDecimal WEEKLY_RATIO = new BigDecimal("1.3");
    private static final BigDecimal MIN_ABSOLUTE_SHARE = new BigDecimal("0.1");

    private AnomalyRules() {
    }

    /**
     * @param baseline median (daily) or average (weekly)
     * @param ratio    observed ÷ baseline (2 decimals), null when the baseline is 0
     */
    public record Finding(Money observed, Money baseline, BigDecimal ratio) {
    }

    /** Alerts start once the account has this many days with at least one expense. */
    public static boolean learned(int daysWithExpenses) {
        return daysWithExpenses >= LEARNING_DAYS;
    }

    /** Default minimum absolute difference: 10% of the daily limit. */
    public static Money minAbsolute(Money dailyLimit) {
        return Money.of(dailyLimit.amount().multiply(MIN_ABSOLUTE_SHARE));
    }

    /**
     * Daily category check. Flags when all hold:
     * {@code today > median + k × max(MAD, 0.1 × median)}, {@code today ≥ 1.5 × median},
     * {@code today − median ≥ minAbsolute}.
     *
     * @param history    the category's totals on previous occurrences of the same weekday (zeros included)
     * @param multiplier k: 3 by default, from the user's anomaly sensitivity
     */
    public static Optional<Finding> daily(Money today, List<Money> history, Money minAbsolute, BigDecimal multiplier) {
        if (history.size() < MIN_DAILY_OCCURRENCES || !today.isPositive()) {
            return Optional.empty();
        }
        List<BigDecimal> xs = history.stream().map(Money::amount).toList();
        BigDecimal median = median(xs);
        List<BigDecimal> deviations = new ArrayList<>();
        for (BigDecimal x : xs) {
            deviations.add(x.subtract(median).abs());
        }
        BigDecimal mad = median(deviations);
        BigDecimal spread = mad.max(median.multiply(MAD_FLOOR));
        BigDecimal threshold = median.add(multiplier.multiply(spread));
        BigDecimal observed = today.amount();
        boolean flagged = observed.compareTo(threshold) > 0
                && observed.compareTo(median.multiply(MIN_RATIO)) >= 0
                && observed.subtract(median).compareTo(minAbsolute.amount()) >= 0;
        return flagged ? Optional.of(new Finding(today, Money.of(median), ratio(observed, median))) : Optional.empty();
    }

    /**
     * Weekly category check: this week's total vs the average of the previous weeks (up to 4). Flags when more
     * than 30% higher and the difference is at least {@code 3 × minAbsolute}.
     */
    public static Optional<Finding> weekly(Money thisWeek, List<Money> previousWeeks, Money minAbsolute) {
        if (previousWeeks.size() < MIN_WEEKLY_HISTORY || !thisWeek.isPositive()) {
            return Optional.empty();
        }
        BigDecimal sum = previousWeeks.stream().map(Money::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal average = sum.divide(BigDecimal.valueOf(previousWeeks.size()), 2, RoundingMode.HALF_EVEN);
        BigDecimal observed = thisWeek.amount();
        boolean flagged = observed.compareTo(average.multiply(WEEKLY_RATIO)) > 0
                && observed.subtract(average).compareTo(minAbsolute.amount().multiply(BigDecimal.valueOf(3))) >= 0;
        return flagged ? Optional.of(new Finding(thisWeek, Money.of(average), ratio(observed, average)))
                : Optional.empty();
    }

    static BigDecimal median(List<BigDecimal> values) {
        List<BigDecimal> sorted = new ArrayList<>(values);
        sorted.sort(null);
        int n = sorted.size();
        if (n % 2 == 1) {
            return sorted.get(n / 2);
        }
        return sorted.get(n / 2 - 1).add(sorted.get(n / 2)).divide(BigDecimal.valueOf(2), 2, RoundingMode.HALF_EVEN);
    }

    private static BigDecimal ratio(BigDecimal observed, BigDecimal baseline) {
        return baseline.signum() == 0 ? null : observed.divide(baseline, 2, RoundingMode.HALF_EVEN);
    }
}
