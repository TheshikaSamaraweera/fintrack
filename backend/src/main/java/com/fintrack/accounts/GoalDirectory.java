package com.fintrack.accounts;

import java.util.UUID;

/**
 * Lets modules below {@code goals} check goal ids (leftover targets, allocations, month-end sweeps)
 * without depending on it. Implemented by the goals module.
 */
public interface GoalDirectory {

    /** True if the goal exists for this user and isn't archived (ACTIVE or ACHIEVED). */
    boolean isOpen(UUID userId, UUID goalId);
}
