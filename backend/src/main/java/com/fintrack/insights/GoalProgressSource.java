package com.fintrack.insights;

import com.fintrack.shared.Money;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Goal figures for the monthly summary. Implemented by the goals module (which depends on insights),
 * so insights can read goals without a dependency cycle.
 */
public interface GoalProgressSource {

    /**
     * Goals that weren't archived, with the amount saved as of {@code to} and the net amount moved in during
     * {@code [from, to]}.
     */
    List<GoalProgress> progress(UUID userId, LocalDate from, LocalDate to);

    record GoalProgress(UUID goalId, String name, String icon, Money target, Money saved, Money contributed,
                        int progressPercent) {
    }
}
