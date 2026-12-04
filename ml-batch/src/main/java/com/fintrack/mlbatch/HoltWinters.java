package com.fintrack.mlbatch;

/**
 * Additive Holt-Winters with a damped trend and weekly seasonality, for one account's daily spend.
 * Smoothing constants are picked from a small grid by one-step-ahead squared error. Forecasts are spend,
 * so they never go below zero.
 */
final class HoltWinters {

    static final int SEASON = 7;
    static final int MIN_DAYS = 2 * SEASON;
    private static final double PHI = 0.9;
    private static final double[] ALPHAS = {0.1, 0.2, 0.3, 0.5};
    private static final double[] BETAS = {0.0, 0.05, 0.1};
    private static final double[] GAMMAS = {0.1, 0.2, 0.3, 0.5};

    /** Error of a fit on all but the last {@code horizon} days, checked against those days. */
    record Backtest(double mae, double naiveMae, int days) {
    }

    private final double level;
    private final double trend;
    private final double[] seasonal;
    private final int n;

    private HoltWinters(double level, double trend, double[] seasonal, int n) {
        this.level = level;
        this.trend = trend;
        this.seasonal = seasonal;
        this.n = n;
    }

    static boolean canFit(int days) {
        return days >= MIN_DAYS;
    }

    static HoltWinters fit(double[] xs) {
        if (!canFit(xs.length)) {
            throw new IllegalArgumentException("Need at least " + MIN_DAYS + " days, got " + xs.length);
        }
        HoltWinters best = null;
        double bestError = Double.POSITIVE_INFINITY;
        for (double a : ALPHAS) {
            for (double b : BETAS) {
                for (double g : GAMMAS) {
                    double[] error = new double[1];
                    HoltWinters m = run(xs, a, b, g, error);
                    if (error[0] < bestError) {
                        bestError = error[0];
                        best = m;
                    }
                }
            }
        }
        return best;
    }

    private static HoltWinters run(double[] xs, double alpha, double beta, double gamma, double[] sse) {
        double first = mean(xs, 0);
        double second = mean(xs, SEASON);
        double level = first;
        double trend = (second - first) / SEASON;
        double[] seasonal = new double[SEASON];
        for (int i = 0; i < SEASON; i++) {
            seasonal[i] = xs[i] - first;
        }
        double error = 0;
        for (int t = SEASON; t < xs.length; t++) {
            int s = t % SEASON;
            double predicted = level + PHI * trend + seasonal[s];
            error += (xs[t] - predicted) * (xs[t] - predicted);
            double previousLevel = level;
            level = alpha * (xs[t] - seasonal[s]) + (1 - alpha) * (level + PHI * trend);
            trend = beta * (level - previousLevel) + (1 - beta) * PHI * trend;
            seasonal[s] = gamma * (xs[t] - level) + (1 - gamma) * seasonal[s];
        }
        sse[0] = error;
        return new HoltWinters(level, trend, seasonal, xs.length);
    }

    /** Expected values for the next {@code horizon} days after the series. */
    double[] forecast(int horizon) {
        double[] out = new double[horizon];
        double damp = 0;
        for (int h = 1; h <= horizon; h++) {
            damp += Math.pow(PHI, h);
            out[h - 1] = Math.max(0, level + damp * trend + seasonal[(n + h - 1) % SEASON]);
        }
        return out;
    }

    /** @return null when there isn't enough history to hold out {@code horizon} days and still fit */
    static Backtest backtest(double[] xs, int horizon) {
        int train = xs.length - horizon;
        if (!canFit(train)) {
            return null;
        }
        double[] head = java.util.Arrays.copyOf(xs, train);
        double[] f = fit(head).forecast(horizon);
        double error = 0;
        double naive = 0;
        for (int h = 0; h < horizon; h++) {
            error += Math.abs(xs[train + h] - f[h]);
            naive += Math.abs(xs[train + h] - xs[train + h - SEASON]);
        }
        return new Backtest(error / horizon, naive / horizon, horizon);
    }

    private static double mean(double[] xs, int from) {
        double sum = 0;
        for (int i = from; i < from + SEASON; i++) {
            sum += xs[i];
        }
        return sum / SEASON;
    }
}
