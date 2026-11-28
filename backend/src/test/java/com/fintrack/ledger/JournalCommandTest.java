package com.fintrack.ledger;

import com.fintrack.shared.Money;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JournalCommandTest {

    static final UUID USER = UUID.randomUUID();
    static final UUID PERIOD = UUID.randomUUID();
    static final LedgerAccountRef A = LedgerAccountRef.account(UUID.randomUUID());
    static final LedgerAccountRef B = LedgerAccountRef.account(UUID.randomUUID());
    static final LedgerAccountRef C = LedgerAccountRef.expense(UUID.randomUUID());

    static JournalCommand journal(JournalCommand.Leg... legs) {
        return new JournalCommand(USER, JournalType.TRANSFER, LocalDate.of(2026, 11, 24), Instant.EPOCH, null, PERIOD,
                null, null, List.of(legs));
    }

    static JournalCommand.Leg leg(LedgerAccountRef ref, String amount) {
        return new JournalCommand.Leg(ref, Money.of(amount));
    }

    @Test
    void acceptsBalancedJournals() {
        assertThat(journal(leg(A, "-100.00"), leg(B, "100.00")).legs()).hasSize(2);
        assertThat(journal(leg(A, "-100.00"), leg(B, "60.50"), leg(C, "39.50")).legs()).hasSize(3);
    }

    @Test
    void rejectsJournalsThatDoNotSumToZero() {
        assertThatThrownBy(() -> journal(leg(A, "-100.00"), leg(B, "99.99")))
                .isInstanceOf(UnbalancedJournalException.class).hasMessageContaining("-0.01");
    }

    @Test
    void rejectsSingleLegZeroLegAndRepeatedAccount() {
        assertThatThrownBy(() -> journal(leg(A, "0.00"))).isInstanceOf(UnbalancedJournalException.class);
        assertThatThrownBy(() -> journal(leg(A, "0.00"), leg(B, "0.00"))).isInstanceOf(UnbalancedJournalException.class);
        assertThatThrownBy(() -> journal(leg(A, "-5.00"), leg(A, "5.00"))).isInstanceOf(UnbalancedJournalException.class);
    }

    @Test
    void transferHelperMovesAPositiveAmount() {
        JournalCommand cmd = JournalCommand.transfer(USER, JournalType.EXPENSE, LocalDate.of(2026, 11, 24), Instant.EPOCH,
                PERIOD, A, C, Money.of("1200"), null, null, null);
        assertThat(cmd.legs()).containsExactly(leg(A, "-1200.00"), leg(C, "1200.00"));
        assertThatThrownBy(() -> JournalCommand.transfer(USER, JournalType.EXPENSE, LocalDate.of(2026, 11, 24),
                Instant.EPOCH, PERIOD, A, C, Money.of("-1"), null, null, null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void reversalsCannotBePostedDirectly() {
        assertThatThrownBy(() -> new JournalCommand(USER, JournalType.REVERSAL, LocalDate.of(2026, 11, 24),
                Instant.EPOCH, null, PERIOD, null, null, List.of(leg(A, "-1.00"), leg(B, "1.00"))))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
