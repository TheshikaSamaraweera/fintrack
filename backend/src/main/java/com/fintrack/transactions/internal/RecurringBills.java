package com.fintrack.transactions.internal;

import com.fintrack.accounts.AccountInfo;
import com.fintrack.accounts.AccountsApi;
import com.fintrack.budgeting.DailyStep;
import com.fintrack.budgeting.MonthClosed;
import com.fintrack.budgeting.PeriodApi;
import com.fintrack.ledger.Idempotency;
import com.fintrack.profile.ProfileApi;
import com.fintrack.shared.Amounts;
import com.fintrack.shared.ApiException;
import com.fintrack.shared.ErrorCode;
import com.fintrack.shared.Fingerprint;
import com.fintrack.shared.Money;
import com.fintrack.shared.Validation;
import com.fintrack.transactions.BillDue;
import com.fintrack.transactions.RecurringBillsApi;
import com.fintrack.transactions.RecurringSchedule;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Recurring bills (SPEC §4.14). Nothing posts by itself: on the due day a PENDING due is created (and a
 * {@link BillDue} event notifies the user); confirming it records an expense excluded from the daily limit.
 */
@Service
class RecurringBills implements DailyStep, RecurringBillsApi {

    static final int MAX_BILLS = 50;

    private final RecurringStore store;
    private final CategoryStore categories;
    private final ExpenseService expenses;
    private final AccountsApi accounts;
    private final PeriodApi periods;
    private final ProfileApi profiles;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    RecurringBills(RecurringStore store, CategoryStore categories, ExpenseService expenses, AccountsApi accounts,
                   PeriodApi periods, ProfileApi profiles, ApplicationEventPublisher events, Clock clock) {
        this.store = store;
        this.categories = categories;
        this.expenses = expenses;
        this.accounts = accounts;
        this.periods = periods;
        this.profiles = profiles;
        this.events = events;
        this.clock = clock;
    }

    record BillRequest(String name, String accountId, String categoryId, String amount, Integer dayOfMonth,
                       Boolean active) {
    }

    record ConfirmRequest(String amount) {
    }

    @Transactional(readOnly = true)
    List<RecurringStore.Recurring> list(UUID userId) {
        return store.list(userId);
    }

    @Transactional
    RecurringStore.Recurring create(UUID userId, BillRequest request) {
        profiles.requireTimeZone(userId);
        if (store.count(userId) >= MAX_BILLS) {
            new Validation().reject("name", "You can keep up to " + MAX_BILLS + " bills").throwIfInvalid();
        }
        RecurringStore.Recurring bill = parse(userId, UUID.randomUUID(), request, profiles.today(userId),
                clock.instant(), null);
        store.insert(bill);
        return bill;
    }

    @Transactional
    RecurringStore.Recurring update(UUID userId, UUID id, BillRequest request) {
        RecurringStore.Recurring current = require(userId, id);
        RecurringStore.Recurring bill = parse(userId, id, request, current.createdOn(), current.createdAt(), current);
        store.update(bill);
        return bill;
    }

    @Transactional
    void delete(UUID userId, UUID id) {
        if (!store.delete(userId, id)) {
            throw ApiException.notFound("Bill not found");
        }
    }

    @Transactional(readOnly = true)
    List<RecurringStore.Due> dues(UUID userId, RecurringStore.DueStatus status) {
        return store.dues(userId, status);
    }

    /**
     * Records the bill as an expense excluded from the daily limit, dated on the due date (now, if it is due
     * today). Confirming twice returns the first expense; a skipped or missed due is 409 DUE_NOT_PENDING.
     */
    @Transactional
    ExpenseStore.Expense confirm(UUID userId, UUID dueId, ConfirmRequest request, String idempotencyKey) {
        Validation v = new Validation();
        Money override = request == null ? null : Amounts.optionalPositive("amount", request.amount(), v.errors());
        v.throwIfInvalid();
        RecurringStore.Due due = requireDue(userId, dueId);
        periods.beginWrite(userId, due.dueDate()); // the user's write lock: serializes double taps
        due = requireDue(userId, dueId);
        if (due.status() == RecurringStore.DueStatus.CONFIRMED) {
            return expenses.get(userId, due.journalId());
        }
        requirePending(due);
        ZoneId zone = profiles.requireTimeZone(userId);
        Instant now = clock.instant();
        Instant occurredAt = due.dueDate().equals(LocalDate.ofInstant(now, zone)) ? now
                : due.dueDate().atTime(12, 0).atZone(zone).toInstant();
        Money amount = override != null ? override : due.amount();
        ExpenseService.ExpenseValues values = new ExpenseService.ExpenseValues(due.accountId(), amount,
                due.categoryId(), due.name(), occurredAt, true);
        ExpenseStore.Expense expense = expenses.create(userId, values, Idempotency.fromHeader(idempotencyKey,
                Fingerprint.of("bill", dueId, amount)));
        store.settle(dueId, RecurringStore.DueStatus.CONFIRMED, expense.journalId(), now);
        return expense;
    }

    @Transactional
    RecurringStore.Due skip(UUID userId, UUID dueId) {
        RecurringStore.Due due = requireDue(userId, dueId);
        if (due.status() == RecurringStore.DueStatus.SKIPPED) {
            return due;
        }
        requirePending(due);
        store.settle(dueId, RecurringStore.DueStatus.SKIPPED, null, clock.instant());
        return requireDue(userId, dueId);
    }

    /** Creates this month's dues that have come (catch-up within the current month only). */
    @Override
    @Transactional
    public int run(UUID userId, ZonedDateTime now) {
        LocalDate today = now.toLocalDate();
        YearMonth month = YearMonth.from(today);
        int created = 0;
        for (RecurringStore.Recurring bill : store.list(userId)) {
            if (!bill.active() || accounts.find(userId, bill.accountId()).filter(a -> !a.archived()).isEmpty()) {
                continue;
            }
            Optional<LocalDate> due = RecurringSchedule.dueIn(month, bill.dayOfMonth(), bill.createdOn());
            if (due.isEmpty() || due.get().isAfter(today)) {
                continue;
            }
            Optional<UUID> dueId = store.insertDueIfAbsent(bill, due.get(), now.toInstant());
            if (dueId.isPresent()) {
                events.publishEvent(new BillDue(userId, dueId.get(), bill.id(), bill.name(), bill.amount(), due.get()));
                created++;
            }
        }
        return created;
    }

    @EventListener
    void on(MonthClosed e) {
        store.markMissedThrough(e.userId(), e.yearMonth().atEndOfMonth(), clock.instant());
    }

    @Override
    @Transactional(readOnly = true)
    public Money reservedThisMonth(UUID userId, UUID accountId, YearMonth month) {
        List<RecurringSchedule.Bill> bills = store.listForAccount(userId, accountId).stream()
                .map(b -> new RecurringSchedule.Bill(b.id(), b.amount(), b.dayOfMonth(), b.createdOn(), b.active()))
                .toList();
        return RecurringSchedule.reserved(bills, month,
                store.settledBetween(userId, accountId, month.atDay(1), month.atEndOfMonth()));
    }

    private RecurringStore.Due requireDue(UUID userId, UUID dueId) {
        return store.findDue(userId, dueId).orElseThrow(() -> ApiException.notFound("Bill not found"));
    }

    private static void requirePending(RecurringStore.Due due) {
        if (due.status() != RecurringStore.DueStatus.PENDING) {
            throw ApiException.conflict(ErrorCode.DUE_NOT_PENDING, "This bill was already "
                    + due.status().name().toLowerCase(java.util.Locale.ROOT));
        }
    }

    private RecurringStore.Recurring require(UUID userId, UUID id) {
        return store.find(userId, id).orElseThrow(() -> ApiException.notFound("Bill not found"));
    }

    private RecurringStore.Recurring parse(UUID userId, UUID id, BillRequest r, LocalDate createdOn, Instant createdAt,
                                           RecurringStore.Recurring current) {
        Validation v = new Validation();
        String name = v.requiredText("name", r.name(), 40);
        UUID accountId = v.uuid("accountId", r.accountId(), true);
        UUID categoryId = v.uuid("categoryId", r.categoryId(), true);
        Money amount = Amounts.positive("amount", r.amount(), v.errors());
        if (r.dayOfMonth() == null || r.dayOfMonth() < 1 || r.dayOfMonth() > 31) {
            v.reject("dayOfMonth", "Must be 1–31");
        }
        if (accountId != null) {
            Optional<AccountInfo> account = accounts.find(userId, accountId).filter(a -> !a.archived());
            boolean unchanged = current != null && current.accountId().equals(accountId);
            if (account.isEmpty() && !unchanged) {
                v.reject("accountId", "Choose one of your accounts");
            }
        }
        if (categoryId != null) {
            boolean unchanged = current != null && current.categoryId().equals(categoryId);
            if (categories.find(userId, categoryId).filter(c -> !c.archived() || unchanged).isEmpty()) {
                v.reject("categoryId", "Choose one of your categories");
            }
        }
        v.throwIfInvalid();
        boolean active = r.active() == null ? current == null || current.active() : r.active();
        return new RecurringStore.Recurring(id, userId, accountId, categoryId, name, amount, r.dayOfMonth(), active,
                createdOn, createdAt);
    }
}
