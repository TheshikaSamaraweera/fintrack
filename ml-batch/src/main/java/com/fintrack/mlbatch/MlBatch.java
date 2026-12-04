package com.fintrack.mlbatch;

import java.io.PrintStream;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.Clock;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Properties;

/**
 * Entry point for the nightly ML jobs (SPEC §11 Phase 4), run by GitHub Actions:
 * {@code java -jar ml-batch.jar <train-category|train-anomaly|score-anomaly|forecast|train>}.
 * {@code train} runs all four in that order. Every command is idempotent and safe to re-run.
 * {@code --days=N} (1–60) makes score-anomaly look back N ended days instead of 3, to backfill a first run.
 *
 * <p>Connection from {@code ML_DATABASE_URL} (a JDBC URL), {@code ML_DATABASE_USERNAME},
 * {@code ML_DATABASE_PASSWORD}. Exit codes: 0 all users done, 1 some user or the job failed, 2 bad usage.
 */
public final class MlBatch {

    static final List<String> COMMANDS = List.of("train-category", "train-anomaly", "score-anomaly", "forecast", "train");

    private MlBatch() {
    }

    public static void main(String[] args) {
        System.exit(run(args, System.getenv(), Clock.systemUTC(), System.out, System.err));
    }

    private static Integer days(String arg) {
        if (!arg.matches("--days=\\d{1,2}")) {
            return null;
        }
        int n = Integer.parseInt(arg.substring("--days=".length()));
        return n >= 1 && n <= 60 ? n : null;
    }

    static int run(String[] args, Map<String, String> env, Clock clock, PrintStream out, PrintStream err) {
        Integer days = args.length == 2 ? days(args[1]) : Integer.valueOf(Jobs.SCORE_DAYS);
        if (args.length < 1 || args.length > 2 || !COMMANDS.contains(args[0]) || days == null) {
            err.println("Usage: java -jar ml-batch.jar <" + String.join("|", COMMANDS) + "> [--days=1..60]");
            err.println("Got: " + Arrays.toString(args));
            return 2;
        }
        String url = env.get("ML_DATABASE_URL");
        if (url == null || url.isBlank()) {
            err.println("ML_DATABASE_URL is not set (a JDBC URL, e.g. jdbc:postgresql://host/db?sslmode=require)");
            return 2;
        }
        Properties props = new Properties();
        if (env.get("ML_DATABASE_USERNAME") != null) {
            props.setProperty("user", env.get("ML_DATABASE_USERNAME"));
        }
        if (env.get("ML_DATABASE_PASSWORD") != null) {
            props.setProperty("password", env.get("ML_DATABASE_PASSWORD"));
        }
        props.setProperty("ApplicationName", "fintrack-ml-batch");
        try (Connection db = DriverManager.getConnection(url, props)) {
            db.setAutoCommit(false);
            return new Jobs(new Store(db), clock, out, days).run(args[0]) ? 0 : 1;
        } catch (SQLException | RuntimeException e) {
            err.println("ml-batch " + args[0] + " failed: " + e);
            return 1;
        }
    }
}
