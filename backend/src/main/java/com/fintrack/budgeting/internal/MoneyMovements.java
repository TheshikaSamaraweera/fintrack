package com.fintrack.budgeting.internal;

import com.fintrack.accounts.AccountsApi;
import com.fintrack.accounts.GoalDirectory;
import com.fintrack.budgeting.PeriodApi;
import com.fintrack.budgeting.WriteContext;
import com.fintrack.ledger.Idempotency;
import com.fintrack.ledger.JournalCommand;
import com.fintrack.ledger.JournalType;
import com.fintrack.ledger.LedgerAccountKind;
import com.fintrack.ledger.LedgerAccountRef;
import com.fintrack.ledger.LedgerService;
import com.fintrack.ledger.PostedJournal;
import com.fintrack.profile.ProfileApi;
import com.fintrack.shared.Amounts;
import com.fintrack.shared.ApiException;
import com.fintrack.shared.ErrorCode;
import com.fintrack.shared.Fingerprint;
import com.fintrack.shared.Money;
import com.fintrack.shared.Validation;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Optional;
import java.util.UUID;

/** Income, allocations and transfers: every pool/account movement that isn't an expense. */
@Service
class MoneyMovements {

    static final String POOL = "pool";

    private final LedgerService ledger;
    private final PeriodApi periods;
    private final AccountsApi accounts;
    private final IncomeSourceStore sources;
    private final ProfileApi profiles;
    private final GoalDirectory goals;
    private final Clock clock;

    MoneyMovements(LedgerService ledger, PeriodApi periods, AccountsApi accounts, IncomeSourceStore sources,
                   ProfileApi profiles, GoalDirectory goals, Clock clock) {
        this.ledger = ledger;
        this.periods = periods;
        this.accounts = accounts;
        this.sources = sources;
        this.profiles = profiles;
        this.goals = goals;
        this.clock = clock;
    }

    /** @param from "pool", an account id, "income:{id}" or "goal:{id}"; same for {@code to} */
    record MovementResponse(UUID journalId, JournalType type, Money amount, LocalDate businessDate, String from,
                            String to) {
    }

    @Transactional
    MovementResponse recordIncome(UUID userId, IncomeController.IncomeRequest request, String idempotencyKey) {
        Validation v = new Validation();
        UUID sourceId = v.uuid("incomeSourceId", request.incomeSourceId(), true);
        Money amount = Amounts.positive("amount", request.amount(), v.errors());
        LocalDate date = optionalDate(v, "date", request.date());
        v.throwIfInvalid();
        Idempotency idem = Idempotency.fromHeader(idempotencyKey,
                Fingerprint.of("income", sourceId, amount, request.date()));

        LocalDate today = profiles.today(userId);
        LocalDate businessDate = date != null ? date : today;
        rejectFuture(businessDate, today);
        WriteContext ctx = periods.beginWrite(userId, businessDate);
        Optional<PostedJournal> replay = ledger.findReplay(userId, idem);
        if (replay.isPresent()) {
            return replayed(userId, replay.get().journalId());
        }
        sources.findActive(userId, sourceId).orElseThrow(() -> ApiException.notFound("Income source not found"));
        PostedJournal posted = ledger.post(JournalCommand.transfer(userId, JournalType.INCOME, businessDate,
                clock.instant(), ctx.periodId(), LedgerAccountRef.income(sourceId), LedgerAccountRef.mainPool(),
                amount, null, null, idem));
        return new MovementResponse(posted.journalId(), JournalType.INCOME, amount, businessDate,
                "income:" + sourceId, POOL);
    }

    /** Allocate from the main pool to an account or a goal (SPEC §4.6). */
    @Transactional
    MovementResponse allocate(UUID userId, String toType, String toId, String rawAmount, String idempotencyKey) {
        Validation v = new Validation();
        boolean toGoal = toType != null && toType.strip().equalsIgnoreCase("GOAL");
        if (toType == null || !(toGoal || toType.strip().equalsIgnoreCase("ACCOUNT"))) {
            v.reject("toType", "Must be ACCOUNT or GOAL");
        }
        UUID targetId = v.uuid("toId", toId, true);
        Money amount = Amounts.positive("amount", rawAmount, v.errors());
        v.throwIfInvalid();
        LedgerAccountRef to = toGoal ? LedgerAccountRef.goal(targetId) : LedgerAccountRef.account(targetId);
        Idempotency idem = Idempotency.fromHeader(idempotencyKey,
                toGoal ? Fingerprint.of("allocation", "goal", targetId, amount)
                        : Fingerprint.of("allocation", targetId, amount));

        LocalDate today = profiles.today(userId);
        WriteContext ctx = periods.beginWrite(userId, today);
        Optional<PostedJournal> replay = ledger.findReplay(userId, idem);
        if (replay.isPresent()) {
            return replayed(userId, replay.get().journalId());
        }
        if (toGoal) {
            if (!goals.isOpen(userId, targetId)) {
                throw ApiException.notFound("Goal not found");
            }
        } else {
            accounts.requireActive(userId, targetId);
        }
        requirePoolCovers(userId, amount);
        PostedJournal posted = ledger.post(JournalCommand.transfer(userId, JournalType.ALLOCATION, today,
                clock.instant(), ctx.periodId(), LedgerAccountRef.mainPool(), to, amount, null, null, idem));
        return new MovementResponse(posted.journalId(), JournalType.ALLOCATION, amount, today, POOL, label(to));
    }

    /**
     * Between accounts, or account ↔ pool (SPEC §4.5). The source can't go below zero:
     * {@code 422 INSUFFICIENT_POOL} from the pool, {@code 422 INSUFFICIENT_BALANCE} from an account.
     */
    @Transactional
    MovementResponse transfer(UUID userId, String rawFrom, String rawTo, String rawAmount, String rawNote,
                              String idempotencyKey) {
        Validation v = new Validation();
        LedgerAccountRef from = endpoint(v, "from", rawFrom);
        LedgerAccountRef to = endpoint(v, "to", rawTo);
        Money amount = Amounts.positive("amount", rawAmount, v.errors());
        String note = v.optionalText("note", rawNote, 200);
        if (from != null && from.equals(to)) {
            v.reject("to", "Choose a different destination");
        }
        v.throwIfInvalid();
        Idempotency idem = Idempotency.fromHeader(idempotencyKey, Fingerprint.of("transfer", from, to, amount, note));

        LocalDate today = profiles.today(userId);
        WriteContext ctx = periods.beginWrite(userId, today);
        Optional<PostedJournal> replay = ledger.findReplay(userId, idem);
        if (replay.isPresent()) {
            return replayed(userId, replay.get().journalId());
        }
        for (LedgerAccountRef ref : new LedgerAccountRef[]{from, to}) {
            if (ref.kind() == LedgerAccountKind.ACCOUNT) {
                accounts.requireActive(userId, ref.refId());
            }
        }
        if (from.kind() == LedgerAccountKind.MAIN_POOL) {
            requirePoolCovers(userId, amount);
        } else if (ledger.balance(userId, from).compareTo(amount) < 0) {
            throw ApiException.unprocessable(ErrorCode.INSUFFICIENT_BALANCE,
                    "The account balance is " + ledger.balance(userId, from) + ", less than " + amount);
        }
        PostedJournal posted = ledger.post(JournalCommand.transfer(userId, JournalType.TRANSFER, today,
                clock.instant(), ctx.periodId(), from, to, amount, note, null, idem));
        return new MovementResponse(posted.journalId(), JournalType.TRANSFER, amount, today, label(from), label(to));
    }

    private void requirePoolCovers(UUID userId, Money amount) {
        Money pool = ledger.balance(userId, LedgerAccountRef.mainPool());
        if (pool.compareTo(amount) < 0) {
            throw ApiException.unprocessable(ErrorCode.INSUFFICIENT_POOL,
                    "The main pool has " + pool + ", less than " + amount);
        }
    }

    private MovementResponse replayed(UUID userId, UUID journalId) {
        LedgerService.JournalInfo info = ledger.find(userId, journalId).orElseThrow();
        JournalCommand.Leg out = info.legs().stream().filter(l -> l.amount().isNegative()).findFirst().orElseThrow();
        JournalCommand.Leg in = info.legs().stream().filter(l -> l.amount().isPositive()).findFirst().orElseThrow();
        return new MovementResponse(journalId, info.type(), in.amount(), info.businessDate(), label(out.account()),
                label(in.account()));
    }

    private static String label(LedgerAccountRef ref) {
        return switch (ref.kind()) {
            case MAIN_POOL -> POOL;
            case INCOME -> "income:" + ref.refId();
            case GOAL -> "goal:" + ref.refId();
            default -> ref.refId().toString();
        };
    }

    private static LedgerAccountRef endpoint(Validation v, String field, String raw) {
        if (raw != null && raw.strip().equalsIgnoreCase(POOL)) {
            return LedgerAccountRef.mainPool();
        }
        UUID id = v.uuid(field, raw, true);
        return id == null ? null : LedgerAccountRef.account(id);
    }

    static LocalDate optionalDate(Validation v, String field, String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return LocalDate.parse(raw.strip());
        } catch (DateTimeParseException e) {
            v.reject(field, "Use YYYY-MM-DD");
            return null;
        }
    }

    static void rejectFuture(LocalDate date, LocalDate today) {
        if (date.isAfter(today)) {
            new Validation().reject("date", "Can't be in the future").throwIfInvalid();
        }
    }
}
