package com.fintrack.insights.internal;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Merges rule and ML alerts for the same account, category, scope and date into one alert (SPEC §11 Phase 4).
 * The rule alert leads (its wording and id) when there is one; every rule alert is always in the result, so
 * the ensemble is a superset of the rule alerts. A label on either applies to the merged alert.
 */
final class EnsembleDetector {

    /** @param sources "RULE", "ML" or both, rule first */
    record Merged(AnomalyStore.Alert primary, List<String> sources, AnomalyStore.Label label) {
    }

    private EnsembleDetector() {
    }

    /** Keeps the order of each unit's first appearance. */
    static List<Merged> merge(List<AnomalyStore.Alert> alerts) {
        Map<String, List<AnomalyStore.Alert>> units = new LinkedHashMap<>();
        for (AnomalyStore.Alert a : alerts) {
            units.computeIfAbsent(unit(a), k -> new ArrayList<>()).add(a);
        }
        List<Merged> out = new ArrayList<>();
        for (List<AnomalyStore.Alert> group : units.values()) {
            AnomalyStore.Alert rule = find(group, AnomalyStore.Source.RULE);
            AnomalyStore.Alert ml = find(group, AnomalyStore.Source.ML);
            AnomalyStore.Alert primary = rule != null ? rule : ml;
            List<String> sources = new ArrayList<>();
            if (rule != null) {
                sources.add("RULE");
            }
            if (ml != null) {
                sources.add("ML");
            }
            AnomalyStore.Label label = group.stream().map(AnomalyStore.Alert::label).filter(Objects::nonNull)
                    .findFirst().orElse(null);
            out.add(new Merged(primary, List.copyOf(sources), primary.label() != null ? primary.label() : label));
        }
        return out;
    }

    static String unit(AnomalyStore.Alert a) {
        return a.accountId() + "|" + a.categoryId() + "|" + a.scope() + "|" + a.businessDate();
    }

    private static AnomalyStore.Alert find(List<AnomalyStore.Alert> group, AnomalyStore.Source source) {
        return group.stream().filter(a -> a.source() == source).findFirst().orElse(null);
    }
}
