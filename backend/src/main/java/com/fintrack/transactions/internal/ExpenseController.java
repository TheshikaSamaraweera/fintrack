package com.fintrack.transactions.internal;

import com.fintrack.identity.CurrentUser;
import com.fintrack.ledger.Idempotency;
import com.fintrack.shared.Amounts;
import com.fintrack.shared.Fingerprint;
import com.fintrack.shared.Money;
import com.fintrack.shared.Validation;
import com.fintrack.transactions.internal.ExpenseStore.Expense;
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

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

@RestController
class ExpenseController {

    static final int DEFAULT_PAGE = 50;
    static final int MAX_PAGE = 200;

    private final ExpenseService service;

    ExpenseController(ExpenseService service) {
        this.service = service;
    }

    /** {@code occurredAt}: ISO-8601 with offset, e.g. 2026-11-24T19:30:00+05:30; omitted = now. */
    record ExpenseRequest(String accountId, String amount, String categoryId, String note, String occurredAt,
                          Boolean excludedFromLimit) {

        ExpenseService.ExpenseValues parse() {
            Validation v = new Validation();
            UUID account = v.uuid("accountId", accountId, true);
            Money money = Amounts.positive("amount", amount, v.errors());
            UUID category = v.uuid("categoryId", categoryId, true);
            String text = v.optionalText("note", note, 200);
            Instant at = null;
            if (occurredAt != null && !occurredAt.isBlank()) {
                try {
                    at = OffsetDateTime.parse(occurredAt.strip()).toInstant();
                } catch (DateTimeParseException e) {
                    v.reject("occurredAt", "Use an ISO-8601 timestamp with offset");
                }
            }
            v.throwIfInvalid();
            return new ExpenseService.ExpenseValues(account, money, category, text, at,
                    Boolean.TRUE.equals(excludedFromLimit));
        }

        String fingerprint() {
            return Fingerprint.of("expense", accountId, amount, categoryId, note, occurredAt, excludedFromLimit);
        }
    }

    record ExpenseResponse(UUID id, UUID accountId, UUID categoryId, Money amount, LocalDate businessDate,
                           Instant occurredAt, String note, boolean excludedFromLimit, UUID replaces) {
        static ExpenseResponse of(Expense e) {
            return new ExpenseResponse(e.journalId(), e.accountId(), e.categoryId(), e.amount(), e.businessDate(),
                    e.occurredAt(), e.note(), e.excludedFromLimit(), e.replaces());
        }
    }

    record ExpensePage(List<ExpenseResponse> items, String nextCursor) {
    }

    @PostMapping("/api/v1/expenses")
    ResponseEntity<ExpenseResponse> create(@RequestHeader(name = "Idempotency-Key", required = false) String key,
                                           @RequestBody ExpenseRequest request) {
        ExpenseService.ExpenseValues values = request.parse();
        Expense expense = service.create(CurrentUser.require(), values,
                Idempotency.fromHeader(key, request.fingerprint()));
        return ResponseEntity.status(HttpStatus.CREATED).body(ExpenseResponse.of(expense));
    }

    @GetMapping("/api/v1/expenses/{id}")
    ExpenseResponse get(@PathVariable UUID id) {
        return ExpenseResponse.of(service.get(CurrentUser.require(), id));
    }

    /** Returns the replacement expense, which has a new id. */
    @PutMapping("/api/v1/expenses/{id}")
    ExpenseResponse update(@PathVariable UUID id,
                           @RequestHeader(name = "Idempotency-Key", required = false) String key,
                           @RequestBody ExpenseRequest request) {
        ExpenseService.ExpenseValues values = request.parse();
        return ExpenseResponse.of(service.update(CurrentUser.require(), id, values,
                Idempotency.fromHeader(key, "edit:" + id + ":" + request.fingerprint())));
    }

    @DeleteMapping("/api/v1/expenses/{id}")
    ResponseEntity<Void> delete(@PathVariable UUID id) {
        service.delete(CurrentUser.require(), id);
        return ResponseEntity.noContent().build();
    }

    /** Newest first; {@code from}/{@code to} are inclusive business dates. */
    @GetMapping("/api/v1/accounts/{accountId}/expenses")
    ExpensePage list(@PathVariable UUID accountId,
                     @RequestParam(required = false) LocalDate from,
                     @RequestParam(required = false) LocalDate to,
                     @RequestParam(required = false) UUID category,
                     @RequestParam(required = false) Integer limit,
                     @RequestParam(required = false) String cursor) {
        int size = limit == null ? DEFAULT_PAGE : Math.max(1, Math.min(limit, MAX_PAGE));
        List<Expense> rows = service.page(CurrentUser.require(), accountId, from, to, category, decode(cursor), size + 1);
        boolean more = rows.size() > size;
        List<Expense> page = more ? rows.subList(0, size) : rows;
        String next = more ? encode(page.get(page.size() - 1)) : null;
        return new ExpensePage(page.stream().map(ExpenseResponse::of).toList(), next);
    }

    static String encode(Expense last) {
        String raw = last.occurredAt().toString() + "|" + last.journalId();
        return Base64.getUrlEncoder().withoutPadding().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }

    static ExpenseStore.Cursor decode(String cursor) {
        if (cursor == null || cursor.isBlank()) {
            return null;
        }
        try {
            String raw = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8);
            int bar = raw.indexOf('|');
            return new ExpenseStore.Cursor(Instant.parse(raw.substring(0, bar)), UUID.fromString(raw.substring(bar + 1)));
        } catch (RuntimeException e) {
            throw new com.fintrack.shared.ValidationFailedException(java.util.Map.of("cursor", "Invalid cursor"));
        }
    }

}
