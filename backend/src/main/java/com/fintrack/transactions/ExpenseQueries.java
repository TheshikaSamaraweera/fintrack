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
}
