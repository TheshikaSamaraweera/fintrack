package com.fintrack.transactions.internal;

import com.fintrack.accounts.AccountInfo;
import com.fintrack.accounts.AccountsApi;
import com.fintrack.identity.CurrentUser;
import com.fintrack.profile.ProfileApi;
import com.fintrack.shared.ValidationFailedException;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * CSV export of expenses (SPEC §4.16), oldest first. Edited expenses appear once, in their latest form;
 * deleted ones are left out. The monthly report is a print page in the PWA, not a server-side PDF.
 */
@RestController
class ExportController {

    static final int MAX_RANGE_DAYS = 366;
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");

    private final ExpenseStore expenses;
    private final AccountsApi accounts;
    private final ProfileApi profiles;

    ExportController(ExpenseStore expenses, AccountsApi accounts, ProfileApi profiles) {
        this.expenses = expenses;
        this.accounts = accounts;
        this.profiles = profiles;
    }

    @GetMapping("/api/v1/export/transactions.csv")
    @Transactional(readOnly = true)
    ResponseEntity<byte[]> transactions(@RequestParam LocalDate from, @RequestParam LocalDate to) {
        UUID userId = CurrentUser.require();
        if (to.isBefore(from) || ChronoUnit.DAYS.between(from, to) >= MAX_RANGE_DAYS) {
            throw new ValidationFailedException(Map.of("to", "Range must be 1–" + MAX_RANGE_DAYS + " days"));
        }
        ZoneId zone = profiles.requireTimeZone(userId);
        Map<UUID, String> accountNames = accounts.list(userId, true).stream()
                .collect(Collectors.toMap(AccountInfo::id, AccountInfo::name));
        Map<UUID, String> categoryNames = expenses.categories(userId).values().stream()
                .collect(Collectors.toMap(com.fintrack.transactions.CategoryRef::id,
                        com.fintrack.transactions.CategoryRef::name));
        Function<UUID, String> account = id -> accountNames.getOrDefault(id, "");
        StringBuilder csv = new StringBuilder("﻿"); // BOM: spreadsheets read Sinhala/Tamil notes as UTF-8
        csv.append(Csv.row("date", "time", "account", "category", "amount", "note", "excluded_from_limit", "id"));
        for (ExpenseStore.Expense e : expenses.all(userId, from, to)) {
            csv.append(Csv.row(e.businessDate().toString(), e.occurredAt().atZone(zone).format(TIME),
                    Csv.text(account.apply(e.accountId())), Csv.text(categoryNames.getOrDefault(e.categoryId(), "")),
                    Csv.number(e.amount().toString()), Csv.text(e.note()), String.valueOf(e.excludedFromLimit()),
                    e.journalId().toString()));
        }
        return ResponseEntity.ok()
                .contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename("fintrack-expenses-" + from + "-to-" + to + ".csv").build().toString())
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(csv.toString().getBytes(StandardCharsets.UTF_8));
    }
}
