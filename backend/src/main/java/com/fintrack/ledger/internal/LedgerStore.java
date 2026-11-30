package com.fintrack.ledger.internal;

import com.fintrack.ledger.Idempotency;
import com.fintrack.ledger.JournalType;
import com.fintrack.ledger.LedgerAccountKind;
import com.fintrack.ledger.LedgerAccountRef;
import com.fintrack.shared.Money;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Plain-JDBC access to ledger tables (native-image friendly, no reflection-based mapping). */
@Repository
public class LedgerStore {

    private final JdbcTemplate jdbc;

    LedgerStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record JournalRow(UUID id, JournalType type, LocalDate businessDate, UUID periodId, boolean reversed) {
    }

    public record PostingRow(UUID ledgerAccountId, Money amount) {
    }

    public record IdempotentJournal(UUID journalId, String requestHash) {
    }

    /** Returns the ledger account id for {@code ref}, creating the ledger account on first use. */
    public UUID resolveAccount(UUID userId, LedgerAccountRef ref) {
        jdbc.update("""
                insert into ledger_account (id, user_id, kind, ref_id) values (?, ?, ?, ?)
                on conflict (user_id, kind, ref_id) do nothing
                """, UUID.randomUUID(), userId, ref.kind().name(), ref.refId());
        return jdbc.queryForObject("select id from ledger_account where user_id = ? and kind = ? and ref_id = ?",
                UUID.class, userId, ref.kind().name(), ref.refId());
    }

    public LedgerAccountRef refOf(UUID ledgerAccountId) {
        return jdbc.queryForObject("select kind, ref_id from ledger_account where id = ?",
                (rs, i) -> new LedgerAccountRef(LedgerAccountKind.valueOf(rs.getString(1)), rs.getObject(2, UUID.class)),
                ledgerAccountId);
    }

    public void insertJournal(UUID id, UUID userId, JournalType type, LocalDate businessDate, Instant occurredAt,
                              String description, UUID periodId, UUID reversalOf, UUID replaces,
                              Idempotency idempotency, Instant createdAt) {
        jdbc.update("""
                        insert into journal (id, user_id, type, business_date, occurred_at, description, period_id,
                                             reversal_of, replaces, idempotency_key, request_hash, created_at)
                        values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                        """, id, userId, type.name(), Date.valueOf(businessDate), Timestamp.from(occurredAt), description,
                periodId, reversalOf, replaces, idempotency == null ? null : idempotency.key(),
                idempotency == null ? null : idempotency.fingerprint(), Timestamp.from(createdAt));
    }

    public void insertPosting(UUID journalId, UUID ledgerAccountId, Money amount) {
        jdbc.update("insert into posting (journal_id, ledger_account_id, amount) values (?, ?, ?)",
                journalId, ledgerAccountId, amount.amount());
    }

    public Optional<IdempotentJournal> findByIdempotencyKey(UUID userId, String key) {
        return jdbc.query("select id, request_hash from journal where user_id = ? and idempotency_key = ?",
                        (rs, i) -> new IdempotentJournal(rs.getObject(1, UUID.class), rs.getString(2)), userId, key)
                .stream().findFirst();
    }

    public Optional<JournalRow> findJournal(UUID userId, UUID journalId) {
        return jdbc.query("""
                        select j.id, j.type, j.business_date, j.period_id,
                               exists (select 1 from journal r where r.reversal_of = j.id) as reversed
                        from journal j where j.id = ? and j.user_id = ?
                        """,
                (rs, i) -> new JournalRow(rs.getObject(1, UUID.class), JournalType.valueOf(rs.getString(2)),
                        rs.getDate(3).toLocalDate(), rs.getObject(4, UUID.class), rs.getBoolean(5)),
                journalId, userId).stream().findFirst();
    }

    public List<PostingRow> postingsOf(UUID journalId) {
        return jdbc.query("select ledger_account_id, amount from posting where journal_id = ? order by id",
                (rs, i) -> new PostingRow(rs.getObject(1, UUID.class), Money.of(rs.getBigDecimal(2))), journalId);
    }

    public Money balance(UUID userId, LedgerAccountRef ref, LocalDate through) {
        String sql = """
                select coalesce(sum(p.amount), 0)
                from posting p
                join ledger_account la on la.id = p.ledger_account_id
                join journal j on j.id = p.journal_id
                where la.user_id = ? and la.kind = ? and la.ref_id = ?
                """ + (through == null ? "" : " and j.business_date <= ?");
        Object[] args = through == null
                ? new Object[]{userId, ref.kind().name(), ref.refId()}
                : new Object[]{userId, ref.kind().name(), ref.refId(), Date.valueOf(through)};
        return Money.of(jdbc.queryForObject(sql, java.math.BigDecimal.class, args));
    }

    public Map<UUID, Money> balances(UUID userId, LedgerAccountKind kind) {
        Map<UUID, Money> result = new HashMap<>();
        jdbc.query("""
                select la.ref_id, coalesce(sum(p.amount), 0)
                from ledger_account la
                left join posting p on p.ledger_account_id = la.id
                where la.user_id = ? and la.kind = ?
                group by la.ref_id
                """, rs -> {
            result.put(rs.getObject(1, UUID.class), Money.of(rs.getBigDecimal(2)));
        }, userId, kind.name());
        return result;
    }

    public boolean hasPostings(UUID userId, LedgerAccountRef ref) {
        Boolean exists = jdbc.queryForObject("""
                select exists (select 1 from posting p join ledger_account la on la.id = p.ledger_account_id
                               where la.user_id = ? and la.kind = ? and la.ref_id = ?)
                """, Boolean.class, userId, ref.kind().name(), ref.refId());
        return Boolean.TRUE.equals(exists);
    }

    public Map<JournalType, Money> netFlows(UUID userId, LedgerAccountRef ref, LocalDate from, LocalDate to) {
        Map<JournalType, Money> result = new EnumMap<>(JournalType.class);
        jdbc.query("""
                select j.type, sum(p.amount)
                from posting p
                join ledger_account la on la.id = p.ledger_account_id
                join journal j on j.id = p.journal_id
                where la.user_id = ? and la.kind = ? and la.ref_id = ?
                  and j.business_date between ? and ?
                  and j.type <> 'REVERSAL'
                  and not exists (select 1 from journal r where r.reversal_of = j.id)
                group by j.type
                """, rs -> {
            result.put(JournalType.valueOf(rs.getString(1)), Money.of(rs.getBigDecimal(2)));
        }, userId, ref.kind().name(), ref.refId(), Date.valueOf(from), Date.valueOf(to));
        return result;
    }

    public record MovementRow(UUID journalId, JournalType type, LocalDate businessDate, Instant occurredAt,
                              Money amount, LedgerAccountKind counterKind, UUID counterRefId, String description) {
    }

    /**
     * Movements into/out of {@code ref}, newest first. Reversals and reversed journals are left out. The
     * counterparty is the largest opposite leg (journals here have two legs).
     */
    public List<MovementRow> movements(UUID userId, LedgerAccountRef ref, int limit) {
        return jdbc.query("""
                        select j.id, j.type, j.business_date, j.occurred_at, p.amount, cla.kind, cla.ref_id, j.description
                        from posting p
                        join ledger_account la on la.id = p.ledger_account_id
                        join journal j on j.id = p.journal_id
                        join lateral (select p2.ledger_account_id from posting p2
                                      where p2.journal_id = j.id and p2.id <> p.id
                                      order by abs(p2.amount) desc limit 1) other on true
                        join ledger_account cla on cla.id = other.ledger_account_id
                        where la.user_id = ? and la.kind = ? and la.ref_id = ?
                          and j.type <> 'REVERSAL'
                          and not exists (select 1 from journal r where r.reversal_of = j.id)
                        order by j.occurred_at desc, p.id desc
                        limit ?
                        """, (rs, i) -> new MovementRow(rs.getObject(1, UUID.class), JournalType.valueOf(rs.getString(2)),
                        rs.getDate(3).toLocalDate(), rs.getTimestamp(4).toInstant(), Money.of(rs.getBigDecimal(5)),
                        LedgerAccountKind.valueOf(rs.getString(6)), rs.getObject(7, UUID.class), rs.getString(8)),
                userId, ref.kind().name(), ref.refId(), limit);
    }
}
