package com.billingprototype;

import static com.billingprototype.Model.*;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * P5-R10 决策数据层：把当前可见合成库存/订单转换为决策输入，并生成确定性的日需求历史。
 * 需求历史规则（固定种子、无随机展示数据）：
 *   基础日需求 = SKU 基础量 × 仓库系数 × 周内系数 × 年度季节系数 × 噪声；
 *   噪声由 splitmix64(种子 = SKU 序号×97 + 仓库序号) 生成，范围 [-40%, +40%]；
 *   零需求概率按场景调整（间歇需求场景）。相同商品/仓库在任意批次得到相同序列。
 * 不访问正式账本、SQL 或网络；不写文件。
 */
final class DecisionData {
    private DecisionData() {}

    static final String CATEGORY_PACKAGING = "包装材料";
    static final String CATEGORY_EQUIPMENT = "器具设备";
    static final String CATEGORY_STORAGE = "仓储用品";

    static final int[] BASE_DEMAND = {6, 5, 3, 2, 4, 3};
    static final double[] WAREHOUSE_FACTOR = {1.0, 0.8};
    static final double[] WEEK_FACTOR = {1.0, 1.1, 1.0, 0.9, 1.2, 1.4, 0.55};
    static final int[] LEAD_DAYS = {7, 12, 5};
    static final double[] LEAD_SIGMA = {1.5, 2.5, 1.0};
    static final int[] MOQ = {10, 20, 5};
    static final int[] PACK = {5, 10, 1};

    record Profile(String sku, String name, String category, Warehouse warehouse,
                   int onHand, int inspection, int damaged, int unsaleable, int incoming,
                   BigDecimal unitCost, int supplierIndex, int leadDays, double leadSigma,
                   int moq, int pack) {
        int available() { return onHand; }
        int sellable() { return onHand; }
        int physical() { return onHand + inspection + damaged + unsaleable; }
        int inventoryPosition() { return onHand + incoming; }
        String supplier() { return SyntheticDataProvider.SUPPLIERS[supplierIndex % 3]; }
        int dailyBase() { return BASE_DEMAND[SKU_INDEX(sku)]; }
    }

    record Input(List<Profile> profiles, Map<String, int[]> demand, Map<String, String> demandNotes) {
        Input {
            profiles = List.copyOf(profiles);
            demand = Map.copyOf(demand);
            demandNotes = Map.copyOf(demandNotes);
        }
        int[] series(Profile p) { return demand.get(key(p)); }
        static String key(Profile p) { return key(p.sku(), p.warehouse()); }
        static String key(String sku, Warehouse warehouse) { return sku + "@" + warehouse.name(); }
    }

    private static int SKU_INDEX(String sku) {
        for (int i = 0; i < SyntheticDataProvider.SKU.length; i++) {
            if (SyntheticDataProvider.SKU[i].equals(sku)) return i;
        }
        return Math.floorMod(sku.hashCode(), BASE_DEMAND.length);
    }

    static boolean knownSku(String sku) {
        return java.util.Arrays.asList(SyntheticDataProvider.SKU).contains(sku);
    }

    static String category(String sku) {
        int index = SKU_INDEX(sku);
        return index <= 1 ? CATEGORY_PACKAGING : index <= 3 ? CATEGORY_EQUIPMENT : CATEGORY_STORAGE;
    }

    /** 365 天日需求；确定性、与商品/仓库/场景绑定。 */
    static int[] demand(String sku, Warehouse warehouse, DemoScenario scenario) {
        int index = SKU_INDEX(sku);
        int wh = warehouse.ordinal();
        long seed = (long) index * 97 + wh * 7919 + 20261110L;
        double base = BASE_DEMAND[index] * WAREHOUSE_FACTOR[wh];
        int[] series = new int[365];
        double growth = scenario == DemoScenario.SEASONAL ? 1.20 : 0;
        double spike = scenario == DemoScenario.SPIKE ? 2.5 : 1.0;
        int sparseEvery = scenario == DemoScenario.INTERMITTENT ? 4 : 0;
        double slowFactor = scenario == DemoScenario.SLOW ? 0.05 : 1.0;
        double priceFactor = scenario == DemoScenario.PRICE_SURGE ? 1.2 : 1.0;
        int historyLimit = scenario == DemoScenario.LOW_HISTORY ? 20 : 365;
        for (int day = 0; day < 365; day++) {
            if (day < 365 - historyLimit) { series[day] = 0; continue; }
            int weekday = day % 7;
            double annual = 1 + 0.25 * Math.sin(2 * Math.PI * (day / 365.0) + 0.4);
            double seasonal = 1 + growth * (day / 365.0);
            double spikeFactor = day >= 355 ? spike : 1.0;
            double value = base * WEEK_FACTOR[weekday] * annual * seasonal * spikeFactor * slowFactor * priceFactor;
            long next = splitmix(seed + day * 131);
            double u = ((next >>> 11) & ((1L << 53) - 1)) / (double) (1L << 53);
            value *= 0.6 + 0.8 * u;
            int qty = (int) Math.max(0, Math.round(value));
            if (sparseEvery > 0 && day % sparseEvery != 0) qty = 0;
            series[day] = qty;
        }
        return series;
    }

    static long splitmix(long seed) {
        long z = seed + 0x9E3779B97F4A7C15L;
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }

    static Input build(SyntheticBusinessRepository repo) {
        var scenario = repo.scenario();
        var profiles = new ArrayList<Profile>();
        var demand = new LinkedHashMap<String, int[]>();
        var notes = new LinkedHashMap<String, String>();
        var incoming = incoming(repo);
        for (var stock : repo.stock()) {
            int index = SKU_INDEX(stock.sku());
            int supplier = index % 3;
            int lead = LEAD_DAYS[supplier];
            double sigma = LEAD_SIGMA[supplier];
            if (scenario == DemoScenario.SUPPLIER_DELAY) { lead *= 2; sigma *= 2; }
            var profile = new Profile(stock.sku(), stock.name(), category(stock.sku()), stock.warehouse(),
                    stock.available(), stock.inspection(), stock.damaged(), stock.unsaleable(),
                    incoming.getOrDefault(Input.key(stock.sku(), stock.warehouse()), 0),
                    stock.unitCost(), supplier, lead, sigma, MOQ[supplier], PACK[supplier]);
            profiles.add(profile);
            String key = Input.key(profile);
            demand.put(key, demand(stock.sku(), stock.warehouse(), scenario));
            notes.put(key, scenarioNote(scenario));
        }
        return new Input(profiles, demand, notes);
    }

    private static String scenarioNote(DemoScenario scenario) {
        return switch (scenario) {
            case SEASONAL -> "季节性增长场景：近一年需求按 120% 线性增长叠加年度周期。";
            case SPIKE -> "突发销量场景：最近 10 天需求放大 2.5 倍。";
            case SUPPLIER_DELAY -> "供应商延期场景：采购提前期与波动放大 2 倍。";
            case INTERMITTENT -> "间歇需求场景：每 4 天才有一次销售，适合检验回测回退。";
            case SLOW -> "长期滞销场景：需求系数降至 5%。";
            case LOW_HISTORY -> "历史不足场景：仅有最近 20 天需求记录。";
            default -> "常规合成需求：周内系数 + 年度周期 + 确定性噪声。";
        };
    }

    /** 已确认未交付采购（APPROVED/PARTIAL 未履约数量），按 SKU+仓库聚合。 */
    private static Map<String, Integer> incoming(SyntheticBusinessRepository repo) {
        var incoming = new LinkedHashMap<String, Integer>();
        for (var order : repo.orders(Center.PURCHASE)) {
            if (order.status() != Status.APPROVED && order.status() != Status.PARTIAL
                    && order.status() != Status.REVIEW) continue;
            for (var line : order.lines()) {
                int remaining = line.quantity() - line.fulfilled();
                if (remaining <= 0) continue;
                incoming.merge(Input.key(line.sku(), order.warehouse()), remaining, Integer::sum);
            }
        }
        return incoming;
    }

    static String formatSku(String sku) {
        return knownSku(sku) ? SyntheticDataProvider.name(sku) : sku;
    }

    static String percent(double value) { return String.format(Locale.ROOT, "%.1f%%", value * 100); }
}
