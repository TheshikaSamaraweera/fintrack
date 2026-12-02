package com.fintrack.shared;

import java.math.BigDecimal;
import java.util.Map;

/**
 * Parses money amounts sent by clients as strings. Rejects instead of silently rounding:
 * more than 2 decimals, non-numbers, and values outside (0, 999,999,999,999.99].
 */
public final class Amounts {

    private static final BigDecimal MAX = new BigDecimal("999999999999.99");

    private Amounts() {
    }

    /** @return the parsed amount, or null after recording a message in {@code errors}. */
    public static Money positive(String field, String raw, Map<String, String> errors) {
        if (raw == null || raw.isBlank()) {
            errors.put(field, "Required");
            return null;
        }
        BigDecimal value;
        try {
            value = new BigDecimal(raw.trim());
        } catch (NumberFormatException e) {
            errors.put(field, "Must be a number like 1500.00");
            return null;
        }
        if (value.stripTrailingZeros().scale() > Money.SCALE) {
            errors.put(field, "At most 2 decimal places");
            return null;
        }
        if (value.signum() <= 0) {
            errors.put(field, "Must be greater than zero");
            return null;
        }
        if (value.compareTo(MAX) > 0) {
            errors.put(field, "Too large");
            return null;
        }
        return Money.of(value);
    }

    /** Like {@link #positive} but null/blank means "no amount". */
    public static Money optionalPositive(String field, String raw, Map<String, String> errors) {
        return raw == null || raw.isBlank() ? null : positive(field, raw, errors);
    }

    /** Like {@link #positive} but zero is allowed (e.g. "skip this line"). */
    public static Money nonNegative(String field, String raw, Map<String, String> errors) {
        if (raw != null && !raw.isBlank()) {
            try {
                BigDecimal value = new BigDecimal(raw.trim());
                if (value.signum() == 0 && value.stripTrailingZeros().scale() <= Money.SCALE) {
                    return Money.ZERO;
                }
            } catch (NumberFormatException ignored) {
                // reported by positive()
            }
        }
        return positive(field, raw, errors);
    }
}
