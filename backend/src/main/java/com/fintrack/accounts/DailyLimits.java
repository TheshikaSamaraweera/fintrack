package com.fintrack.accounts;

import com.fintrack.shared.Money;

import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/** Which limit was in force on a date. Past days keep the limit that applied then (SPEC §4.8 rule 1). */
public final class DailyLimits {

    private final List<LimitRule> rules;

    public DailyLimits(List<LimitRule> rules) {
        this.rules = rules.stream().sorted(Comparator.comparing(LimitRule::effectiveFrom)).toList();
    }

    public Optional<Money> on(LocalDate date) {
        Money limit = null;
        for (LimitRule rule : rules) {
            if (rule.effectiveFrom().isAfter(date)) {
                break;
            }
            limit = rule.amount();
        }
        return Optional.ofNullable(limit);
    }

    public List<LimitRule> rules() {
        return rules;
    }
}
