package com.fintrack.ledger;

import com.fintrack.shared.Money;

import java.time.Instant;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * A request to post one journal. The constructor enforces the ledger invariant: at least two legs,
 * no zero legs, no ledger account twice, and the legs sum to exactly zero.
 *
 * @param replaces    the journal this one replaces (expense edit), or null
 * @param idempotency the client's Idempotency-Key, or null
 */
public record JournalCommand(UUID userId, JournalType type, LocalDate businessDate, Instant occurredAt,
                             String description, UUID periodId, UUID replaces, Idempotency idempotency,
                             List<Leg> legs) {

    /** One posting. Positive = money into that ledger account. */
    public record Leg(LedgerAccountRef account, Money amount) {
        public Leg {
            Objects.requireNonNull(account, "account");
            Objects.requireNonNull(amount, "amount");
        }
    }

    public JournalCommand {
        Objects.requireNonNull(userId, "userId");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(businessDate, "businessDate");
        Objects.requireNonNull(occurredAt, "occurredAt");
        Objects.requireNonNull(periodId, "periodId");
        if (type == JournalType.REVERSAL) {
            throw new IllegalArgumentException("Use LedgerService.reverse for reversals");
        }
        legs = List.copyOf(legs);
        requireBalanced(legs);
    }

    /** Convenience for the common two-leg movement of {@code amount} from one ledger account to another. */
    public static JournalCommand transfer(UUID userId, JournalType type, LocalDate businessDate, Instant occurredAt,
                                          UUID periodId, LedgerAccountRef from, LedgerAccountRef to, Money amount,
                                          String description, UUID replaces, Idempotency idempotency) {
        if (!amount.isPositive()) {
            throw new IllegalArgumentException("Amount must be positive");
        }
        return new JournalCommand(userId, type, businessDate, occurredAt, description, periodId, replaces, idempotency,
                List.of(new Leg(from, amount.negate()), new Leg(to, amount)));
    }

    static void requireBalanced(List<Leg> legs) {
        if (legs.size() < 2) {
            throw new UnbalancedJournalException("A journal needs at least two postings");
        }
        Money sum = Money.ZERO;
        Set<LedgerAccountRef> seen = new HashSet<>();
        for (Leg leg : legs) {
            if (leg.amount().isZero()) {
                throw new UnbalancedJournalException("Postings must be non-zero");
            }
            if (!seen.add(leg.account())) {
                throw new UnbalancedJournalException("A ledger account appears twice in one journal");
            }
            sum = sum.plus(leg.amount());
        }
        if (!sum.isZero()) {
            throw new UnbalancedJournalException("Postings sum to " + sum + ", not 0");
        }
    }
}
