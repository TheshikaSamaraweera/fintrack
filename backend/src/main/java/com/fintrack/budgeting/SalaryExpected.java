package com.fintrack.budgeting;

import com.fintrack.shared.Money;

import java.time.LocalDate;
import java.util.UUID;

/**
 * A monthly income source's day has come and nothing from it was recorded this month
 * ("Did you receive your salary?"). Published at most once per source and month.
 *
 * @param expectedAmount null if the source has no expected amount
 */
public record SalaryExpected(UUID userId, UUID incomeSourceId, String sourceName, Money expectedAmount,
                             LocalDate dueDate) {
}
