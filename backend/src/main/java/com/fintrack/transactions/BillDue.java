package com.fintrack.transactions;

import com.fintrack.shared.Money;

import java.time.LocalDate;
import java.util.UUID;

/** A recurring bill's due day has come; it waits for the user to confirm or skip it (SPEC §4.14). */
public record BillDue(UUID userId, UUID dueId, UUID recurringId, String name, Money amount, LocalDate dueDate) {
}
