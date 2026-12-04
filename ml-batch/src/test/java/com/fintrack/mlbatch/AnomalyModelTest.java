package com.fintrack.mlbatch;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class AnomalyModelTest {

    static final UUID FOOD = UUID.fromString("00000000-0000-0000-0000-00000000000f");
    static final UUID BUS = UUID.fromString("00000000-0000-0000-0000-00000000000b");

    @Test
    void flagsAnExpenseUnlikeTheTrainingDataAndSurvivesARoundTrip() {
        Random random = new Random(7);
        LocalDate start = LocalDate.of(2026, 6, 1);
        Features.Context ctx = new Features.Context(Map.of(), d -> new BigDecimal("2500"), List.of(start));
        List<Features.Row> rows = new ArrayList<>();
        for (int i = 0; i < 120; i++) {
            LocalDate d = start.plusDays(i);
            rows.add(Features.of(BigDecimal.valueOf(600 + random.nextInt(250)), FOOD, d, ctx));
            rows.add(Features.of(BigDecimal.valueOf(250 + random.nextInt(150)), BUS, d, ctx));
        }
        AnomalyModel model = AnomalyModel.train(rows, "test-1");

        LocalDate day = start.plusDays(121);
        Features.Row usual = Features.of(new BigDecimal("700"), FOOD, day, ctx);
        Features.Row odd = Features.of(new BigDecimal("9000"), BUS, day, ctx);
        assertThat(model.isAnomalous(usual)).isFalse();
        assertThat(model.isAnomalous(odd)).isTrue();

        AnomalyModel copy = AnomalyModel.fromBytes(model.toBytes(), model.scaler().toJson(), model.threshold(),
                "test-1");
        assertThat(copy.score(odd)).isEqualTo(model.score(odd));
        assertThat(copy.isAnomalous(usual)).isFalse();
    }
}
