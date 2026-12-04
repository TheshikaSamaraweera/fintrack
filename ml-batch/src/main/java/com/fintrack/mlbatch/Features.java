package com.fintrack.mlbatch;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What the anomaly model sees for one expense (SPEC §11 Phase 4): amount, category, weekday, day of month,
 * days since the last income, the 7-day rolling spend and the share of the daily limit used that day.
 * Money is turned into plain numbers here only to describe a pattern; nothing computed from them is money.
 */
final class Features {

    static final int MAX_DAYS_SINCE_INCOME = 40;

    /**
     * @param dayTotals   the account's limit-counting spend per day
     * @param limitOn     the daily limit on a day, or null when there is none
     * @param incomeDates the user's income dates
     */
    record Context(Map<LocalDate, BigDecimal> dayTotals, Function<LocalDate, BigDecimal> limitOn,
                   List<LocalDate> incomeDates) {
    }

    /** Numeric features by name (unscaled) plus the category's one-hot feature name. */
    record Row(Map<String, Double> numeric, String category) {
    }

    private Features() {
    }

    static Row of(BigDecimal amount, java.util.UUID categoryId, LocalDate day, Context ctx) {
        Map<String, Double> f = new LinkedHashMap<>();
        double angle = 2 * Math.PI * (day.getDayOfWeek().getValue() - 1) / 7;
        BigDecimal limit = ctx.limitOn().apply(day);
        double limitValue = limit == null || limit.signum() <= 0 ? 0 : limit.doubleValue();

        f.put("amount", Math.log1p(amount.doubleValue()));
        f.put("weekday_sin", Math.sin(angle));
        f.put("weekday_cos", Math.cos(angle));
        f.put("day_of_month", (day.getDayOfMonth() - 1) / 30.0);
        f.put("days_since_income", (double) daysSinceIncome(day, ctx.incomeDates()));
        double rolling = 0;
        for (int i = 1; i <= 7; i++) {
            rolling += ctx.dayTotals().getOrDefault(day.minusDays(i), BigDecimal.ZERO).doubleValue();
        }
        f.put("rolling_7", limitValue == 0 ? 0 : rolling / limitValue);
        f.put("limit_used", limitValue == 0 ? 0
                : ctx.dayTotals().getOrDefault(day, BigDecimal.ZERO).doubleValue() / limitValue);
        return new Row(f, "cat:" + categoryId);
    }

    private static int daysSinceIncome(LocalDate day, List<LocalDate> incomes) {
        LocalDate latest = null;
        for (LocalDate d : incomes) {
            if (!d.isAfter(day) && (latest == null || d.isAfter(latest))) {
                latest = d;
            }
        }
        return latest == null ? MAX_DAYS_SINCE_INCOME
                : (int) Math.min(MAX_DAYS_SINCE_INCOME, ChronoUnit.DAYS.between(latest, day));
    }

    /** Standardizes each numeric feature with the training mean and standard deviation. */
    static final class Scaler {

        private static final Pattern ENTRY = Pattern.compile("\"(\\w+)\":\\[([-+0-9.eE]+),([-+0-9.eE]+)]");
        private final Map<String, double[]> stats;

        private Scaler(Map<String, double[]> stats) {
            this.stats = stats;
        }

        static Scaler fit(List<Map<String, Double>> rows) {
            Map<String, double[]> stats = new TreeMap<>();
            for (String name : rows.get(0).keySet()) {
                double sum = 0;
                for (Map<String, Double> r : rows) {
                    sum += r.get(name);
                }
                double mean = sum / rows.size();
                double sq = 0;
                for (Map<String, Double> r : rows) {
                    sq += (r.get(name) - mean) * (r.get(name) - mean);
                }
                stats.put(name, new double[]{mean, Math.sqrt(sq / rows.size())});
            }
            return new Scaler(stats);
        }

        double scale(String name, double value) {
            double[] s = stats.get(name);
            return s[1] < 1e-9 ? 0 : (value - s[0]) / s[1];
        }

        /** {@code {"amount":[mean,sd],...}}, stored with the model. */
        String toJson() {
            StringBuilder sb = new StringBuilder("{");
            stats.forEach((k, v) -> sb.append(sb.length() > 1 ? "," : "").append('"').append(k).append("\":[")
                    .append(v[0]).append(',').append(v[1]).append(']'));
            return sb.append('}').toString();
        }

        static Scaler fromJson(String json) {
            Map<String, double[]> stats = new TreeMap<>();
            Matcher m = ENTRY.matcher(json.replace(" ", ""));
            while (m.find()) {
                stats.put(m.group(1), new double[]{Double.parseDouble(m.group(2)), Double.parseDouble(m.group(3))});
            }
            return new Scaler(stats);
        }
    }
}
