package com.fintrack.mlbatch;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.DayOfWeek;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * The plain-number check every ML alert must pass (SPEC §11 Phase 4): a model flag becomes an alert only when
 * the day's category spend is at least 1.5× the median of the same weekday's previous occurrences and at
 * least the minimum difference above it. Without such an explanation the flag is dropped.
 *
 * <p>Wording matches the API's rule alerts ({@code com.fintrack.insights.AnomalyMessages#daily}).
 */
final class Explanation {

    static final int MIN_OCCURRENCES = 3;
    private static final BigDecimal MIN_RATIO = new BigDecimal("1.5");

    /** @param ratio observed ÷ baseline, null when the baseline is 0 */
    record Finding(BigDecimal observed, BigDecimal baseline, BigDecimal ratio) {
    }

    private Explanation() {
    }

    /**
     * @param history     the category's totals on previous occurrences of the same weekday (zeros included)
     * @param minAbsolute the smallest difference worth an alert (10% of the daily limit)
     */
    static Optional<Finding> daily(BigDecimal observed, List<BigDecimal> history, BigDecimal minAbsolute) {
        if (history.size() < MIN_OCCURRENCES || observed.signum() <= 0) {
            return Optional.empty();
        }
        BigDecimal median = median(history).setScale(2, RoundingMode.HALF_EVEN);
        boolean explained = observed.compareTo(median.multiply(MIN_RATIO)) >= 0
                && observed.subtract(median).compareTo(minAbsolute) >= 0;
        if (!explained) {
            return Optional.empty();
        }
        BigDecimal ratio = median.signum() == 0 ? null : observed.divide(median, 2, RoundingMode.HALF_EVEN);
        return Optional.of(new Finding(observed.setScale(2, RoundingMode.HALF_EVEN), median, ratio));
    }

    /** "Food on Saturday was 2,100 — 2.6× your usual Saturday (≈ 800)." */
    static String message(String category, DayOfWeek weekday, Finding f) {
        String day = weekday.getDisplayName(TextStyle.FULL, Locale.ENGLISH);
        if (f.ratio() == null) {
            return category + " on " + day + " was " + amount(f.observed()) + " — usually nothing on a " + day + ".";
        }
        return category + " on " + day + " was " + amount(f.observed()) + " — "
                + f.ratio().setScale(1, RoundingMode.HALF_EVEN).toPlainString() + "× your usual " + day
                + " (≈ " + format("#,##0").format(f.baseline().setScale(0, RoundingMode.HALF_EVEN)) + ").";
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

    private static String amount(BigDecimal m) {
        boolean whole = m.stripTrailingZeros().scale() <= 0;
        return format(whole ? "#,##0" : "#,##0.00").format(m);
    }

    private static DecimalFormat format(String pattern) {
        DecimalFormat f = new DecimalFormat(pattern, DecimalFormatSymbols.getInstance(Locale.ENGLISH));
        f.setRoundingMode(RoundingMode.HALF_EVEN);
        return f;
    }
}
