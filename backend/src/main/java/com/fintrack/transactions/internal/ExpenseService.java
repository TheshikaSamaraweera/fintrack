package com.fintrack.transactions.internal;

import com.fintrack.accounts.AccountsApi;
import com.fintrack.budgeting.PeriodApi;
import com.fintrack.ledger.Idempotency;
import com.fintrack.ledger.JournalCommand;
import com.fintrack.ledger.JournalType;
import com.fintrack.ledger.LedgerAccountRef;
import com.fintrack.ledger.LedgerService;
import com.fintrack.ledger.PostedJournal;
import com.fintrack.profile.ProfileApi;
import com.fintrack.shared.ApiException;
import com.fintrack.shared.Money;
import com.fintrack.shared.Validation;
import com.fintrack.transactions.CategoryRef;
import com.fintrack.transactions.CategoryTotal;
import com.fintrack.transactions.ExpenseQueries;
import com.fintrack.transactions.ExpenseRecorded;
import com.fintrack.transactions.ExpenseReversed;
import com.fintrack.transactions.internal.ExpenseStore.Expense;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Expenses (SPEC §4.7). Create = journal ACCOUNT → EXPENSE:{category}. Edit = reversal + new journal
 * ({@code replaces} links them). Delete = reversal. Balances may go negative.
 */
@Service
class ExpenseService implements ExpenseQueries {

    /** Tolerate small clock differences between phone and server. */
    static final Duration FUTURE_TOLERANCE = Duration.ofMinutes(5);

    private final ExpenseStore expenses;
    private final CategoryStore categories;
    private final AccountsApi accounts;
    private final PeriodApi periods;
    private final LedgerService ledger;
    private final ProfileApi profiles;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    ExpenseService(ExpenseStore expenses, CategoryStore categories, AccountsApi accounts, PeriodApi periods,
                   LedgerService ledger, ProfileApi profiles, ApplicationEventPublisher events, Clock clock) {
        this.expenses = expenses;
        this.categories = categories;
        this.accounts = accounts;
        this.periods = periods;
        this.ledger = ledger;
        this.profiles = profiles;
        this.events = events;
        this.clock = clock;
    }

    /** Parsed request. {@code occurredAt} null = now. */
    record ExpenseValues(UUID accountId, Money amount, UUID categoryId, String note, Instant occurredAt,
                         boolean excludedFromLimit) {
    }

    @Transactional
    Expense create(UUID userId, ExpenseValues v, Idempotency idem) {
        ZoneId zone = profiles.requireTimeZone(userId);
        Instant occurredAt = resolveOccurredAt(v.occurredAt());
        LocalDate date = LocalDate.ofInstant(occurredAt, zone);
        var ctx = periods.beginWrite(userId, date);
        Optional<PostedJournal> replay = ledger.findReplay(userId, idem);
        if (replay.isPresent()) {
            return expenses.find(userId, replay.get().journalId()).orElseThrow();
        }
        validateRefs(userId, v, null);
        return post(userId, v, occurredAt, date, ctx.periodId(), null, idem);
    }

    @Transactional
    Expense update(UUID userId, UUID journalId, ExpenseValues v, Idempotency idem) {
        ZoneId zone = profiles.requireTimeZone(userId);
        Expense old = expenses.find(userId, journalId).orElseThrow(() -> ApiException.notFound("Expense not found"));
        Instant occurredAt = v.occurredAt() != null ? resolveOccurredAt(v.occurredAt()) : old.occurredAt();
        LocalDate date = LocalDate.ofInstant(occurredAt, zone);
        periods.beginWrite(userId, old.businessDate());
        var ctx = periods.beginWrite(userId, date);
        Optional<PostedJournal> replay = ledger.findReplay(userId, idem);
        if (replay.isPresent()) {
            return expenses.find(userId, replay.get().journalId()).orElseThrow();
        }
        if (old.reversed()) {
            throw ApiException.notFound("Expense not found");
        }
        validateRefs(userId, v, old);
        reverse(userId, old, "Edited");
        return post(userId, v, occurredAt, date, ctx.periodId(), old.journalId(), idem);
    }

    @Transactional
    void delete(UUID userId, UUID journalId) {
        Expense old = expenses.find(userId, journalId).filter(e -> !e.reversed())
                .orElseThrow(() -> ApiException.notFound("Expense not found"));
        periods.beginWrite(userId, old.businessDate());
        reverse(userId, old, "Deleted");
    }

    @Transactional(readOnly = true)
    Expense get(UUID userId, UUID journalId) {
        return expenses.find(userId, journalId).filter(e -> !e.reversed())
                .orElseThrow(() -> ApiException.notFound("Expense not found"));
    }

    @Transactional(readOnly = true)
    List<Expense> page(UUID userId, UUID accountId, LocalDate from, LocalDate to, UUID categoryId,
                       ExpenseStore.Cursor after, int limit) {
        accounts.find(userId, accountId).orElseThrow(() -> ApiException.notFound("Account not found"));
        return expenses.page(userId, accountId, from, to, categoryId, after, limit);
    }

    private Expense post(UUID userId, ExpenseValues v, Instant occurredAt, LocalDate date, UUID periodId,
                         UUID replaces, Idempotency idem) {
        PostedJournal posted = ledger.post(JournalCommand.transfer(userId, JournalType.EXPENSE, date, occurredAt,
                periodId, LedgerAccountRef.account(v.accountId()), LedgerAccountRef.expense(v.categoryId()), v.amount(),
                null, replaces, idem));
        Expense expense = new Expense(posted.journalId(), userId, v.accountId(), v.categoryId(), v.amount(), date,
                occurredAt, v.note(), v.excludedFromLimit(), replaces, false);
        expenses.insert(expense);
        events.publishEvent(new ExpenseRecorded(userId, expense.journalId(), expense.accountId(), date));
        return expense;
    }

    private void reverse(UUID userId, Expense old, String why) {
        ledger.reverse(userId, old.journalId(), clock.instant(), why);
        expenses.markReversed(userId, old.journalId(), clock.instant());
        events.publishEvent(new ExpenseReversed(userId, old.journalId(), old.accountId(), old.businessDate()));
    }

    private Instant resolveOccurredAt(Instant requested) {
        Instant now = clock.instant();
        if (requested == null) {
            return now;
        }
        if (requested.isAfter(now.plus(FUTURE_TOLERANCE))) {
            new Validation().reject("occurredAt", "Can't be in the future").throwIfInvalid();
        }
        return requested.isAfter(now) ? now : requested;
    }

    /** The account must be active; the category must be active, or unchanged from the edited expense. */
    private void validateRefs(UUID userId, ExpenseValues v, Expense old) {
        accounts.requireActive(userId, v.accountId());
        Validation errors = new Validation();
        boolean keepsOldCategory = old != null && old.categoryId().equals(v.categoryId());
        if (categories.find(userId, v.categoryId()).filter(c -> !c.archived() || keepsOldCategory).isEmpty()) {
            errors.reject("categoryId", "Choose one of your categories");
        }
        errors.throwIfInvalid();
    }

    @Override
    @Transactional(readOnly = true)
    public Map<LocalDate, Money> limitSpendByDay(UUID userId, UUID accountId, LocalDate from, LocalDate to) {
        return expenses.limitSpendByDay(userId, accountId, from, to);
    }

    @Override
    @Transactional(readOnly = true)
    public Money totalSpent(UUID userId, UUID accountId, LocalDate from, LocalDate to) {
        return expenses.totalSpent(userId, accountId, from, to);
    }

    @Override
    @Transactional(readOnly = true)
    public List<CategoryTotal> byCategory(UUID userId, UUID accountId, LocalDate from, LocalDate to) {
        return expenses.byCategory(userId, accountId, from, to);
    }

    @Override
    @Transactional(readOnly = true)
    public Map<LocalDate, Map<UUID, Money>> limitSpendByDayAndCategory(UUID userId, UUID accountId, LocalDate from,
                                                                       LocalDate to) {
        return expenses.limitSpendByDayAndCategory(userId, accountId, from, to);
    }

    @Override
    @Transactional(readOnly = true)
    public int daysWithLimitSpend(UUID userId, UUID accountId, LocalDate through) {
        return expenses.daysWithLimitSpend(userId, accountId, through);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<LocalDate> firstLimitSpendDate(UUID userId, UUID accountId) {
        return expenses.firstLimitSpendDate(userId, accountId);
    }

    @Override
    @Transactional(readOnly = true)
    public Map<UUID, CategoryRef> categories(UUID userId) {
        return expenses.categories(userId);
    }

    @Override
    @Transactional(readOnly = true)
    public Money totalSpentAll(UUID userId, LocalDate from, LocalDate to) {
        return expenses.totalSpentAll(userId, from, to);
    }
}
