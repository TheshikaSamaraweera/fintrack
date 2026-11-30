package com.fintrack.insights;

import java.time.LocalDate;
import java.util.UUID;

/** A week or month closed and its summary snapshot was written. */
public record SummaryReady(UUID userId, SummaryScope scope, LocalDate start, LocalDate end) {
}
