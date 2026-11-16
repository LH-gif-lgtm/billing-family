package com.billing.formal.isolated;

import java.time.LocalDate;

/**
 * V4.7 决策参数模型：把 V4.0 的固定保守参数显式结构化，保留
 * {@code NON_PRODUCTION_PROVISIONAL_PARAMETERS} 状态，直到用户/政策确认正式配置。
 *
 * <p>参数来源：无正式采购提前期/MOQ/包装/服务水平配置时的临时保守值；
 * 不得用于生产采购指令或对外承诺的预测。正式配置建立后应提供
 * 来源、版本、生效时间与审核记录，并将 status 迁出本状态。
 */
public record DecisionParameters(
        double serviceLevel,
        int leadDays,
        double leadSigma,
        int moq,
        int pack,
        int historyDays,
        int horizon,
        String status,
        String version,
        String source,
        LocalDate effectiveFrom) {

    public static final String STATUS_NON_PRODUCTION_PROVISIONAL = "NON_PRODUCTION_PROVISIONAL_PARAMETERS";

    public DecisionParameters {
        if (!(serviceLevel > 0 && serviceLevel < 1)) {
            throw new IllegalArgumentException("服务水平必须在 0 与 1 之间。");
        }
        if (leadDays < 0 || leadSigma < 0 || moq < 1 || pack < 1 || historyDays < 1 || horizon < 1) {
            throw new IllegalArgumentException("决策参数无效。");
        }
        status = status == null || status.isBlank() ? STATUS_NON_PRODUCTION_PROVISIONAL : status;
        version = version == null || version.isBlank() ? "PROVISIONAL-1" : version;
        source = source == null || source.isBlank() ? "固定保守参数（无正式配置）" : source;
    }

    /** V4.0 以来使用的固定保守参数；保持与既有测试/文档一致。 */
    public static DecisionParameters provisionalDefaults() {
        return new DecisionParameters(0.95, 7, 2.0, 1, 1, 90, 30,
                STATUS_NON_PRODUCTION_PROVISIONAL, "PROVISIONAL-1",
                "固定保守参数（无正式配置）", LocalDate.of(2026, 11, 16));
    }

    public boolean isProductionApproved() {
        return !STATUS_NON_PRODUCTION_PROVISIONAL.equals(status);
    }
}
