package com.fintrack.goals;

import com.fintrack.shared.Money;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** Goal milestones (SPEC §4.12): 25/50/75/100% of the target, each reached once. */
public final class Milestones {

    public static final List<Integer> PERCENTS = List.of(25, 50, 75, 100);

    private Milestones() {
    }

    /** Milestones at or below {@code saved ÷ target} that haven't been reached before, lowest first. */
    public static List<Integer> newlyReached(Money saved, Money target, Set<Integer> alreadyReached) {
        List<Integer> reached = new ArrayList<>();
        for (int percent : PERCENTS) {
            boolean atOrAbove = saved.amount().multiply(java.math.BigDecimal.valueOf(100))
                    .compareTo(target.amount().multiply(java.math.BigDecimal.valueOf(percent))) >= 0;
            if (atOrAbove && !alreadyReached.contains(percent)) {
                reached.add(percent);
            }
        }
        return reached;
    }
}
