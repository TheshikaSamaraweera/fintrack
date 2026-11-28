package com.fintrack.budgeting;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;

/** Returned by {@link PeriodApi#beginWrite}: the open period to post into, plus the user's "today". */
public record WriteContext(UUID periodId, LocalDate today, ZoneId zone) {
}
