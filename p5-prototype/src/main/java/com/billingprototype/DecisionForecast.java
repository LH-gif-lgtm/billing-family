package com.billingprototype;

import java.util.ArrayList;
import java.util.List;

/**
 * P5-R10 需求预测：移动平均（MA）、加权移动平均（WMA）、指数平滑（SES）、
 * 季节朴素（周周期）与滚动回测。回测严格按时间顺序：用 t 之前的数据预测 t，
 * 不训练未来数据。模型选择依据回测 WAPE（不可用则 MAE），全零/样本不足回退 MA。
 */
final class DecisionForecast {
    private DecisionForecast() {}

    static final String MA = "移动平均";
    static final String WMA = "加权移动平均";
    static final String SES = "指数平滑";
    static final String SEASONAL = "季节朴素";

    static final int MA_WINDOW = 7;
    static final int WMA_WINDOW = 7;
    static final double ALPHA = 0.3;
    static final int SEASONAL_CYCLE = 7;
    static final int MIN_SEASONAL_DAYS = 56;
    static final int MIN_ACTIVE_DAYS = 28;
    static final int MIN_BACKTEST_DAYS = 14;

    record Backtest(String model, double mae, double wape, double bias, int points, boolean valid, String note) {}

    record Result(String sku, String warehouse, int horizon, String model, double dailyAverage,
                  int total, int[] daily, Backtest backtest, String sufficiency,
                  int intervalLow, int intervalHigh, boolean seasonal) {}

    /** 模型是否可用；样本不足时只在回退集合中选择。 */
    private static boolean allowed(String model, int[] series) {
        if (model.equals(SEASONAL)) {
            return series.length >= MIN_SEASONAL_DAYS && DecisionMath.nonZero(series) >= MIN_ACTIVE_DAYS;
        }
        return true;
    }

    static List<String> candidates(int[] series) {
        var models = new ArrayList<String>();
        models.add(MA);
        models.add(WMA);
        models.add(SES);
        if (allowed(SEASONAL, series)) models.add(SEASONAL);
        return models;
    }

    static double dailyForecast(String model, int[] series, int day) {
        int n = series.length;
        if (n == 0) return 0;
        return switch (model) {
            case WMA -> weighted(series, Math.min(WMA_WINDOW, n));
            case SES -> ses(series);
            case SEASONAL -> {
                int active = 0;
                double sum = 0;
                for (int t = Math.max(0, n - 28); t < n; t++) {
                    if (t % SEASONAL_CYCLE == day % SEASONAL_CYCLE) { sum += series[t]; active++; }
                }
                yield active == 0 ? DecisionMath.mean(series) : sum / active;
            }
            default -> DecisionMath.mean(java.util.Arrays.copyOfRange(series, Math.max(0, n - MA_WINDOW), n));
        };
    }

    private static double weighted(int[] series, int window) {
        double sum = 0, weight = 0;
        for (int i = 0; i < window; i++) {
            int value = series[series.length - window + i];
            int w = i + 1;
            sum += value * w;
            weight += w;
        }
        return weight == 0 ? 0 : sum / weight;
    }

    private static double ses(int[] series) {
        if (series.length == 0) return 0;
        double level = series[0];
        for (int i = 1; i < series.length; i++) level = ALPHA * series[i] + (1 - ALPHA) * level;
        return level;
    }

    /** 滚动一步回测：最后 20% 天作为验证窗口，用之前的数据预测当天的需求。 */
    static Backtest backtest(String model, int[] series) {
        int n = series.length;
        int testSize = Math.max(MIN_BACKTEST_DAYS, n / 5);
        int start = n - testSize;
        if (model.equals(SEASONAL) && !allowed(model, series)) {
            return new Backtest(model, 0, 0, 0, 0, false, "样本不足，季节模型不参与比较。");
        }
        if (start < 7) {
            return new Backtest(model, 0, 0, 0, 0, false, "历史少于 7 天，无法回测。");
        }
        double absError = 0, actualSum = 0, biasSum = 0;
        int points = 0;
        for (int t = start; t < n; t++) {
            int[] history = java.util.Arrays.copyOfRange(series, 0, t);
            double predicted = dailyForecast(model, history, t);
            double actual = series[t];
            absError += Math.abs(predicted - actual);
            actualSum += actual;
            biasSum += predicted - actual;
            points++;
        }
        double mae = points == 0 ? 0 : absError / points;
        Double wape = actualSum == 0 ? null : absError / actualSum;
        return new Backtest(model, mae, wape == null ? Double.NaN : wape, biasSum / Math.max(1, points),
                points, true, actualSum == 0 ? "验证期需求全零，WAPE 不适用。" : "按时间顺序一步回测。");
    }

    static String chooseModel(int[] series) {
        if (DecisionMath.nonZero(series) == 0) return MA;
        var best = MA;
        double bestScore = Double.MAX_VALUE;
        for (var model : candidates(series)) {
            var result = backtest(model, series);
            if (!result.valid()) continue;
            double score = Double.isNaN(result.wape()) ? result.mae() : result.wape();
            if (score < bestScore - 1e-9) { bestScore = score; best = model; }
        }
        return best;
    }

    static Result forecast(String sku, String warehouse, int[] series, int horizon, String requestedModel) {
        if (horizon <= 0) throw new IllegalArgumentException("预测期必须大于零。");
        int active = DecisionMath.nonZero(series);
        var candidates = candidates(series);
        String model = requestedModel == null || requestedModel.isBlank() || requestedModel.equals("自动选择")
                ? chooseModel(series) : requestedModel;
        if (!candidates.contains(model)) model = MA;
        double daily = active == 0 ? 0 : Math.max(0, dailyForecast(model, series, 0));
        int[] dailyForecast = new int[horizon];
        int total = 0;
        for (int day = 0; day < horizon; day++) {
            int value = (int) Math.round(Math.max(0, dailyForecast(model, series, day)));
            dailyForecast[day] = value;
            total += value;
        }
        var backtest = backtest(model, series);
        double error = backtest.valid()
                ? (Double.isNaN(backtest.wape()) ? backtest.mae() : backtest.wape() * Math.max(1, daily)) : 0;
        int band = (int) Math.round(error);
        String sufficiency = active == 0 ? "无有效需求历史"
                : series.length < MIN_BACKTEST_DAYS ? "历史不足，预测仅作参考"
                : active < 10 ? "有效需求天数少，已回退保守模型"
                : model.equals(SEASONAL) ? "12 个月以上历史，周季节性可用"
                : "历史充足";
        boolean seasonal = model.equals(SEASONAL);
        return new Result(sku, warehouse, horizon, model, daily, total, dailyForecast, backtest,
                sufficiency, Math.max(0, total - band), total + band, seasonal);
    }
}
