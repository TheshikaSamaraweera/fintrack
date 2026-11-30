package com.fintrack.transactions;

import com.fintrack.shared.Money;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Read-only spending queries for other modules. Edited/deleted expenses are never counted.
 * All ranges are inclusive business dates.
 */
public interface ExpenseQueries {

    /** Spend that counts against the daily limit (excludes {@code excludedFromLimit}), per business date. */
    Map<LocalDate, Money> limitSpendByDay(UUID userId, UUID accountId, LocalDate from, LocalDate to);

    /** All spend (including excluded expenses). */
    Money totalSpent(UUID userId, UUID accountId, LocalDate from, LocalDate to);

    /** All spend per category, largest first. {@code accountId} null = all accounts. */
    List<CategoryTotal> byCategory(UUID userId, UUID accountId, LocalDate from, LocalDate to);

    /**
     * Limit-counting spend (as {@link #limitSpendByDay}) per business date and category. Used for anomaly
     * baselines; expenses excluded from the daily limit (rent, bills) are left out.
     */
    Map<LocalDate, Map<UUID, Money>> limitSpendByDayAndCategory(UUID userId, UUID accountId, LocalDate from,
                                                                LocalDate to);

    /** Number of distinct business dates up to {@code through} with at least one limit-counting expense. */
    int daysWithLimitSpend(UUID userId, UUID accountId, LocalDate through);

    /** Business date of the account's earliest limit-counting expense, if any. */
    java.util.Optional<LocalDate> firstLimitSpendDate(UUID userId, UUID accountId);

    /** All of the user's categories (archived included), by id. */
    Map<UUID, CategoryRef> categories(UUID userId);

    /** All spend across all accounts (including excluded expenses). */
    Money totalSpentAll(UUID userId, LocalDate from, LocalDate to);
}
