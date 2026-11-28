package com.fintrack.budgeting;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.UUID;

/** One calendar month for one user. {@code id} is null for a month that hasn't been opened yet. */
public record PeriodView(UUID id, YearMonth yearMonth, PeriodStatus status) {

    public LocalDate start() {
        return yearMonth.atDay(1);
    }

    public LocalDate end() {
        return yearMonth.atEndOfMonth();
    }
}
