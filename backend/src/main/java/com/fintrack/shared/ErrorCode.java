package com.fintrack.shared;

/** Stable error codes returned in the {@code code} field of problem responses (SPEC §6). */
public enum ErrorCode {
    VALIDATION_FAILED,
    NOT_FOUND,
    PERIOD_CLOSED,
    INSUFFICIENT_POOL,
    INSUFFICIENT_BALANCE,
    ACCOUNT_NOT_EMPTY,
    ACCOUNT_TYPE_LOCKED,
    GOAL_NOT_EMPTY,
    SUGGESTION_NOT_PENDING,
    DUE_NOT_PENDING,
    DUPLICATE_REQUEST,
    UNAUTHORIZED,
    FORBIDDEN,
    EMAIL_TAKEN,
    RATE_LIMITED,
    INTERNAL_ERROR
}
