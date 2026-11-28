package com.fintrack.ledger;

import com.fintrack.shared.Money;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Combinators;
import net.jqwik.api.ForAll;
import net.jqwik.api.From;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.jqwik.api.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Property-based ledger invariants (SPEC §10) over random journal sequences, using an in-memory ledger. */
class LedgerPropertiesTest {

    static final List<LedgerAccountRef> REFS = List.of(LedgerAccountRef.mainPool(),
            LedgerAccountRef.account(new UUID(0, 1)), LedgerAccountRef.account(new UUID(0, 2)),
            LedgerAccountRef.expense(new UUID(0, 3)), LedgerAccountRef.income(new UUID(0, 4)));

    record Move(int from, int to, long cents, boolean reverseLater) {
    }

    @Provide
    Arbitrary<Move> moves() {
        return Combinators.combine(Arbitraries.integers().between(0, REFS.size() - 1),
                        Arbitraries.integers().between(0, REFS.size() - 1),
                        Arbitraries.longs().between(1, 10_000_000_00L), Arbitraries.of(true, false))
                .as(Move::new).filter(m -> m.from() != m.to());
    }

    static JournalCommand command(Move m) {
        return JournalCommand.transfer(UUID.randomUUID(), JournalType.TRANSFER, LocalDate.of(2026, 11, 24),
                Instant.EPOCH, UUID.randomUUID(), REFS.get(m.from()), REFS.get(m.to()),
                Money.of(BigDecimal.valueOf(m.cents(), 2)), null, null, null);
    }

    static void apply(Map<LedgerAccountRef, Money> balances, List<JournalCommand.Leg> legs) {
        legs.forEach(l -> balances.merge(l.account(), l.amount(), Money::plus));
    }

    static List<JournalCommand.Leg> mirror(List<JournalCommand.Leg> legs) {
        return legs.stream().map(l -> new JournalCommand.Leg(l.account(), l.amount().negate())).toList();
    }

    @Property
    void balancesAlwaysSumToZero(@ForAll @Size(max = 60) List<@From("moves") Move> moves) {
        Map<LedgerAccountRef, Money> balances = new HashMap<>();
        for (Move m : moves) {
            apply(balances, command(m).legs());
            Money total = balances.values().stream().reduce(Money.ZERO, Money::plus);
            assertThat(total).isEqualTo(Money.ZERO);
        }
    }

    @Property
    void reversingJournalsRestoresBalances(@ForAll @Size(max = 60) List<@From("moves") Move> moves) {
        Map<LedgerAccountRef, Money> balances = new HashMap<>();
        Map<LedgerAccountRef, Money> kept = new HashMap<>();
        List<List<JournalCommand.Leg>> toReverse = new ArrayList<>();
        for (Move m : moves) {
            List<JournalCommand.Leg> legs = command(m).legs();
            apply(balances, legs);
            if (m.reverseLater()) {
                toReverse.add(legs);
            } else {
                apply(kept, legs);
            }
        }
        for (List<JournalCommand.Leg> legs : toReverse) {
            List<JournalCommand.Leg> reversal = mirror(legs);
            JournalCommand.requireBalanced(reversal); // a reversal is itself a balanced journal
            apply(balances, reversal);
        }
        for (LedgerAccountRef ref : REFS) {
            assertThat(balances.getOrDefault(ref, Money.ZERO)).isEqualTo(kept.getOrDefault(ref, Money.ZERO));
        }
    }

    @Property
    void anyNonZeroImbalanceIsRejected(@ForAll("moves") Move m,
                                       @ForAll @net.jqwik.api.constraints.LongRange(min = 1, max = 100_000) long skewCents) {
        List<JournalCommand.Leg> legs = new ArrayList<>(command(m).legs());
        JournalCommand.Leg first = legs.get(0);
        legs.set(0, new JournalCommand.Leg(first.account(), first.amount().plus(Money.of(BigDecimal.valueOf(skewCents, 2)))));
        if (legs.get(0).amount().isZero()) {
            return;
        }
        assertThatThrownBy(() -> JournalCommand.requireBalanced(legs)).isInstanceOf(UnbalancedJournalException.class);
    }
}
