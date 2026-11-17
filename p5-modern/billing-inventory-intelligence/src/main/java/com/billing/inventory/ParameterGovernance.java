package com.billingmodern.inventory;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * V4.7 智能库存参数治理：统一参数模型、版本、来源、生效期与差异解释。
 *
 * <p>参数来源四级（不可越级自动升级）：
 * {@code SYSTEM_DEFAULT < DEMO_PROVISIONAL < USER_CONFIGURED < APPROVED_POLICY}。
 * {@link #APPROVED_STATUS} 只能通过 {@link #approve} 显式产生（需要批准人/依据）；
 * 用户未批准（Q9 未决）时临时参数保持 {@link #NON_PRODUCTION_PROVISIONAL}，
 * 不得用于真实采购决策。
 */
public final class ParameterGovernance {
    private ParameterGovernance() {}

    public static final String NON_PRODUCTION_PROVISIONAL = "NON_PRODUCTION_PROVISIONAL_PARAMETERS";
    public static final String APPROVED_STATUS = "APPROVED_POLICY_PARAMETERS";

    public enum Source { SYSTEM_DEFAULT, DEMO_PROVISIONAL, USER_CONFIGURED, APPROVED_POLICY }

    /** 单个参数：名称/值/单位/适用范围/版本/来源/生效期/批准状态/修改说明。 */
    public record Parameter(String name, double value, String unit, String scope, String version,
                            Source source, LocalDate effectiveFrom, LocalDate effectiveTo,
                            String approvalState, String changeNote) {
        public Parameter {
            if (name == null || name.isBlank()) throw new IllegalArgumentException("参数名不能为空。");
            if (effectiveFrom == null) throw new IllegalArgumentException("生效日期不能为空。");
            if (effectiveTo != null && effectiveTo.isBefore(effectiveFrom)) {
                throw new IllegalArgumentException("失效日期不得早于生效日期。");
            }
        }
        public boolean expiredOn(LocalDate date) {
            return effectiveTo != null && date.isAfter(effectiveTo);
        }
    }

    /** 一版参数包：不可变；变更产生新版本（历史保留）。 */
    public record Pack(String id, String version, Source source, String status,
                       LocalDate effectiveFrom, LocalDate effectiveTo,
                       Map<String, Parameter> params) {
        public Pack {
            if (id == null || id.isBlank()) throw new IllegalArgumentException("参数包 ID 不能为空。");
            params = params instanceof TreeMap<String, Parameter> tree ? tree
                    : new TreeMap<>(params == null ? Map.<String, Parameter>of() : params);
            params = java.util.Collections.unmodifiableMap(params);
            if (effectiveFrom == null) throw new IllegalArgumentException("生效日期不能为空。");
        }

        /** 必需参数；缺失视为参数不足，调用方必须失败关闭而不是用默认值。 */
        public double get(String name) {
            var parameter = params.get(name);
            if (parameter == null) {
                throw new IllegalStateException("缺少参数：" + name);
            }
            return parameter.value();
        }

        public Double getOrNull(String name) {
            var parameter = params.get(name);
            return parameter == null ? null : parameter.value();
        }

        public boolean expiredOn(LocalDate date) {
            return effectiveTo != null && date.isAfter(effectiveTo);
        }

        /** 与另一版的差异（用于解释"参数变化为何导致建议变化"）。 */
        public List<String> diff(Pack other) {
            var changes = new ArrayList<String>();
            var names = new TreeMap<String, boolean[]>();
            params.keySet().forEach(n -> names.put(n, new boolean[]{true, false}));
            if (other != null) other.params.keySet().forEach(n -> names.put(n, new boolean[]{false, true}));
            for (var entry : names.entrySet()) {
                var mine = params.get(entry.getKey());
                var theirs = other == null ? null : other.params.get(entry.getKey());
                double before = theirs == null ? Double.NaN : theirs.value();
                double after = mine == null ? Double.NaN : mine.value();
                if (mine != null && theirs == null) {
                    changes.add(entry.getKey() + "：新增 " + after);
                } else if (mine == null) {
                    changes.add(entry.getKey() + "：移除（原 " + before + "）");
                } else if (Double.compare(before, after) != 0) {
                    changes.add(entry.getKey() + "：" + before + " → " + after);
                }
            }
            if (other != null && !other.version().equals(version)) {
                changes.addFirst("版本：" + other.version() + " → " + version);
            }
            return changes;
        }
    }

    /** 与 DecisionParameters.provisionalDefaults() 对齐的临时参数（PROVISIONAL-1）。 */
    public static Pack provisional(LocalDate effectiveFrom) {
        var params = new LinkedHashMap<String, Parameter>();
        put(params, "service.level", 0.95, "比率", "全局", "固定保守参数（无正式配置）", effectiveFrom);
        put(params, "lead.days", 7, "天", "全局", "固定保守参数（无供应商交货统计）", effectiveFrom);
        put(params, "lead.sigma", 2.0, "天", "全局", "固定保守参数", effectiveFrom);
        put(params, "moq.default", 1, "件", "全局", "固定保守参数", effectiveFrom);
        put(params, "pack.default", 1, "件", "全局", "固定保守参数", effectiveFrom);
        put(params, "history.days", 90, "天", "全局", "固定保守参数", effectiveFrom);
        put(params, "horizon.days", 30, "天", "全局", "固定保守参数", effectiveFrom);
        put(params, "review.days", 7, "天", "全局", "目标库存复核期", effectiveFrom);
        put(params, "capacity.default", 2000, "件", "仓库", "演示容量上限", effectiveFrom);
        put(params, "budget.capital", 0, "元", "全局", "0 = 不限预算", effectiveFrom);
        put(params, "anomaly.long.zero.days", 60, "天", "全局", "呆滞判定阈值", effectiveFrom);
        put(params, "health.dead.days", 60, "天", "全局", "呆滞天数阈值", effectiveFrom);
        put(params, "health.overstock.min", 40, "件", "全局", "过量库存最小件数", effectiveFrom);
        put(params, "forecast.interval.level", 0.80, "比率", "全局", "预测区间置信水平", effectiveFrom);
        return new Pack("PARAM-PACK", "PROVISIONAL-1", Source.DEMO_PROVISIONAL,
                NON_PRODUCTION_PROVISIONAL, effectiveFrom, null, params);
    }

    private static void put(Map<String, Parameter> params, String name, double value, String unit,
                            String scope, String sourceNote, LocalDate from) {
        params.put(name, new Parameter(name, value, unit, scope, "PROVISIONAL-1",
                Source.DEMO_PROVISIONAL, from, null, NON_PRODUCTION_PROVISIONAL, sourceNote));
    }

    /**
     * 修改参数：产生新版本（版本号 +1），来源保持原来源（不得越级）；
     * USER_CONFIGURED 之上如未批准仍保持临时状态。
     */
    public static Pack withParameter(Pack base, String name, double value, String changeNote) {
        if (base.status().equals(APPROVED_STATUS)) {
            throw new IllegalStateException("已批准参数包不可直接修改；须走新批准流程。");
        }
        var params = new LinkedHashMap<>(base.params());
        var old = params.get(name);
        params.put(name, new Parameter(name, value,
                old == null ? "" : old.unit(), old == null ? "全局" : old.scope(),
                nextVersion(base.version()), base.source(), base.effectiveFrom(), base.effectiveTo(),
                base.status(), changeNote == null ? "" : changeNote));
        return new Pack(base.id(), nextVersion(base.version()), base.source(), base.status(),
                base.effectiveFrom(), base.effectiveTo(), params);
    }

    /** 显式批准：仅此方法可产生 APPROVED_POLICY_PARAMETERS；需要批准人与依据。 */
    public static Pack approve(Pack base, String approver, String basis) {
        if (approver == null || approver.isBlank() || basis == null || basis.isBlank()) {
            throw new IllegalArgumentException("批准需要批准人与依据。");
        }
        var params = new LinkedHashMap<String, Parameter>();
        base.params().forEach((name, parameter) -> params.put(name, new Parameter(
                name, parameter.value(), parameter.unit(), parameter.scope(), parameter.version(),
                Source.APPROVED_POLICY, parameter.effectiveFrom(), parameter.effectiveTo(),
                APPROVED_STATUS, "批准人 " + approver + "；依据：" + basis)));
        return new Pack(base.id(), base.version(), Source.APPROVED_POLICY, APPROVED_STATUS,
                base.effectiveFrom(), base.effectiveTo(), params);
    }

    static String nextVersion(String version) {
        var matcher = java.util.regex.Pattern.compile("^(.*?)(\\d+)$").matcher(version);
        if (!matcher.find()) return version + "-2";
        return matcher.group(1) + (Long.parseLong(matcher.group(2)) + 1);
    }
}
