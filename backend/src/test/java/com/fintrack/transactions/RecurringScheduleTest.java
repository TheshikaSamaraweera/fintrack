package com.fintrack.transactions;

import com.fintrack.shared.Money;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** SPEC §4.14: due days, clamping, and "reserved for upcoming bills this month". */
class RecurringScheduleTest {

    static final YearMonth FEB = YearMonth.of(2027, 2);
    static final YearMonth NOV = YearMonth.of(2026, 11);

    @Test
    void dueDayIsClampedToTheMonthLength() {
        assertThat(RecurringSchedule.dueDate(FEB, 31)).isEqualTo(LocalDate.of(2027, 2, 28));
        assertThat(RecurringSchedule.dueDate(YearMonth.of(2028, 2), 30)).isEqualTo(LocalDate.of(2028, 2, 29));
        assertThat(RecurringSchedule.dueDate(NOV, 5)).isEqualTo(LocalDate.of(2026, 11, 5));
    }

    @Test
    void aBillCreatedAfterThisMonthsDueDayWaitsForNextMonth() {
        assertThat(RecurringSchedule.dueIn(NOV, 10, LocalDate.of(2026, 11, 10))).contains(LocalDate.of(2026, 11, 10));
        assertThat(RecurringSchedule.dueIn(NOV, 10, LocalDate.of(2026, 11, 11))).isEmpty();
        assertThat(RecurringSchedule.dueIn(NOV.plusMonths(1), 10, LocalDate.of(2026, 11, 11)))
                .contains(LocalDate.of(2026, 12, 10));
    }

    @Test
    void reservedCountsActiveBillsNotYetSettledThisMonth() {
        UUID rent = UUID.randomUUID();
        UUID phone = UUID.randomUUID();
        UUID gym = UUID.randomUUID();
        UUID late = UUID.randomUUID();
        UUID paused = UUID.randomUUID();
        LocalDate longAgo = LocalDate.of(2026, 1, 1);
        List<RecurringSchedule.Bill> bills = List.of(
                new RecurringSchedule.Bill(rent, Money.of("50000.00"), 1, longAgo, true),     // paid already
                new RecurringSchedule.Bill(phone, Money.of("1500.00"), 28, longAgo, true),    // later this month
                new RecurringSchedule.Bill(gym, Money.of("3000.00"), 20, longAgo, true),      // due, still pending
                new RecurringSchedule.Bill(late, Money.of("999.00"), 5, LocalDate.of(2026, 11, 20), true), // next month
                new RecurringSchedule.Bill(paused, Money.of("700.00"), 25, longAgo, false));
        assertThat(RecurringSchedule.reserved(bills, NOV, Set.of(rent))).isEqualTo(Money.of("4500.00"));
        assertThat(RecurringSchedule.reserved(List.of(), NOV, Set.of())).isEqualTo(Money.ZERO);
    }
}
