package com.fintrack.mlbatch;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;

import static org.assertj.core.api.Assertions.assertThat;

class MlBatchTest {

    @Test
    void knownCommandSucceeds() {
        var out = new ByteArrayOutputStream();
        assertThat(MlBatch.run(new String[]{"train"}, new PrintStream(out), System.err)).isZero();
        assertThat(out.toString()).contains("Phase 4");
    }

    @Test
    void unknownCommandPrintsUsage() {
        var err = new ByteArrayOutputStream();
        assertThat(MlBatch.run(new String[]{"nope"}, System.out, new PrintStream(err))).isEqualTo(2);
        assertThat(err.toString()).contains("Usage");
    }
}
