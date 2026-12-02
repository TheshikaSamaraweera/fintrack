package com.fintrack.transactions;

import com.fintrack.shared.Money;

import java.time.YearMonth;
import java.util.UUID;

/** Read access to recurring bills for other modules. */
public interface RecurringBillsApi {

    /** "Reserved for upcoming bills this month" for one account (SPEC §4.14). */
    Money reservedThisMonth(UUID userId, UUID accountId, YearMonth month);
}
