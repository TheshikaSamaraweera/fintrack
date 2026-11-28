package com.fintrack.budgeting;

import java.time.YearMonth;
import java.util.UUID;

public record MonthClosed(UUID userId, YearMonth yearMonth) {
}
