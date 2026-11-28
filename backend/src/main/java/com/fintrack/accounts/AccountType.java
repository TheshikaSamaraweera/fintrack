package com.fintrack.accounts;

public enum AccountType {
    SPENDING, FAMILY, SAVINGS, FIXED_DEPOSIT;

    /** SPENDING and FAMILY accounts support daily limits (SPEC §4.5). */
    public boolean supportsDailyLimit() {
        return this == SPENDING || this == FAMILY;
    }
}
