package com.fintrack.ledger;

import java.util.Objects;
import java.util.UUID;

/** Identifies a ledger account by what it represents: the pool, an income source, an account, a category, a goal. */
public record LedgerAccountRef(LedgerAccountKind kind, UUID refId) {

    public static final UUID POOL_REF = new UUID(0, 0);

    public LedgerAccountRef {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(refId, "refId");
    }

    public static LedgerAccountRef mainPool() {
        return new LedgerAccountRef(LedgerAccountKind.MAIN_POOL, POOL_REF);
    }

    public static LedgerAccountRef income(UUID incomeSourceId) {
        return new LedgerAccountRef(LedgerAccountKind.INCOME, incomeSourceId);
    }

    public static LedgerAccountRef account(UUID accountId) {
        return new LedgerAccountRef(LedgerAccountKind.ACCOUNT, accountId);
    }

    public static LedgerAccountRef expense(UUID categoryId) {
        return new LedgerAccountRef(LedgerAccountKind.EXPENSE, categoryId);
    }

    public static LedgerAccountRef goal(UUID goalId) {
        return new LedgerAccountRef(LedgerAccountKind.GOAL, goalId);
    }
}
