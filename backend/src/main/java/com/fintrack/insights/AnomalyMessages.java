package com.fintrack.insights;

import com.fintrack.shared.Money;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.DayOfWeek;
import java.time.format.TextStyle;
import java.util.Locale;

/** Alert text built from the numbers (SPEC §4.11): always specific, never generic. */
public final class AnomalyMessages {

    private AnomalyMessages() {
    }

    /** "Food on Saturday was 2,100 — 2.6× your usual Saturday (≈ 800)." */
    public static String daily(String category, DayOfWeek weekday, AnomalyRules.Finding f) {
        String day = weekday.getDisplayName(TextStyle.FULL, Locale.ENGLISH);
        if (f.ratio() == null) {
            return category + " on " + day + " was " + amount(f.observed()) + " — usually nothing on a " + day + ".";
        }
        return category + " on " + day + " was " + amount(f.observed()) + " — "
                + f.ratio().setScale(1, RoundingMode.HALF_EVEN).toPlainString() + "× your usual " + day
                + " (≈ " + approx(f.baseline()) + ").";
    }

    /** "Transport this week is 40% higher than your 4-week average (3,500 vs 2,500)." */
    public static String weekly(String category, int weeks, AnomalyRules.Finding f) {
        if (f.ratio() == null) {
            return category + " this week is " + amount(f.observed()) + " — usually nothing in a week.";
        }
        long percent = f.ratio().subtract(BigDecimal.ONE).multiply(BigDecimal.valueOf(100))
                .setScale(0, RoundingMode.HALF_EVEN).longValue();
        return category + " this week is " + percent + "% higher than your " + weeks + "-week average ("
                + amount(f.observed()) + " vs " + approx(f.baseline()) + ").";
    }

    /** Whole amounts without decimals ("2,100"), otherwise two ("2,100.50"). */
    static String amount(Money m) {
        boolean whole = m.amount().stripTrailingZeros().scale() <= 0;
        return format(whole ? "#,##0" : "#,##0.00").format(m.amount());
    }

    static String approx(Money m) {
        return format("#,##0").format(m.amount().setScale(0, RoundingMode.HALF_EVEN));
    }

    private static DecimalFormat format(String pattern) {
        DecimalFormat f = new DecimalFormat(pattern, DecimalFormatSymbols.getInstance(Locale.ENGLISH));
        f.setRoundingMode(RoundingMode.HALF_EVEN);
        return f;
    }
}
