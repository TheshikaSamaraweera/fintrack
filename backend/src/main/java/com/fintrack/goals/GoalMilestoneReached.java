package com.fintrack.goals;

import java.util.UUID;

/** Fired once per goal and percent (25/50/75/100), inside the transaction that moved the money. */
public record GoalMilestoneReached(UUID userId, UUID goalId, String goalName, int percent) {
}
