package com.fintrack.insights;

import com.fintrack.shared.Money;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** Calendar heatmap shade (SPEC §4.10): how far a day's result was from 0, relative to its limit. */
public final class HeatmapScale {

    private HeatmapScale() {
    }

    /** 0 = exactly on target; 1–4 = up to 25/50/75/100%+ of the limit saved or exceeded. */
    public static int intensity(Money result, Money limit) {
        if (result.isZero() || limit == null || !limit.isPositive()) {
            return 0;
        }
        BigDecimal share = result.amount().abs().divide(limit.amount(), 4, RoundingMode.HALF_EVEN);
        if (share.compareTo(new BigDecimal("0.25")) <= 0) {
            return 1;
        }
        if (share.compareTo(new BigDecimal("0.50")) <= 0) {
            return 2;
        }
        if (share.compareTo(new BigDecimal("0.75")) <= 0) {
            return 3;
        }
        return 4;
    }
}
