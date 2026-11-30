package com.fintrack.ledger;

import com.fintrack.ledger.internal.LedgerStore;
import com.fintrack.shared.ApiException;
import com.fintrack.shared.ErrorCode;
import com.fintrack.shared.Money;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * The only writer of journals and postings (SPEC §5.1, §7.1). Balances are always derived
 * from postings. Journals are immutable: an edit or delete is a {@link #reverse reversal}.
 *
 * <p>Callers are expected to hold the per-user write lock (budgeting's {@code PeriodApi.beginWrite})
 * so balance checks and idempotency lookups don't race.
 */
@Service
public class LedgerService {

    private final LedgerStore store;
    private final Clock clock;
    private final ApplicationEventPublisher events;

    LedgerService(LedgerStore store, Clock clock, ApplicationEventPublisher events) {
        this.store = store;
        this.clock = clock;
        this.events = events;
    }

    /**
     * Finds an earlier journal posted with this Idempotency-Key. Same body → that journal
     * ({@code created=false}); different body → {@code 409 DUPLICATE_REQUEST}.
     * Call this before business checks (like balances) so a retried request returns the original result.
     */
    @Transactional(readOnly = true)
    public Optional<PostedJournal> findReplay(UUID userId, Idempotency idempotency) {
        if (idempotency == null) {
            return Optional.empty();
        }
        return store.findByIdempotencyKey(userId, idempotency.key()).map(existing -> {
            if (!existing.requestHash().equals(idempotency.fingerprint())) {
                throw ApiException.conflict(ErrorCode.DUPLICATE_REQUEST,
                        "This Idempotency-Key was already used with a different request");
            }
            return new PostedJournal(existing.journalId(), false);
        });
    }

    @Transactional
    public PostedJournal post(JournalCommand command) {
        Optional<PostedJournal> replay = findReplay(command.userId(), command.idempotency());
        if (replay.isPresent()) {
            return replay.get();
        }
        UUID journalId = UUID.randomUUID();
        store.insertJournal(journalId, command.userId(), command.type(), command.businessDate(), command.occurredAt(),
                command.description(), command.periodId(), null, command.replaces(), command.idempotency(),
                clock.instant());
        for (JournalCommand.Leg leg : command.legs()) {
            store.insertPosting(journalId, store.resolveAccount(command.userId(), leg.account()), leg.amount());
        }
        events.publishEvent(new JournalPosted(command.userId(), journalId, command.type(),
                command.legs().stream().map(JournalCommand.Leg::account).toList()));
        return new PostedJournal(journalId, true);
    }

    /**
     * Posts the mirror image of a journal, dated on the original's business date and period so day
     * results and period totals for that day are corrected in place.
     *
     * @throws ApiException 404 if the journal doesn't exist for this user, is itself a reversal, or was already reversed
     */
    @Transactional
    public PostedJournal reverse(UUID userId, UUID journalId, Instant occurredAt, String description) {
        LedgerStore.JournalRow original = store.findJournal(userId, journalId)
                .filter(j -> j.type() != JournalType.REVERSAL && !j.reversed())
                .orElseThrow(() -> ApiException.notFound("Journal not found"));
        UUID reversalId = UUID.randomUUID();
        store.insertJournal(reversalId, userId, JournalType.REVERSAL, original.businessDate(), occurredAt,
                description, original.periodId(), journalId, null, null, clock.instant());
        List<LedgerAccountRef> touched = new java.util.ArrayList<>();
        for (LedgerStore.PostingRow p : store.postingsOf(journalId)) {
            store.insertPosting(reversalId, p.ledgerAccountId(), p.amount().negate());
            touched.add(store.refOf(p.ledgerAccountId()));
        }
        events.publishEvent(new JournalPosted(userId, reversalId, JournalType.REVERSAL, touched));
        return new PostedJournal(reversalId, true);
    }

    @Transactional(readOnly = true)
    public Money balance(UUID userId, LedgerAccountRef ref) {
        return store.balance(userId, ref, null);
    }

    /** Balance including every journal dated on or before {@code date}. */
    @Transactional(readOnly = true)
    public Money balanceThrough(UUID userId, LedgerAccountRef ref, LocalDate date) {
        return store.balance(userId, ref, date);
    }

    /** Current balances of all ledger accounts of one kind, keyed by ref id (absent = never posted to). */
    @Transactional(readOnly = true)
    public Map<UUID, Money> balances(UUID userId, LedgerAccountKind kind) {
        return store.balances(userId, kind);
    }

    @Transactional(readOnly = true)
    public boolean hasPostings(UUID userId, LedgerAccountRef ref) {
        return store.hasPostings(userId, ref);
    }

    /**
     * Net amount moved into (positive) or out of (negative) {@code ref}, per journal type, for journals dated
     * in {@code [from, to]}. Reversed journals and their reversals are left out, so an edited expense counts once.
     */
    @Transactional(readOnly = true)
    public Map<JournalType, Money> netFlows(UUID userId, LedgerAccountRef ref, LocalDate from, LocalDate to) {
        return store.netFlows(userId, ref, from, to);
    }

    /** Journal type and whether it has been reversed; empty if it doesn't belong to the user. */
    @Transactional(readOnly = true)
    public Optional<JournalInfo> find(UUID userId, UUID journalId) {
        return store.findJournal(userId, journalId)
                .map(j -> new JournalInfo(j.id(), j.type(), j.businessDate(), j.periodId(), j.reversed(),
                        store.postingsOf(journalId).stream()
                                .map(p -> new JournalCommand.Leg(store.refOf(p.ledgerAccountId()), p.amount()))
                                .toList()));
    }

    /** Movements into (positive) or out of (negative) {@code ref}, newest first; reversed ones are left out. */
    @Transactional(readOnly = true)
    public List<Movement> movements(UUID userId, LedgerAccountRef ref, int limit) {
        return store.movements(userId, ref, limit).stream()
                .map(m -> new Movement(m.journalId(), m.type(), m.businessDate(), m.occurredAt(), m.amount(),
                        new LedgerAccountRef(m.counterKind(), m.counterRefId()), m.description()))
                .toList();
    }

    /** @param counterparty where the money came from (amount &gt; 0) or went to (amount &lt; 0) */
    public record Movement(UUID journalId, JournalType type, LocalDate businessDate, Instant occurredAt, Money amount,
                           LedgerAccountRef counterparty, String description) {
    }

    public record JournalInfo(UUID id, JournalType type, LocalDate businessDate, UUID periodId, boolean reversed,
                              List<JournalCommand.Leg> legs) {
    }
}
