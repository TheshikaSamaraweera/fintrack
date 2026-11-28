package com.fintrack.insights;

import com.fintrack.shared.Money;

import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.Optional;

/** Runway check (SPEC §4.8): does the balance last the rest of the period at the daily limit? */
public final class Runway {

    private Runway() {
    }

    /**
     * @param daysLeft days remaining in the period including today
     * @return the projected run-out date ({@code today + floor(balance ÷ limit)} days) when
     * {@code balance < daysLeft × limit}; empty when the balance lasts or there is no limit
     */
    public static Optional<LocalDate> runOutDate(Money balance, Money dailyLimit, LocalDate today, long daysLeft) {
        if (dailyLimit == null || !dailyLimit.isPositive()) {
            return Optional.empty();
        }
        if (balance.compareTo(dailyLimit.times(daysLeft)) >= 0) {
            return Optional.empty();
        }
        if (!balance.isPositive()) {
            return Optional.of(today);
        }
        long days = balance.amount().divide(dailyLimit.amount(), 0, RoundingMode.FLOOR).longValueExact();
        return Optional.of(today.plusDays(days));
    }

    /** Informational {@code balance ÷ daysLeft}, never negative. */
    public static Money safeToSpendPerDay(Money balance, long daysLeft) {
        if (daysLeft <= 0 || !balance.isPositive()) {
            return Money.ZERO;
        }
        return balance.dividedBy(daysLeft);
    }
}
