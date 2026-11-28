package com.fintrack.ledger;

/** A programming error: code tried to post a journal that breaks the ledger invariant. */
public class UnbalancedJournalException extends IllegalArgumentException {
    public UnbalancedJournalException(String message) {
        super(message);
    }
}
