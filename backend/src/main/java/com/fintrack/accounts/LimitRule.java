package com.fintrack.accounts;

import com.fintrack.shared.Money;

import java.time.LocalDate;
import java.util.Objects;

/** A daily limit in force from {@code effectiveFrom} until the next rule. {@code amount} null = no limit. */
public record LimitRule(Money amount, LocalDate effectiveFrom) {
    public LimitRule {
        Objects.requireNonNull(effectiveFrom, "effectiveFrom");
    }
}
