package com.fintrack.insights;

import java.util.UUID;

/**
 * A day ended for an account with a daily limit. Published once per (account, day), at the first close;
 * later recomputes of that day (past edits) don't publish it again.
 */
public record DayClosed(UUID userId, UUID accountId, DayResult result) {
}
