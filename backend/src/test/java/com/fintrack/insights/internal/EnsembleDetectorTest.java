package com.fintrack.insights.internal;

import com.fintrack.shared.Money;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class EnsembleDetectorTest {

    static final UUID USER = UUID.randomUUID();
    static final UUID ACCOUNT = UUID.randomUUID();
    static final UUID FOOD = UUID.randomUUID();
    static final UUID BUS = UUID.randomUUID();
    static final LocalDate DAY = LocalDate.of(2026, 11, 21);

    static AnomalyStore.Alert alert(UUID category, LocalDate day, String source, AnomalyStore.Label label) {
        return new AnomalyStore.Alert(UUID.randomUUID(), USER, ACCOUNT, category, AnomalyStore.Scope.DAY, day,
                Money.of("3600.00"), Money.of("1300.00"), null, source + " message", label, Instant.EPOCH,
                source.equals("ML") ? AnomalyStore.Source.ML : AnomalyStore.Source.RULE,
                source.equals("ML") ? "ocsvm-v1" : null);
    }

    @Test
    void ruleAndModelAlertsForTheSameDayBecomeOne() {
        var rule = alert(FOOD, DAY, "RULE", null);
        var ml = alert(FOOD, DAY, "ML", null);
        var mlOnly = alert(BUS, DAY, "ML", null);

        List<EnsembleDetector.Merged> merged = EnsembleDetector.merge(List.of(ml, mlOnly, rule));

        assertThat(merged).hasSize(2);
        assertThat(merged.get(0).primary()).isEqualTo(rule); // the rule's wording leads
        assertThat(merged.get(0).sources()).containsExactly("RULE", "ML");
        assertThat(merged.get(1).primary()).isEqualTo(mlOnly);
        assertThat(merged.get(1).sources()).containsExactly("ML");
    }

    @Test
    void everyRuleAlertIsKept() {
        var a = alert(FOOD, DAY, "RULE", null);
        var b = alert(FOOD, DAY.minusDays(1), "RULE", null);
        var weekly = new AnomalyStore.Alert(UUID.randomUUID(), USER, ACCOUNT, FOOD, AnomalyStore.Scope.WEEK, DAY,
                Money.of("1.00"), Money.of("1.00"), null, "w", null, Instant.EPOCH, AnomalyStore.Source.RULE, null);
        assertThat(EnsembleDetector.merge(List.of(a, b, weekly))).extracting(EnsembleDetector.Merged::primary)
                .containsExactly(a, b, weekly);
    }

    @Test
    void aLabelOnEitherCountsForBoth() {
        var rule = alert(FOOD, DAY, "RULE", null);
        var ml = alert(FOOD, DAY, "ML", AnomalyStore.Label.ONE_TIME);
        assertThat(EnsembleDetector.merge(List.of(rule, ml)).get(0).label()).isEqualTo(AnomalyStore.Label.ONE_TIME);
    }
}
