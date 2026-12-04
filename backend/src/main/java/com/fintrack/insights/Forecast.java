package com.fintrack.insights;

import com.fintrack.shared.Money;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;
import java.util.Optional;

/**
 * Month-end projection for one account (SPEC §11 Phase 4, clarified): the nightly job stores the expected
 * limit-counting spend for each remaining day; the API adds that to what was actually spent, live.
 * Today counts only what is still expected beyond today's spending so far. Bills still waiting this month
 * are added too.
 *
 * @param overspendBy how far the balance is projected to go below zero; null when it isn't
 */
public record Forecast(Money projectedSpend, Money projectedBalance, Money overspendBy, Instant computedAt) {

    /** Forecasts older than this aren't shown (the nightly job has stopped). */
    public static final Duration MAX_AGE = Duration.ofDays(3);

    /**
     * @param spentThisPeriod all spend this month so far
     * @param spentToday      today's limit-counting spend
     * @param reservedForBills this month's recurring bills not yet confirmed
     */
    public record Inputs(Money spentThisPeriod, Money balance, Money spentToday, Money reservedForBills,
                         LocalDate today, LocalDate periodEnd) {
    }

    /**
     * @param expected   expected spend per day; must cover every day from today to the period end
     * @param computedAt when the oldest of those rows was computed
     */
    public static Optional<Forecast> project(Inputs in, Map<LocalDate, Money> expected, Instant computedAt,
                                             Instant now) {
        if (computedAt == null || computedAt.isBefore(now.minus(MAX_AGE))) {
            return Optional.empty();
        }
        Money rest = Money.ZERO;
        for (LocalDate d = in.today(); !d.isAfter(in.periodEnd()); d = d.plusDays(1)) {
            Money e = expected.get(d);
            if (e == null) {
                return Optional.empty();
            }
            if (d.equals(in.today())) {
                Money left = e.minus(in.spentToday());
                rest = rest.plus(left.isPositive() ? left : Money.ZERO);
            } else {
                rest = rest.plus(e);
            }
        }
        rest = rest.plus(in.reservedForBills());
        Money balance = in.balance().minus(rest);
        return Optional.of(new Forecast(in.spentThisPeriod().plus(rest), balance,
                balance.isNegative() ? balance.negate() : null, computedAt));
    }
}
