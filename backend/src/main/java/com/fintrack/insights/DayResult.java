package com.fintrack.insights;

import com.fintrack.shared.Money;

import java.time.LocalDate;
import java.util.Objects;

/**
 * One account's result for one business date (SPEC §4.8): {@code result = limit − spent}.
 * Saved money stays in the balance and is never added to the next day's limit; overspend already
 * reduced the balance and is never subtracted from the next day's limit.
 */
public record DayResult(LocalDate date, Money limit, Money spent, Money result, DayStatus status) {

    public DayResult {
        Objects.requireNonNull(date, "date");
        Objects.requireNonNull(limit, "limit");
        Objects.requireNonNull(spent, "spent");
    }

    public static DayResult of(LocalDate date, Money limit, Money spent) {
        Money result = limit.minus(spent);
        DayStatus status = result.isPositive() ? DayStatus.SAVED
                : result.isNegative() ? DayStatus.EXCEEDED : DayStatus.ON_TARGET;
        return new DayResult(date, limit, spent, result, status);
    }
}
