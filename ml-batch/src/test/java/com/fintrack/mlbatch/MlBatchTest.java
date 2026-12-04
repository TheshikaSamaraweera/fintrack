package com.fintrack.mlbatch;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.time.Clock;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class MlBatchTest {

    @Test
    void unknownCommandPrintsUsage() {
        var err = new ByteArrayOutputStream();
        assertThat(MlBatch.run(new String[]{"nope"}, Map.of(), Clock.systemUTC(), System.out, new PrintStream(err)))
                .isEqualTo(2);
        assertThat(err.toString()).contains("Usage");
    }

    @Test
    void needsADatabaseUrl() {
        var err = new ByteArrayOutputStream();
        assertThat(MlBatch.run(new String[]{"train"}, Map.of(), Clock.systemUTC(), System.out, new PrintStream(err)))
                .isEqualTo(2);
        assertThat(err.toString()).contains("ML_DATABASE_URL");
    }

    @Test
    void metricsAreWrittenAsJson() {
        assertThat(Json.object(new java.util.LinkedHashMap<>(Map.of("a", 1))))
                .isEqualTo("{\"a\":1}");
        var m = new java.util.LinkedHashMap<String, Object>();
        m.put("accuracy", 0.123456);
        m.put("mae", null);
        m.put("note", "say \"hi\"");
        assertThat(Json.object(m)).isEqualTo("{\"accuracy\":0.1235,\"mae\":null,\"note\":\"say \\\"hi\\\"\"}");
    }
}
