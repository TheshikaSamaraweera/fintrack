package com.fintrack.transactions;

import com.fintrack.shared.Money;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Collection;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Pure rules for recurring bills (SPEC §4.14). */
public final class RecurringSchedule {

    private RecurringSchedule() {
    }

    /** @param createdOn the business date the bill was created */
    public record Bill(UUID id, Money amount, int dayOfMonth, LocalDate createdOn, boolean active) {
    }

    /** Day 29–31 falls on the month's last day in shorter months. */
    public static LocalDate dueDate(YearMonth month, int dayOfMonth) {
        return month.atDay(Math.min(dayOfMonth, month.lengthOfMonth()));
    }

    /** The bill's due date in {@code month}, unless it was created after that day (then it starts next month). */
    public static Optional<LocalDate> dueIn(YearMonth month, int dayOfMonth, LocalDate createdOn) {
        LocalDate due = dueDate(month, dayOfMonth);
        return createdOn.isAfter(due) ? Optional.empty() : Optional.of(due);
    }

    /**
     * "Reserved for upcoming bills this month": active bills due in {@code month} that haven't been confirmed,
     * skipped or missed yet ({@code settled} holds their ids).
     */
    public static Money reserved(Collection<Bill> bills, YearMonth month, Set<UUID> settled) {
        return bills.stream()
                .filter(Bill::active)
                .filter(b -> !settled.contains(b.id()))
                .filter(b -> dueIn(month, b.dayOfMonth(), b.createdOn()).isPresent())
                .map(Bill::amount)
                .reduce(Money.ZERO, Money::plus);
    }
}
