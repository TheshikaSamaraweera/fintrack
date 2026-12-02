package com.fintrack.transactions.internal;

import com.fintrack.identity.CurrentUser;
import com.fintrack.profile.ProfileApi;
import com.fintrack.shared.Money;
import com.fintrack.shared.Validation;
import com.fintrack.transactions.RecurringSchedule;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.UUID;

@RestController
class RecurringController {

    private final RecurringBills bills;
    private final ProfileApi profiles;

    RecurringController(RecurringBills bills, ProfileApi profiles) {
        this.bills = bills;
        this.profiles = profiles;
    }

    /** {@code nextDueDate}: the next due day on or after today (null when paused). */
    record BillView(UUID id, String name, UUID accountId, UUID categoryId, Money amount, int dayOfMonth,
                    boolean active, LocalDate nextDueDate) {
    }

    record DueView(UUID id, UUID recurringId, String name, UUID accountId, UUID categoryId, Money amount,
                   LocalDate dueDate, RecurringStore.DueStatus status, UUID expenseId) {

        static DueView of(RecurringStore.Due d) {
            return new DueView(d.id(), d.recurringId(), d.name(), d.accountId(), d.categoryId(), d.amount(),
                    d.dueDate(), d.status(), d.journalId());
        }
    }

    @GetMapping("/api/v1/recurring-expenses")
    List<BillView> list() {
        UUID userId = CurrentUser.require();
        LocalDate today = profiles.today(userId);
        return bills.list(userId).stream().map(b -> view(b, today)).toList();
    }

    @PostMapping("/api/v1/recurring-expenses")
    ResponseEntity<BillView> create(@RequestBody RecurringBills.BillRequest request) {
        UUID userId = CurrentUser.require();
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(view(bills.create(userId, request), profiles.today(userId)));
    }

    @PutMapping("/api/v1/recurring-expenses/{id}")
    BillView update(@PathVariable UUID id, @RequestBody RecurringBills.BillRequest request) {
        UUID userId = CurrentUser.require();
        return view(bills.update(userId, id, request), profiles.today(userId));
    }

    @DeleteMapping("/api/v1/recurring-expenses/{id}")
    ResponseEntity<Void> delete(@PathVariable UUID id) {
        bills.delete(CurrentUser.require(), id);
        return ResponseEntity.noContent().build();
    }

    /** Newest due date first; {@code status} defaults to PENDING ({@code ALL} for every status). */
    @GetMapping("/api/v1/recurring-dues")
    List<DueView> dues(@RequestParam(required = false) String status) {
        RecurringStore.DueStatus filter = "ALL".equalsIgnoreCase(status) ? null
                : new Validation().enumValue("status", RecurringStore.DueStatus.class, status,
                RecurringStore.DueStatus.PENDING);
        if (filter == null && !"ALL".equalsIgnoreCase(status)) {
            new Validation().reject("status", "Must be PENDING, CONFIRMED, SKIPPED, MISSED or ALL").throwIfInvalid();
        }
        return bills.dues(CurrentUser.require(), filter).stream().map(DueView::of).toList();
    }

    /** Returns the recorded expense (an expense response, excluded from the daily limit). */
    @PostMapping("/api/v1/recurring-dues/{id}/confirm")
    ResponseEntity<ExpenseController.ExpenseResponse> confirm(
            @PathVariable UUID id,
            @RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKey,
            @RequestBody(required = false) RecurringBills.ConfirmRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(ExpenseController.ExpenseResponse.of(
                bills.confirm(CurrentUser.require(), id, request, idempotencyKey)));
    }

    @PostMapping("/api/v1/recurring-dues/{id}/skip")
    DueView skip(@PathVariable UUID id) {
        return DueView.of(bills.skip(CurrentUser.require(), id));
    }

    private static BillView view(RecurringStore.Recurring b, LocalDate today) {
        LocalDate next = null;
        if (b.active()) {
            YearMonth month = YearMonth.from(today);
            next = RecurringSchedule.dueIn(month, b.dayOfMonth(), b.createdOn()).filter(d -> !d.isBefore(today))
                    .orElse(RecurringSchedule.dueDate(month.plusMonths(1), b.dayOfMonth()));
        }
        return new BillView(b.id(), b.name(), b.accountId(), b.categoryId(), b.amount(), b.dayOfMonth(), b.active(),
                next);
    }
}
