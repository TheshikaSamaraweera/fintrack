package com.fintrack.ledger;

import com.fintrack.shared.Money;
import com.fintrack.support.Api;
import com.fintrack.support.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The ledger invariants hold in the database too, not only in code. */
class LedgerDatabaseTest extends IntegrationTest {

    @Autowired
    LedgerService ledger;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    TransactionTemplate tx;

    UUID newUser() throws Exception {
        String email = Api.register(mvc).email();
        return jdbc.queryForObject("select id from app_user where email = ?", UUID.class, email);
    }

    @Test
    void randomJournalsAndReversalsKeepDerivedBalancesConsistent() throws Exception {
        UUID user = newUser();
        UUID period = UUID.randomUUID();
        List<LedgerAccountRef> refs = List.of(LedgerAccountRef.mainPool(), LedgerAccountRef.account(UUID.randomUUID()),
                LedgerAccountRef.account(UUID.randomUUID()), LedgerAccountRef.expense(UUID.randomUUID()));
        Map<LedgerAccountRef, Money> model = new HashMap<>();
        Random random = new Random(42);
        for (int i = 0; i < 60; i++) {
            LedgerAccountRef from = refs.get(random.nextInt(refs.size()));
            LedgerAccountRef to = refs.get(random.nextInt(refs.size()));
            if (from.equals(to)) {
                continue;
            }
            Money amount = Money.of(java.math.BigDecimal.valueOf(1 + random.nextInt(1_000_000), 2));
            UUID id = tx.execute(s -> ledger.post(JournalCommand.transfer(user, JournalType.TRANSFER,
                    LocalDate.of(2026, 11, 24), Instant.now(), period, from, to, amount, null, null, null))).journalId();
            if (random.nextBoolean()) {
                tx.executeWithoutResult(s -> ledger.reverse(user, id, Instant.now(), "test"));
            } else {
                model.merge(from, amount.negate(), Money::plus);
                model.merge(to, amount, Money::plus);
            }
        }
        for (LedgerAccountRef ref : refs) {
            assertThat(ledger.balance(user, ref)).isEqualTo(model.getOrDefault(ref, Money.ZERO));
        }
        assertThat(jdbc.queryForObject("""
                select coalesce(sum(p.amount), 0) from posting p join journal j on j.id = p.journal_id where j.user_id = ?
                """, java.math.BigDecimal.class, user)).isZero();
    }

    @Test
    void aJournalCanBeReversedOnlyOnce() throws Exception {
        UUID user = newUser();
        UUID id = tx.execute(s -> ledger.post(JournalCommand.transfer(user, JournalType.TRANSFER, LocalDate.of(2026, 11, 24),
                Instant.now(), UUID.randomUUID(), LedgerAccountRef.mainPool(), LedgerAccountRef.account(UUID.randomUUID()),
                Money.of(10), null, null, null))).journalId();
        UUID reversal = tx.execute(s -> ledger.reverse(user, id, Instant.now(), "x")).journalId();
        assertThatThrownBy(() -> tx.executeWithoutResult(s -> ledger.reverse(user, id, Instant.now(), "x")))
                .hasMessageContaining("not found");
        assertThatThrownBy(() -> tx.executeWithoutResult(s -> ledger.reverse(user, reversal, Instant.now(), "x")))
                .hasMessageContaining("not found");
    }

    @Test
    void databaseRejectsUnbalancedJournalsAtCommit() throws Exception {
        UUID user = newUser();
        UUID account = UUID.randomUUID();
        assertThatThrownBy(() -> tx.executeWithoutResult(s -> {
            UUID journal = UUID.randomUUID();
            jdbc.update("""
                    insert into journal (id, user_id, type, business_date, occurred_at, period_id, created_at)
                    values (?, ?, 'TRANSFER', date '2026-11-24', now(), ?, now())
                    """, journal, user, UUID.randomUUID());
            jdbc.update("insert into ledger_account (id, user_id, kind, ref_id) values (?, ?, 'ACCOUNT', ?)",
                    account, user, account);
            jdbc.update("insert into posting (journal_id, ledger_account_id, amount) values (?, ?, 100.00)", journal, account);
        })).hasMessageContaining("unbalanced");
    }

    @Test
    void databaseRejectsUpdatesToJournalsAndPostings() throws Exception {
        UUID user = newUser();
        UUID id = tx.execute(s -> ledger.post(JournalCommand.transfer(user, JournalType.TRANSFER, LocalDate.of(2026, 11, 24),
                Instant.now(), UUID.randomUUID(), LedgerAccountRef.mainPool(), LedgerAccountRef.account(UUID.randomUUID()),
                Money.of(10), null, null, null))).journalId();
        assertThatThrownBy(() -> jdbc.update("update journal set description = 'x' where id = ?", id))
                .hasMessageContaining("immutable");
        assertThatThrownBy(() -> jdbc.update("update posting set amount = amount * 2 where journal_id = ?", id))
                .hasMessageContaining("immutable");
    }
}
