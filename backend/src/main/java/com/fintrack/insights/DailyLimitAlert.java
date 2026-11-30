package com.fintrack.insights;

import com.fintrack.shared.Money;

import java.time.LocalDate;
import java.util.UUID;

/** Today's limit spend crossed 80% ({@link Kind#NEAR}) or went over ({@link Kind#EXCEEDED}). */
public record DailyLimitAlert(UUID userId, UUID accountId, String accountName, LocalDate date, Kind kind, Money spent,
                              Money limit) {

    public enum Kind { NEAR, EXCEEDED }
}
