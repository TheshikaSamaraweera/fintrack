package com.fintrack.accounts;

import com.fintrack.shared.Money;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Objects;

/**
 * Fixed deposit terms (SPEC §4.5). The figures here are for display only: interest is simple interest on
 * actual/365 days. Nothing is posted automatically; the user records interest when the bank pays it.
 *
 * @param ratePct interest rate, percent per year
 */
public record FixedDeposit(Money principal, BigDecimal ratePct, LocalDate startDate, LocalDate maturityDate,
                           boolean autoRenew) {

    public static final int REMINDER_DAYS_BEFORE = 7;
    private static final BigDecimal DAYS_PER_YEAR = BigDecimal.valueOf(365);
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    public FixedDeposit {
        Objects.requireNonNull(principal, "principal");
        Objects.requireNonNull(ratePct, "ratePct");
        Objects.requireNonNull(startDate, "startDate");
        Objects.requireNonNull(maturityDate, "maturityDate");
    }

    public long termDays() {
        return ChronoUnit.DAYS.between(startDate, maturityDate);
    }

    public Money expectedInterest() {
        BigDecimal interest = principal.amount().multiply(ratePct).multiply(BigDecimal.valueOf(termDays()))
                .divide(HUNDRED.multiply(DAYS_PER_YEAR), Money.SCALE, Money.ROUNDING);
        return Money.of(interest);
    }

    public Money maturityValue() {
        return principal.plus(expectedInterest());
    }

    public long daysToMaturity(LocalDate today) {
        return Math.max(0, ChronoUnit.DAYS.between(today, maturityDate));
    }

    public LocalDate reminderDate() {
        return maturityDate.minusDays(REMINDER_DAYS_BEFORE);
    }
}
