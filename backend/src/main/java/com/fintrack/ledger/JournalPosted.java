package com.fintrack.ledger;

import java.util.List;
import java.util.UUID;

/**
 * A journal (or a reversal) was written. Published synchronously inside the posting transaction, so
 * listeners (e.g. goal milestones) see the new balances and roll back with the journal.
 *
 * @param touched every ledger account that received a posting
 */
public record JournalPosted(UUID userId, UUID journalId, JournalType type, List<LedgerAccountRef> touched) {
}
