package com.billingmodern.inventory;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;

/**
 * R12-02 唯一库存智能算法源：安全库存、预测与回测、补货、风险、调拨、资金。
 * 纯 JDK；不依赖 JavaFX、SQLite、正式业务 Service 或网络。输入由 DTO 提供。
 * 公式与 R10 原型一致：Z·σd·√L；Z·√(Lσd²+d̄²σL²)；MA/WMA/SES/季节朴素 + 时间顺序回测。
 */
public final class InventoryIntelligence {
    public static final double[] SERVICE_LEVELS = {0.90, 0.95, 0.975, 0.99};

    private InventoryIntelligence() {}

    public record Input(String sku, String warehouse, int[] history, int onHand, int incoming,
                        int leadDays, double leadSigma, int moq, int pack, BigDecimal unitCost,
                        String supplier, int inspection, int damaged, int unsaleable,
                        double priceChangePct) {
        public Input { history = history.clone(); }
        public Input(String sku, String warehouse, int[] history, int onHand, int incoming,
                     int leadDays, double leadSigma, int moq, int pack, BigDecimal unitCost,
                     String supplier) {
            this(sku, warehouse, history, onHand, incoming, leadDays, leadSigma, moq, pack,
                    unitCost, supplier, 0, 0, 0, 0);
        }
        public int[] historyCopy() { return history.clone(); }
        public int inventoryPosition() { return onHand + incoming; }
        public int physical() { return onHand + inspection + damaged + unsaleable; }
    }

    public record Safety(String model, double z, double mean, double sigma, int leadDays,
                         double leadSigma, int suggested, boolean sufficient, String note) {}

    public record Backtest(String model, double mae, double wape, double bias, int points, boolean valid) {}

    public record Forecast(String model, int horizon, double daily, int total, int[] dailyValues,
                           Backtest backtest, String sufficiency, boolean seasonal) {
        public Forecast { dailyValues = dailyValues.clone(); }
    }

    public record Suggestion(String sku, String warehouse, int position, int safety, int reorderPoint,
                             int target, int quantity, BigDecimal capital, int leadDays, String supplier,
                             String priority, String note) {}

    public record Risk(String id, String sku, String warehouse, String type, String severity,
                       String evidence, String threshold, String action) {}

    public record Transfer(String sku, String source, String target, int quantity, int sourceSurplus,
                           int targetShortage, BigDecimal transferCost, BigDecimal purchaseCost,
                           String priority) {}

    public record Abc(String sku, BigDecimal value, double share, double cumulative, String grade) {}

    public record Capital(BigDecimal totalValue, BigDecimal deadValue, BigDecimal unsaleableValue,
                          BigDecimal incomingValue, double annualTurnover, double turnoverDays,
                          BigDecimal top1Share, BigDecimal top5Share, List<Abc> abc,
                          BigDecimal transferCost, BigDecimal purchaseAlternative) {}

    public record Snapshot(List<Risk> risks, List<Suggestion> suggestions, List<Forecast> forecasts,
                           List<Transfer> transfers) {
        public Snapshot {
            risks = List.copyOf(risks); suggestions = List.copyOf(suggestions);
            forecasts = List.copyOf(forecasts); transfers = List.copyOf(transfers);
        }
    }

    // ---------- 基础数学 ----------

    public static double z(double level) {
        if (!(level > 0 && level < 1)) throw new IllegalArgumentException("服务水平必须在 0 与 1 之间。");
        double p = level;
        double[] a = {-3.969683028665376e+01, 2.209460984245205e+02, -2.759285104469687e+02,
                1.383577518672690e+02, -3.066479806614716e+01, 2.506628277459239e+00};
        double[] b = {-5.447609879822406e+01, 1.615858368580409e+02, -1.556989798598866e+02,
                6.680131188771972e+01, -1.328068155288572e+01};
        double[] c = {-7.784894002430293e-03, -3.223964580411365e-01, -2.400758277161838e+00,
                -2.549732539343734e+00, 4.374664141464968e+00, 2.938163982698783e+00};
        double[] d = {7.784695709041462e-03, 3.224671290700398e-01, 2.445134137142996e+00,
                3.754408661907416e+00};
        double plow = 0.02425, phigh = 1 - plow;
        if (p < plow) {
            double q = Math.sqrt(-2 * Math.log(p));
            return (((((c[0] * q + c[1]) * q + c[2]) * q + c[3]) * q + c[4]) * q + c[5])
                    / ((((d[0] * q + d[1]) * q + d[2]) * q + d[3]) * q + 1);
        }
        if (p > phigh) {
            double q = Math.sqrt(-2 * Math.log(1 - p));
            return -(((((c[0] * q + c[1]) * q + c[2]) * q + c[3]) * q + c[4]) * q + c[5])
                    / ((((d[0] * q + d[1]) * q + d[2]) * q + d[3]) * q + 1);
        }
        double q = p - 0.5, r = q * q;
        return (((((a[0] * r + a[1]) * r + a[2]) * r + a[3]) * r + a[4]) * r + a[5]) * q
                / (((((b[0] * r + b[1]) * r + b[2]) * r + b[3]) * r + b[4]) * r + 1);
    }

    public static double mean(int[] series) {
        if (series.length == 0) return 0;
        double sum = 0;
        for (int value : series) sum += value;
        return sum / series.length;
    }

    public static double stddev(int[] series) {
        if (series.length < 2) return 0;
        double mean = mean(series);
        double sum = 0;
        for (int value : series) sum += (value - mean) * (value - mean);
        return Math.sqrt(sum / (series.length - 1));
    }

    public static int nonZero(int[] series) {
        int count = 0;
        for (int value : series) if (value > 0) count++;
        return count;
    }

    public static int sum(int[] series) {
        int total = 0;
        for (int value : series) total += value;
        return total;
    }

    public static double mean(double[] series) {
        if (series.length == 0) return 0;
        double sum = 0;
        for (double value : series) sum += value;
        return sum / series.length;
    }

    public static double stddev(double[] series) {
        if (series.length < 2) return 0;
        double mean = mean(series);
        double sum = 0;
        for (double value : series) sum += (value - mean) * (value - mean);
        return Math.sqrt(sum / (series.length - 1));
    }

    // ---------- 安全库存 ----------

    public static Safety safety(Input input, double level) {
        return safety(input.history(), level, input.leadDays(), input.leadSigma());
    }

    public static Safety safety(int[] demand, double level, int leadDays, double leadSigma) {
        int sample = demand.length;
        int active = nonZero(demand);
        boolean sufficient = sample >= 28 && active >= 10;
        double z = z(level);
        double mean = mean(demand);
        double sigma = stddev(demand);
        if (!sufficient) {
            return new Safety("A · 固定安全库存", z, mean, sigma, leadDays, leadSigma, 20,
                    false, "样本不足（有效 " + active + " 天），回退固定值 20。");
        }
        double variance = leadSigma <= 0.0001 ? leadDays * sigma * sigma
                : leadDays * sigma * sigma + mean * mean * leadSigma * leadSigma;
        String model = leadSigma <= 0.0001 ? "B · 需求波动" : "C · 需求与提前期共同波动";
        int suggested = (int) Math.ceil(z * Math.sqrt(Math.max(0, variance)));
        return new Safety(model, z, mean, sigma, leadDays, leadSigma, Math.max(0, suggested),
                true, "样本 " + sample + " 天，非零 " + active + " 天。");
    }

    public static int reorderPoint(double meanDaily, int leadDays, int safety) {
        return (int) Math.ceil(Math.max(0, meanDaily) * Math.max(0, leadDays)) + Math.max(0, safety);
    }

    public static int purchaseQuantity(int target, int position, int moq, int pack) {
        int needed = Math.max(0, target - position);
        if (needed == 0) return 0;
        int multiple = Math.max(1, pack);
        int rounded = (int) Math.ceil(needed / (double) multiple) * multiple;
        if (rounded < Math.max(1, moq)) rounded = (int) Math.ceil(Math.max(1, moq) / (double) multiple) * multiple;
        return rounded;
    }

    // ---------- 预测 ----------

    public static final String MA = "移动平均";
    public static final String WMA = "加权移动平均";
    public static final String SES = "指数平滑";
    public static final String SEASONAL = "季节朴素";
    public static final int MA_WINDOW = 7, WMA_WINDOW = 7, SEASONAL_CYCLE = 7;
    public static final double ALPHA = 0.3;

    public static List<String> candidates(int[] series) {
        var models = new ArrayList<String>();
        models.add(MA); models.add(WMA); models.add(SES);
        if (series.length >= 56 && nonZero(series) >= 28) models.add(SEASONAL);
        return models;
    }

    public static double dailyForecast(String model, int[] series, int day) {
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
                yield active == 0 ? mean(series) : sum / active;
            }
            default -> mean(java.util.Arrays.copyOfRange(series, Math.max(0, n - MA_WINDOW), n));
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

    public static Backtest backtest(String model, int[] series) {
        int n = series.length;
        int testSize = Math.max(14, n / 5);
        int start = n - testSize;
        if (model.equals(SEASONAL) && (n < 56 || nonZero(series) < 28)) {
            return new Backtest(model, 0, 0, 0, 0, false);
        }
        if (start < 7) return new Backtest(model, 0, 0, 0, 0, false);
        double absError = 0, actualSum = 0, biasSum = 0;
        int points = 0;
        for (int t = start; t < n; t++) {
            double predicted = dailyForecast(model, java.util.Arrays.copyOfRange(series, 0, t), t);
            absError += Math.abs(predicted - series[t]);
            actualSum += series[t];
            biasSum += predicted - series[t];
            points++;
        }
        return new Backtest(model, absError / Math.max(1, points),
                actualSum == 0 ? Double.NaN : absError / actualSum,
                biasSum / Math.max(1, points), points, true);
    }

    public static String chooseModel(int[] series) {
        if (nonZero(series) == 0) return MA;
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

    public static Forecast forecast(Input input, int horizon, String requested) {
        int[] series = input.history();
        var candidates = candidates(series);
        String model = requested == null || requested.isBlank() || requested.equals("自动选择")
                ? chooseModel(series) : requested;
        if (!candidates.contains(model)) model = MA;
        double daily = nonZero(series) == 0 ? 0 : Math.max(0, dailyForecast(model, series, 0));
        int[] values = new int[Math.max(0, horizon)];
        int total = 0;
        for (int day = 0; day < values.length; day++) {
            values[day] = (int) Math.round(Math.max(0, dailyForecast(model, series, day)));
            total += values[day];
        }
        var backtest = backtest(model, series);
        String sufficiency = nonZero(series) == 0 ? "无有效需求历史"
                : series.length < 14 ? "历史不足，预测仅作参考"
                : nonZero(series) < 10 ? "有效需求天数少，已回退保守模型"
                : model.equals(SEASONAL) ? "12 个月以上历史，周季节性可用" : "历史充足";
        return new Forecast(model, horizon, daily, total, values, backtest, sufficiency,
                model.equals(SEASONAL));
    }

    // ---------- 补货 ----------

    public static Suggestion replenish(Input input, double level, int capacity) {
        var safety = safety(input, level);
        int position = input.inventoryPosition();
        int rop = reorderPoint(safety.mean(), input.leadDays(), safety.suggested());
        int target = (int) Math.ceil(safety.mean() * (input.leadDays() + 7)) + safety.suggested();
        int quantity = position < rop ? purchaseQuantity(target, position, input.moq(), input.pack()) : 0;
        String note = "";
        int capacityLeft = Math.max(0, capacity - input.onHand() - input.incoming());
        if (quantity > capacityLeft) { quantity = capacityLeft; note = "受仓库容量限制，建议数量被截断。"; }
        BigDecimal capital = quantity == 0 || input.unitCost() == null ? null
                : input.unitCost().multiply(BigDecimal.valueOf(quantity)).setScale(2, RoundingMode.HALF_UP);
        String priority = quantity == 0 ? "暂不补货"
                : position < safety.suggested() ? "紧急补货" : position < rop ? "高优先级" : "普通补货";
        return new Suggestion(input.sku(), input.warehouse(), position, safety.suggested(), rop, target,
                quantity, capital, input.leadDays(), input.supplier(), priority, note);
    }

    // ---------- 风险（12 类，确定性证据） ----------

    public static List<Risk> risks(List<Input> inputs, double level, boolean costVisible) {
        var risks = new ArrayList<Risk>();
        for (var input : inputs) {
            var safety = safety(input, level);
            double mean = safety.mean();
            String key = input.sku() + "@" + input.warehouse();
            int leadDemand = (int) Math.ceil(mean * input.leadDays());
            if (input.onHand() < safety.suggested()) {
                double gap = (safety.suggested() - input.onHand()) / (double) Math.max(1, safety.suggested());
                risks.add(new Risk("RISK-LOW-SAFETY-" + key, input.sku(), input.warehouse(), "LOW-SAFETY",
                        gap >= 0.5 ? "紧急" : gap >= 0.25 ? "重要" : "一般",
                        "当前 " + input.onHand() + " 件，低于建议安全库存 " + safety.suggested() + " 件",
                        safety.model(), "安排补货或由盈余仓调拨。"));
            }
            if (input.inventoryPosition() < leadDemand) {
                risks.add(new Risk("RISK-STOCKOUT-" + key, input.sku(), input.warehouse(), "STOCKOUT",
                        input.inventoryPosition() * 2 < leadDemand ? "紧急" : "重要",
                        "库存位置 " + input.inventoryPosition() + " 件，低于提前期需求 " + leadDemand + " 件",
                        "提前期 " + input.leadDays() + " 天 × 日均 " + String.format(Locale.ROOT, "%.1f", mean),
                        "立即补货或调拨。"));
            }
            int target = (int) Math.ceil(mean * (input.leadDays() + 7)) + safety.suggested();
            if (input.onHand() > target * 2 && input.onHand() > 40) {
                risks.add(new Risk("RISK-OVERSTOCK-" + key, input.sku(), input.warehouse(), "OVERSTOCK",
                        input.onHand() > target * 3 ? "重要" : "一般",
                        "当前 " + input.onHand() + " 件，超过目标库存 " + target + " 件的两倍",
                        "目标库存 = 日均×（提前期+复核期）+ 安全库存", "促销、调拨或暂停补货。"));
            }
            int[] series = input.history();
            if (sum(java.util.Arrays.copyOfRange(series, Math.max(0, series.length - 60), series.length)) == 0
                    && input.onHand() > 0) {
                risks.add(new Risk("RISK-SLOW-" + key, input.sku(), input.warehouse(), "SLOW-MOVING",
                        input.onHand() >= 30 ? "重要" : "一般", "近 60 天需求为 0，仍有库存 " + input.onHand() + " 件",
                        "连续 60 天零需求", "评估清仓、调拨或组合销售。"));
            }
            double annual = sum(series);
            double turnover = input.onHand() == 0 ? 0 : annual / Math.max(1, input.onHand());
            if (turnover < 1.0 && input.onHand() > 20) {
                risks.add(new Risk("RISK-TURNOVER-" + key, input.sku(), input.warehouse(), "TURNOVER",
                        turnover < 0.4 ? "重要" : "一般",
                        "年化周转 " + String.format(Locale.ROOT, "%.2f", turnover) + " 次", "周转率 < 1 次/年",
                        "检查滞销原因并优化采购节奏。"));
            }
            int recent = sum(java.util.Arrays.copyOfRange(series, Math.max(0, series.length - 30), series.length));
            int previous = sum(java.util.Arrays.copyOfRange(series, Math.max(0, series.length - 60),
                    Math.max(0, series.length - 30)));
            if (previous > 0) {
                double growth = (recent - previous) / (double) previous;
                if (Math.abs(growth) > 0.5) {
                    risks.add(new Risk("RISK-DEMAND-SHIFT-" + key, input.sku(), input.warehouse(),
                            "DEMAND-SHIFT", Math.abs(growth) > 1.0 ? "重要" : "一般",
                            "近 30 天需求 " + recent + " 件，前 30 天 " + previous + " 件（"
                                    + String.format(Locale.ROOT, "%.1f%%", growth * 100) + "）",
                            "需求环比变化 > 50%", growth > 0 ? "提前备货。" : "控制采购节奏。"));
                }
            }
            if (costVisible && input.unitCost() != null) {
                // 价格异常由适配器结合价格基线判定；此处保留成本可见性口径。
                if (input.unitCost().compareTo(BigDecimal.valueOf(500)) > 0) {
                    risks.add(new Risk("RISK-CAPITAL-" + key, input.sku(), input.warehouse(), "CAPITAL",
                            "提示", "单位成本 " + input.unitCost().toPlainString() + " 偏高",
                            "单位成本 > 500（演示）", "复核采购价与资金占用。"));
                }
            }
        }
        for (var input : inputs) {
            var safety = safety(input, level);
            String key = input.sku() + "@" + input.warehouse();
            int leadDemand = (int) Math.ceil(safety.mean() * input.leadDays());
            if (input.inspection() >= 10 || (safety.mean() > 0 && input.inspection() > safety.mean() * 10)) {
                risks.add(new Risk("RISK-INSPECTION-" + key, input.sku(), input.warehouse(), "INSPECTION",
                        "一般", "待检 " + input.inspection() + " 件", "待检 >= 10 件或超过 10 天需求",
                        "优先质检后转为可用。"));
            }
            double physical = Math.max(1, input.physical());
            double unsaleableShare = (input.damaged() + input.unsaleable()) / physical;
            if (unsaleableShare > 0.10) {
                risks.add(new Risk("RISK-UNSALEABLE-" + key, input.sku(), input.warehouse(), "UNSALEABLE",
                        unsaleableShare > 0.25 ? "重要" : "一般",
                        "不可售占比 " + String.format(Locale.ROOT, "%.1f%%", unsaleableShare * 100),
                        "不可售占比 > 10%", "质量处置并复盘供应商。"));
            }
            if (input.incoming() > Math.max(1, safety.mean() * input.leadDays()) * 3) {
                risks.add(new Risk("RISK-IN-TRANSIT-" + key, input.sku(), input.warehouse(), "IN-TRANSIT",
                        "一般", "在途/未交付 " + input.incoming() + " 件",
                        "未交付采购 > 3 倍提前期需求", "核对交期，避免重复采购。"));
            }
            if (costVisible && input.priceChangePct() > 0.15) {
                risks.add(new Risk("RISK-PRICE-UP-" + key, input.sku(), input.warehouse(), "PRICE-UP",
                        input.priceChangePct() > 0.40 ? "重要" : "一般",
                        "采购价较基线上涨 " + String.format(Locale.ROOT, "%.1f%%", input.priceChangePct() * 100),
                        "采购价上涨 > 15%", "复核采购价与替代供应商。"));
            }
        }
        if (costVisible) {
            BigDecimal total = BigDecimal.ZERO;
            var values = new LinkedHashMap<String, BigDecimal>();
            for (var input : inputs) {
                if (input.unitCost() == null) continue;
                BigDecimal value = input.unitCost().multiply(BigDecimal.valueOf(input.physical()));
                values.merge(input.sku(), value, BigDecimal::add);
                total = total.add(value);
            }
            for (var entry : values.entrySet()) {
                double share = total.signum() == 0 ? 0 : entry.getValue().doubleValue() / total.doubleValue();
                if (share > 0.40) {
                    var first = inputs.stream().filter(i -> i.sku().equals(entry.getKey())).findFirst().orElseThrow();
                    risks.add(new Risk("RISK-CONCENTRATION-" + entry.getKey(), first.sku(), first.warehouse(),
                            "CONCENTRATION", "一般",
                            "SKU " + entry.getKey() + " 占总库存金额 "
                                    + String.format(Locale.ROOT, "%.1f%%", share * 100),
                            "单一 SKU 金额占比 > 40%", "分散库存结构，评估替代与周转。"));
                }
            }
        }
        var bySku = new LinkedHashMap<String, List<Input>>();
        for (var input : inputs) bySku.computeIfAbsent(input.sku(), unused -> new ArrayList<>()).add(input);
        for (var entry : bySku.entrySet()) {
            if (entry.getValue().size() < 2) continue;
            var first = entry.getValue().get(0);
            var second = entry.getValue().get(1);
            int max = Math.max(first.onHand(), second.onHand());
            int min = Math.min(first.onHand(), second.onHand());
            if (max >= Math.max(30, min * 4) && min < safety(first, level).suggested()) {
                risks.add(new Risk("RISK-IMBALANCE-" + entry.getKey(), first.sku(), first.warehouse(),
                        "IMBALANCE", "重要",
                        first.warehouse() + " 与 " + second.warehouse() + " 库存比超过 4 倍（"
                                + max + " / " + min + "）",
                        "同 SKU 跨仓差异 > 4 倍且低仓低于安全库存", "生成调拨建议。"));
            }
        }
        return risks;
    }

    public static List<Transfer> transfers(List<Input> inputs, double level, BigDecimal unitTransferCost) {
        var transfers = new ArrayList<Transfer>();
        for (var source : inputs) {
            for (var target : inputs) {
                if (!source.sku().equals(target.sku()) || source.warehouse().equals(target.warehouse())) continue;
                var sourceSafety = safety(source, level);
                int sourceTarget = (int) Math.ceil(sourceSafety.mean() * (source.leadDays() + 7))
                        + sourceSafety.suggested();
                int surplus = Math.max(0, source.onHand() - Math.max(sourceTarget, sourceSafety.suggested()));
                var targetSafety = safety(target, level);
                int targetRop = reorderPoint(targetSafety.mean(), target.leadDays(), targetSafety.suggested());
                int shortage = Math.max(0, targetRop - target.inventoryPosition());
                if (surplus <= 0 || shortage <= 0) continue;
                int quantity = Math.min(surplus, shortage);
                quantity = quantity / Math.max(1, source.pack()) * Math.max(1, source.pack());
                if (quantity <= 0) continue;
                BigDecimal cost = unitTransferCost.multiply(BigDecimal.valueOf(quantity))
                        .setScale(2, RoundingMode.HALF_UP);
                BigDecimal purchase = target.unitCost() == null ? null
                        : target.unitCost().multiply(BigDecimal.valueOf(quantity))
                        .setScale(2, RoundingMode.HALF_UP);
                transfers.add(new Transfer(source.sku(), source.warehouse(), target.warehouse(), quantity,
                        surplus, shortage, cost, purchase, shortage >= targetSafety.suggested() ? "高优先级" : "普通"));
                break;
            }
        }
        return transfers;
    }

    public static Capital capital(List<Input> inputs, double level, BigDecimal unitTransferCost) {
        BigDecimal total = BigDecimal.ZERO, dead = BigDecimal.ZERO, unsaleable = BigDecimal.ZERO;
        BigDecimal incomingValue = BigDecimal.ZERO;
        var bySku = new LinkedHashMap<String, BigDecimal>();
        for (var input : inputs) {
            if (input.unitCost() == null) continue;
            BigDecimal value = input.unitCost().multiply(BigDecimal.valueOf(input.onHand()));
            total = total.add(value);
            bySku.merge(input.sku(), value, BigDecimal::add);
            unsaleable = unsaleable.add(input.unitCost()
                    .multiply(BigDecimal.valueOf(input.damaged() + input.unsaleable())));
            incomingValue = incomingValue.add(input.unitCost()
                    .multiply(BigDecimal.valueOf(input.incoming())));
            if (sum(java.util.Arrays.copyOfRange(input.history(),
                    Math.max(0, input.history().length - 60), input.history().length)) == 0) {
                dead = dead.add(value);
            }
        }
        var sorted = bySku.entrySet().stream().sorted((a, b) -> b.getValue().compareTo(a.getValue())).toList();
        var abc = new ArrayList<Abc>();
        double cumulative = 0;
        for (var entry : sorted) {
            double share = total.signum() == 0 ? 0 : entry.getValue().doubleValue() / total.doubleValue();
            cumulative += share;
            abc.add(new Abc(entry.getKey(), entry.getValue(), share, cumulative,
                    cumulative <= 0.70 ? "A" : cumulative <= 0.90 ? "B" : "C"));
        }
        BigDecimal top1 = sorted.isEmpty() || total.signum() == 0 ? BigDecimal.ZERO
                : BigDecimal.valueOf(sorted.get(0).getValue().doubleValue() / total.doubleValue());
        BigDecimal top5 = BigDecimal.ZERO;
        for (int i = 0; i < Math.min(5, sorted.size()); i++) top5 = top5.add(sorted.get(i).getValue());
        top5 = total.signum() == 0 ? BigDecimal.ZERO : top5.divide(total, 4, RoundingMode.HALF_UP);
        var suggestions = inputs.stream().map(input -> replenish(input, level, 2000)).toList();
        var transfers = transfers(inputs, level, unitTransferCost);
        BigDecimal transferCost = transfers.stream().map(Transfer::transferCost)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal purchaseCost = transfers.stream().map(Transfer::purchaseCost)
                .filter(java.util.Objects::nonNull).reduce(BigDecimal.ZERO, BigDecimal::add);
        double annualValue = inputs.stream().filter(input -> input.unitCost() != null)
                .mapToDouble(input -> input.unitCost().doubleValue() * sum(input.history())).sum();
        double turnover = total.signum() == 0 ? 0 : annualValue / total.doubleValue();
        return new Capital(total, dead, unsaleable, incomingValue, turnover,
                turnover <= 0 ? 0 : 365 / turnover, top1, top5, abc, transferCost, purchaseCost);
    }

    public static Snapshot snapshot(List<Input> inputs, double level, int horizon, int capacity,
                                    BigDecimal unitTransferCost) {
        var suggestions = inputs.stream().map(input -> replenish(input, level, capacity)).toList();
        var forecasts = inputs.stream().map(input -> forecast(input, horizon, "自动选择")).toList();
        var transfers = transfers(inputs, level, unitTransferCost);
        var risks = risks(inputs, level, inputs.stream().anyMatch(input -> input.unitCost() != null));
        return new Snapshot(risks, suggestions, forecasts, transfers);
    }
}
