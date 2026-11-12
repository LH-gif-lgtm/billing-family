package com.billingprototype;

import com.billingmodern.inventory.InventoryIntelligence;
import java.util.List;

/**
 * R12-02b：原型预测 API 保留为兼容代理，全部委托共享 InventoryIntelligence；
 * 本类不再维护独立公式。R10 与 R11 使用同一 MA/WMA/SES/季节朴素与回测。
 */
final class DecisionForecast {
    private DecisionForecast() {}

    static final String MA = InventoryIntelligence.MA;
    static final String WMA = InventoryIntelligence.WMA;
    static final String SES = InventoryIntelligence.SES;
    static final String SEASONAL = InventoryIntelligence.SEASONAL;
    static final int MA_WINDOW = InventoryIntelligence.MA_WINDOW;
    static final int WMA_WINDOW = InventoryIntelligence.WMA_WINDOW;
    static final double ALPHA = InventoryIntelligence.ALPHA;
    static final int SEASONAL_CYCLE = InventoryIntelligence.SEASONAL_CYCLE;
    static final int MIN_SEASONAL_DAYS = 56;
    static final int MIN_ACTIVE_DAYS = 28;
    static final int MIN_BACKTEST_DAYS = 14;

    record Backtest(String model, double mae, double wape, double bias, int points, boolean valid, String note) {}

    record Result(String sku, String warehouse, int horizon, String model, double dailyAverage,
                  int total, int[] daily, Backtest backtest, String sufficiency,
                  int intervalLow, int intervalHigh, boolean seasonal) {}

    static List<String> candidates(int[] series) {
        return InventoryIntelligence.candidates(series);
    }

    static double dailyForecast(String model, int[] series, int day) {
        return InventoryIntelligence.dailyForecast(model, series, day);
    }

    static Backtest backtest(String model, int[] series) {
        var shared = InventoryIntelligence.backtest(model, series);
        return new Backtest(shared.model(), shared.mae(), shared.wape(), shared.bias(),
                shared.points(), shared.valid(),
                shared.valid() ? (Double.isNaN(shared.wape()) ? "验证期需求全零，WAPE 不适用。" : "按时间顺序一步回测。")
                        : "样本不足，模型不参与比较。");
    }

    static String chooseModel(int[] series) {
        return InventoryIntelligence.chooseModel(series);
    }

    static Result forecast(String sku, String warehouse, int[] series, int horizon, String requestedModel) {
        if (horizon <= 0) throw new IllegalArgumentException("预测期必须大于零。");
        var input = new InventoryIntelligence.Input(sku, warehouse, series, 0, 0, 1, 0, 1, 1, null, "");
        var shared = InventoryIntelligence.forecast(input, horizon, requestedModel);
        var backtest = new Backtest(shared.model(), shared.backtest().mae(), shared.backtest().wape(),
                shared.backtest().bias(), shared.backtest().points(), shared.backtest().valid(),
                shared.backtest().valid() ? "按时间顺序一步回测。" : "样本不足，模型不参与比较。");
        double error = shared.backtest().valid()
                ? (Double.isNaN(shared.backtest().wape()) ? shared.backtest().mae()
                : shared.backtest().wape() * Math.max(1, shared.daily())) : 0;
        int band = (int) Math.round(error);
        return new Result(sku, warehouse, horizon, shared.model(), shared.daily(), shared.total(),
                shared.dailyValues(), backtest, shared.sufficiency(),
                Math.max(0, shared.total() - band), shared.total() + band, shared.seasonal());
    }
}
