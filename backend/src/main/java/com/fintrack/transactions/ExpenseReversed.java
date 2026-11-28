package com.fintrack.transactions;

import java.time.LocalDate;
import java.util.UUID;

/** An expense was edited (and replaced) or deleted. Published synchronously inside the transaction. */
public record ExpenseReversed(UUID userId, UUID journalId, UUID accountId, LocalDate businessDate) {
}
