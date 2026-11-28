package com.fintrack.transactions;

import java.time.LocalDate;
import java.util.UUID;

/** Published synchronously inside the posting transaction. */
public record ExpenseRecorded(UUID userId, UUID journalId, UUID accountId, LocalDate businessDate) {
}
