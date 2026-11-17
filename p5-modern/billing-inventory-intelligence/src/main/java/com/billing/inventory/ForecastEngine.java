package com.billingmodern.inventory;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * V4.7 需求预测引擎：在共享模型（MA/WMA/SES/季节朴素 + 时间顺序回测）之上
 * 补充 预测区间、区间覆盖率、样本量、冷启动/间歇需求状态与数据截止时间。
 *
 * <p>区间口径：日区间 = 预测值 ± Z(interval.level)·MAE；
 * 周期总量区间 = 总量 ± Z(interval.level)·MAE·√horizon。
 * 覆盖率 = 回测点中 |误差| ≤ Z·MAE 的比例（WAPE 分母为零时以 MAE 为准，不伪装准确率）。
 */
public final class ForecastEngine {
    private ForecastEngine() {}

    public static final String VERSION = "V47-1";

    public static final String STATUS_COMPUTED = "COMPUTED";
    public static final String STATUS_COLD_START = "COLD_START";
    public static final String STATUS_INSUFFICIENT_DATA = "INSUFFICIENT_DATA";
    public static final String STATUS_FAILED = "FAILED";

    public record Result(String sku, String warehouse, String status, String model, int horizon,
                         double daily, int total, int[] dailyValues, double intervalLow,
                         double intervalHigh, double coverage, int samples, int activeDays,
                         String dataQuality, InventoryIntelligence.Backtest backtest,
                         String parameterVersion, LocalDate dataCutoff, String note) {
        public Result {
            dailyValues = dailyValues.clone();
        }
    }

    public static Result compute(InventoryIntelligence.Input input,
                                 DecisionFacts.Facts facts, ParameterGovernance.Pack pack,
                                 LocalDate today) {
        var notes = new ArrayList<String>();
        try {
            var quality = DecisionFacts.assess(input, facts);
            notes.addAll(quality.problems());
            int horizon = (int) Math.round(pack.get("horizon.days"));
            int samples = input.history().length;
            int activeDays = InventoryIntelligence.nonZero(input.history());
            String dataQuality = quality.reliable()
                    ? (quality.problems().isEmpty() ? "正常" : "有问题：" + String.join("；", quality.problems()))
                    : "不可靠：" + String.join("；", quality.problems());
            if (activeDays == 0) {
                notes.add("无有效需求历史：冷启动，不输出可信预测。");
                return new Result(input.sku(), input.warehouse(), STATUS_COLD_START,
                        InventoryIntelligence.MA, horizon, 0, 0, new int[horizon], 0, 0, 0,
                        samples, 0, dataQuality, null, pack.version(), today,
                        "新品/零历史：需要销售数据后重新计算（不用默认值伪装预测）。");
            }
            if (!quality.reliable()) {
                notes.add("数据质量不足：拒绝输出可信预测。");
                return new Result(input.sku(), input.warehouse(), STATUS_INSUFFICIENT_DATA,
                        InventoryIntelligence.MA, horizon, 0, 0, new int[horizon], 0, 0, 0,
                        samples, activeDays, dataQuality, null, pack.version(), today,
                        "修复数据质量问题后重算。");
            }
            var forecast = InventoryIntelligence.forecast(input, horizon, "自动选择");
            var backtest = forecast.backtest();
            double intervalLevel = pack.get("forecast.interval.level");
            double z = InventoryIntelligence.z(intervalLevel);
            double mae = backtest.valid() ? backtest.mae() : 0;
            double half = z * mae * Math.sqrt(Math.max(1, horizon));
            double intervalLow = Math.max(0, forecast.total() - half);
            double intervalHigh = forecast.total() + half;
            int covered = 0;
            if (backtest.valid() && mae > 0) {
                // 区间覆盖率：回测逐点 |误差| ≤ Z·MAE 的比例（时间顺序，不乱序）。
                int n = samples;
                int testSize = Math.max(14, n / 5);
                for (int t = n - testSize; t < n; t++) {
                    double predicted = InventoryIntelligence.dailyForecast(forecast.model(),
                            java.util.Arrays.copyOfRange(input.history(), 0, t), t);
                    if (Math.abs(predicted - input.history()[t]) <= z * mae) covered++;
                }
            }
            String note = forecast.sufficiency();
            if (activeDays < 10) {
                notes.add("间歇性需求（非零 " + activeDays + " 天 < 10）：模型保守，预测仅作参考。");
            }
            notes.add("回测 " + (backtest.valid() ? "有效（" + backtest.points() + " 点，时间顺序）"
                    : "无效（样本不足）") + "；区间 = 总量 ± Z(" + intervalLevel + ")·MAE·√horizon。");
            return new Result(input.sku(), input.warehouse(), STATUS_COMPUTED, forecast.model(),
                    horizon, forecast.daily(), forecast.total(), forecast.dailyValues(),
                    intervalLow, intervalHigh,
                    backtest.valid() && backtest.points() > 0 ? covered / (double) backtest.points() : 0,
                    samples, activeDays, dataQuality, backtest, pack.version(), today,
                    String.join("；", notes));
        } catch (RuntimeException error) {
            notes.add("计算失败：" + error.getMessage());
            return new Result(input.sku(), input.warehouse(), STATUS_FAILED, "异常",
                    0, 0, 0, new int[0], 0, 0, 0, 0, 0, "计算失败", null, pack.version(), today,
                    String.join("；", notes));
        }
    }
}
