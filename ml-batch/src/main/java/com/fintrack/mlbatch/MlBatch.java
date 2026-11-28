package com.fintrack.mlbatch;

import java.io.PrintStream;
import java.util.Arrays;
import java.util.List;

/**
 * Entry point for nightly ML jobs. Each command is idempotent and safe to re-run.
 * Phase 0 only wires the CLI; the jobs are implemented in Phase 4.
 */
public final class MlBatch {

    static final List<String> COMMANDS = List.of("train-category", "train-anomaly", "score-anomaly", "forecast", "train");

    private MlBatch() {
    }

    public static void main(String[] args) {
        System.exit(run(args, System.out, System.err));
    }

    static int run(String[] args, PrintStream out, PrintStream err) {
        if (args.length == 0 || !COMMANDS.contains(args[0])) {
            err.println("Usage: java -jar ml-batch.jar <" + String.join("|", COMMANDS) + ">");
            err.println("Got: " + Arrays.toString(args));
            return 2;
        }
        out.println("ml-batch: '" + args[0] + "' is not implemented until Phase 4; nothing to do.");
        return 0;
    }
}
