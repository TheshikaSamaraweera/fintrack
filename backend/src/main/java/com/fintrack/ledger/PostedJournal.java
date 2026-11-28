package com.fintrack.ledger;

import java.util.UUID;

/** @param created false when an earlier request with the same Idempotency-Key and body is being replayed. */
public record PostedJournal(UUID journalId, boolean created) {
}
