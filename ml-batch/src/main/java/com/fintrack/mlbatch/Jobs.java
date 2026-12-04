package com.fintrack.mlbatch;

import java.io.PrintStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Clock;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

/**
 * The nightly jobs (SPEC §11 Phase 4). Each is safe to re-run: it replaces its own derived rows, and ML alerts
 * are unique per account/category/day. Work is committed per user, so one user's failure doesn't undo or stop
 * the others; the job's {@code ml_run} row says SUCCESS, PARTIAL or FAILED and holds its metrics.
 */
final class Jobs {

    /** The anomaly model needs this much history (first limit-counting expense through yesterday). */
    static final int ANOMALY_MIN_DAYS = 90;
    static final int ANOMALY_MIN_EXPENSES = 30;
    /** The first week of history has an incomplete 7-day rolling spend, so it is left out of training. */
    static final int WARMUP_DAYS = 7;
    /**
     * Training stops this many days before today, so the days being scored (and any spike in them) are never
     * part of what the model learns as normal.
     */
    static final int RECENT_DAYS_HELD_OUT = 7;
    /** Ended days scored each run: covers users west of the run time and a missed night or two. */
    static final int SCORE_DAYS = 3;
    static final int BASELINE_OCCURRENCES = 8;
    static final int BACKTEST_DAYS = 7;
    private static final BigDecimal MIN_ABSOLUTE_SHARE = new BigDecimal("0.1");
    private static final DateTimeFormatter VERSION_DATE = DateTimeFormatter.BASIC_ISO_DATE;

    private final Store store;
    private final Clock clock;
    private final PrintStream log;
    private final int scoreDays;

    Jobs(Store store, Clock clock, PrintStream log) {
        this(store, clock, log, SCORE_DAYS);
    }

    /** @param scoreDays ended days score-anomaly looks back (more than 3 only to backfill a first run) */
    Jobs(Store store, Clock clock, PrintStream log, int scoreDays) {
        this.store = store;
        this.clock = clock;
        this.log = log;
        this.scoreDays = scoreDays;
    }

    /** @return true when the job finished without any user failing */
    boolean run(String job) throws SQLException {
        return switch (job) {
            case "train-category" -> logged(job, this::trainCategory);
            case "train-anomaly" -> logged(job, this::trainAnomaly);
            case "score-anomaly" -> logged(job, this::scoreAnomaly);
            case "forecast" -> logged(job, this::forecast);
            case "train" -> logged("train-category", this::trainCategory) & logged("train-anomaly", this::trainAnomaly)
                    & logged("score-anomaly", this::scoreAnomaly) & logged("forecast", this::forecast);
            default -> throw new IllegalArgumentException("Unknown job " + job);
        };
    }

    // ---------------------------------------------------------------- train-category

    private void trainCategory(Store.User user, Metrics m) throws SQLException {
        List<NaiveBayes.Doc> docs = new ArrayList<>();
        for (Store.Note n : store.notes(user.id())) {
            docs.add(new NaiveBayes.Doc(Tokenizer.tokens(n.note()), n.categoryId()));
        }
        NaiveBayes.Holdout h = NaiveBayes.holdout(docs);
        NaiveBayes nb = NaiveBayes.train(docs);
        store.replaceCategoryStats(user.id(), nb);
        m.add("users", 1);
        m.add("notes", (int) docs.stream().filter(d -> !d.tokens().isEmpty()).count());
        m.add("vocabulary", nb.vocabulary());
        m.add("evaluated", h.evaluated());
        m.add("correct", h.correct());
    }

    // ---------------------------------------------------------------- train-anomaly

    private void trainAnomaly(Store.User user, Metrics m) throws SQLException {
        LocalDate today = LocalDate.now(clock.withZone(user.zone()));
        LocalDate yesterday = today.minusDays(1);
        List<UUID> trained = new ArrayList<>();
        for (UUID accountId : store.limitAccounts(user.id())) {
            History h = history(user, accountId, yesterday);
            if (h.first() == null || ChronoUnit.DAYS.between(h.first(), yesterday) + 1 < ANOMALY_MIN_DAYS) {
                m.add("accountsLearning", 1);
                continue;
            }
            List<Features.Row> rows = new ArrayList<>();
            LocalDate from = h.first().plusDays(WARMUP_DAYS);
            LocalDate before = today.minusDays(RECENT_DAYS_HELD_OUT);
            for (Store.Expense e : h.expenses()) {
                if (!e.date().isBefore(from) && e.date().isBefore(before)
                        && !h.oneTime().contains(Store.key(e.categoryId(), e.date()))) {
                    rows.add(Features.of(e.amount(), e.categoryId(), e.date(), h.context()));
                }
            }
            if (rows.size() < ANOMALY_MIN_EXPENSES) {
                m.add("accountsLearning", 1);
                continue;
            }
            AnomalyModel model = AnomalyModel.train(rows, "ocsvm-v1-" + VERSION_DATE.format(today));
            store.saveModel(user.id(), accountId, model, clock.instant());
            trained.add(accountId);
            m.add("accountsTrained", 1);
            m.add("expenses", rows.size());
            m.add("trainingFlagged", (int) rows.stream().filter(model::isAnomalous).count());
        }
        store.deleteModelsExcept(user.id(), trained);
    }

    // ---------------------------------------------------------------- score-anomaly

    private void scoreAnomaly(Store.User user, Metrics m) throws SQLException {
        LocalDate today = LocalDate.now(clock.withZone(user.zone()));
        LocalDate yesterday = today.minusDays(1);
        Map<UUID, String> names = null;
        for (UUID accountId : store.limitAccounts(user.id())) {
            Optional<Store.StoredModel> stored = store.model(user.id(), accountId);
            if (stored.isEmpty()) {
                continue;
            }
            AnomalyModel model = AnomalyModel.fromBytes(stored.get().payload(), stored.get().featureStats(),
                    stored.get().threshold(), stored.get().version());
            History h = history(user, accountId, yesterday);
            Set<String> flagged = new HashSet<>();
            for (Store.Expense e : h.expenses()) {
                if (e.date().isBefore(today.minusDays(scoreDays)) || e.date().isBefore(h.first().plusDays(WARMUP_DAYS))) {
                    continue;
                }
                m.add("scored", 1);
                String unit = Store.key(e.categoryId(), e.date());
                if (!h.oneTime().contains(unit)
                        && model.isAnomalous(Features.of(e.amount(), e.categoryId(), e.date(), h.context()))) {
                    flagged.add(unit);
                }
            }
            for (String unit : flagged) {
                UUID categoryId = UUID.fromString(unit.substring(0, unit.indexOf('@')));
                LocalDate date = LocalDate.parse(unit.substring(unit.indexOf('@') + 1));
                BigDecimal limit = h.limitOn(date);
                if (limit == null) {
                    m.add("dropped", 1);
                    continue;
                }
                BigDecimal minAbsolute = limit.multiply(MIN_ABSOLUTE_SHARE).setScale(2, RoundingMode.HALF_EVEN);
                Optional<Explanation.Finding> f = Explanation.daily(h.categoryTotal(categoryId, date),
                        h.sameWeekdayHistory(categoryId, date), minAbsolute);
                if (f.isEmpty()) {
                    m.add("dropped", 1);
                    continue;
                }
                if (names == null) {
                    names = store.categoryNames(user.id());
                }
                String message = Explanation.message(names.getOrDefault(categoryId, "Spending"), date.getDayOfWeek(),
                        f.get());
                boolean written = store.insertAlert(new Store.Alert(user.id(), accountId, categoryId, date,
                        f.get().observed(), f.get().baseline(), f.get().ratio(), message, model.version(),
                        clock.instant()));
                m.add(written ? "alerts" : "alreadyAlerted", 1);
            }
        }
    }

    // ---------------------------------------------------------------- forecast

    private void forecast(Store.User user, Metrics m) throws SQLException {
        LocalDate today = LocalDate.now(clock.withZone(user.zone()));
        LocalDate yesterday = today.minusDays(1);
        LocalDate monthEnd = today.withDayOfMonth(today.lengthOfMonth());
        List<UUID> written = new ArrayList<>();
        for (UUID accountId : store.limitAccounts(user.id())) {
            History h = history(user, accountId, yesterday);
            if (h.first() == null) {
                continue;
            }
            double[] series = h.dailySeries(yesterday);
            if (!HoltWinters.canFit(series.length)) {
                m.add("accountsLearning", 1);
                continue;
            }
            double[] expected = HoltWinters.fit(series).forecast((int) ChronoUnit.DAYS.between(today, monthEnd) + 1);
            List<BigDecimal> values = new ArrayList<>();
            for (double v : expected) {
                values.add(BigDecimal.valueOf(v).setScale(2, RoundingMode.HALF_EVEN));
            }
            store.replaceForecast(user.id(), accountId, today, values, "hw-v1-" + VERSION_DATE.format(today),
                    clock.instant());
            written.add(accountId);
            m.add("accounts", 1);
            HoltWinters.Backtest b = HoltWinters.backtest(series, BACKTEST_DAYS);
            if (b != null) {
                m.add("backtested", 1);
                m.addDouble("maeSum", b.mae());
                m.addDouble("naiveMaeSum", b.naiveMae());
            }
        }
        store.deleteForecastsExcept(user.id(), written);
    }

    // ---------------------------------------------------------------- plumbing

    @FunctionalInterface
    private interface PerUser {
        void run(Store.User user, Metrics m) throws SQLException;
    }

    private boolean logged(String job, PerUser work) throws SQLException {
        Connection db = store.connection();
        UUID runId = store.startRun(job, clock.instant());
        db.commit();
        Metrics m = new Metrics();
        int failed = 0;
        List<Store.User> users = store.users();
        for (Store.User user : users) {
            try {
                work.run(user, m);
                db.commit();
            } catch (RuntimeException | SQLException e) {
                db.rollback();
                failed++;
                log.println(job + ": user " + user.id() + " failed: " + e);
            }
        }
        m.add("failedUsers", failed);
        String status = failed == 0 ? "SUCCESS" : failed == users.size() ? "FAILED" : "PARTIAL";
        String metrics = Json.object(m.summary(job));
        store.finishRun(runId, status, metrics, clock.instant());
        db.commit();
        log.println(job + ": " + status + " " + metrics);
        return failed == 0;
    }

    private History history(Store.User user, UUID accountId, LocalDate through) throws SQLException {
        return new History(store.limitExpenses(user.id(), accountId, through), store.limitRules(accountId),
                store.incomeDates(user.id()), store.oneTimeDays(accountId));
    }

    /** One account's limit-counting spending history and its context, through yesterday. */
    static final class History {

        private final List<Store.Expense> expenses;
        private final TreeMap<LocalDate, Optional<BigDecimal>> rules;
        private final Set<String> oneTime;
        private final Map<LocalDate, BigDecimal> dayTotals = new HashMap<>();
        private final Map<String, BigDecimal> categoryTotals = new HashMap<>();
        private final Features.Context context;

        History(List<Store.Expense> expenses, TreeMap<LocalDate, Optional<BigDecimal>> rules,
                List<LocalDate> incomes, Set<String> oneTime) {
            this.expenses = expenses;
            this.rules = rules;
            this.oneTime = oneTime;
            for (Store.Expense e : expenses) {
                dayTotals.merge(e.date(), e.amount(), BigDecimal::add);
                categoryTotals.merge(Store.key(e.categoryId(), e.date()), e.amount(), BigDecimal::add);
            }
            this.context = new Features.Context(dayTotals, this::limitOn, incomes);
        }

        List<Store.Expense> expenses() {
            return expenses;
        }

        Set<String> oneTime() {
            return oneTime;
        }

        Features.Context context() {
            return context;
        }

        LocalDate first() {
            return expenses.isEmpty() ? null : expenses.get(0).date();
        }

        BigDecimal limitOn(LocalDate day) {
            Map.Entry<LocalDate, Optional<BigDecimal>> rule = rules.floorEntry(day);
            return rule == null ? null : rule.getValue().filter(a -> a.signum() > 0).orElse(null);
        }

        BigDecimal categoryTotal(UUID categoryId, LocalDate day) {
            return categoryTotals.getOrDefault(Store.key(categoryId, day), BigDecimal.ZERO);
        }

        /** The category's totals on up to 8 previous same weekdays since the first expense, one-time days skipped. */
        List<BigDecimal> sameWeekdayHistory(UUID categoryId, LocalDate day) {
            List<BigDecimal> out = new ArrayList<>();
            for (LocalDate d = day.minusWeeks(1); !d.isBefore(first()) && out.size() < BASELINE_OCCURRENCES;
                 d = d.minusWeeks(1)) {
                if (!oneTime.contains(Store.key(categoryId, d))) {
                    out.add(categoryTotal(categoryId, d));
                }
            }
            return out;
        }

        /** Spend per day from the first expense through {@code last}, zeros included. */
        double[] dailySeries(LocalDate last) {
            int n = (int) ChronoUnit.DAYS.between(first(), last) + 1;
            double[] xs = new double[Math.max(n, 0)];
            for (int i = 0; i < xs.length; i++) {
                xs[i] = dayTotals.getOrDefault(first().plusDays(i), BigDecimal.ZERO).doubleValue();
            }
            return xs;
        }
    }

    /** Counters for one job run, summarized into {@code ml_run.metrics}. */
    static final class Metrics {

        private final Map<String, Integer> counts = new LinkedHashMap<>();
        private final Map<String, Double> sums = new LinkedHashMap<>();

        void add(String name, int n) {
            counts.merge(name, n, Integer::sum);
        }

        void addDouble(String name, double v) {
            sums.merge(name, v, Double::sum);
        }

        int count(String name) {
            return counts.getOrDefault(name, 0);
        }

        Map<String, Object> summary(String job) {
            Map<String, Object> out = new LinkedHashMap<>(counts);
            if (job.equals("train-category")) {
                int evaluated = count("evaluated");
                out.put("accuracy", evaluated == 0 ? null : (double) count("correct") / evaluated);
            }
            if (job.equals("forecast")) {
                int n = count("backtested");
                out.put("mae", n == 0 ? null : sums.getOrDefault("maeSum", 0.0) / n);
                out.put("naiveMae", n == 0 ? null : sums.getOrDefault("naiveMaeSum", 0.0) / n);
                out.put("backtestDays", BACKTEST_DAYS);
            }
            return out;
        }
    }
}
