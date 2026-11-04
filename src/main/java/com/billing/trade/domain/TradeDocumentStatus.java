package com.billing.trade.domain;

import com.billing.domain.DomainException;

/**
 * 单据状态。
 *
 * <p>旧库只有 0/1：销售额 708 行中 1 行 0、707 行 1；采购 541 行全部 1。根据命名与唯一草稿
 * 现象推断 0=草稿/未审核、1=已审核，但**没有通过旧 UI 操作验证**。V4 在此基础上扩展为
 * 可审计的现代状态机；旧 0/1 映射仍只用于迁移。
 *
 * <p>“保存/审核/过账/收款”不是同一个状态：本枚举只表达单据生命周期，
 * 收款由 {@code biz_payment} 独立表达。
 */
public enum TradeDocumentStatus {

    DRAFT(0, "草稿"),
    SUBMITTED(-1, "已提交待审核"),
    APPROVED(-1, "审核通过待过账"),
    POSTED(1, "已过账"),
    VOIDED(-1, "已撤销");

    private final int legacyCode;
    private final String description;

    TradeDocumentStatus(int legacyCode, String description) {
        this.legacyCode = legacyCode;
        this.description = description;
    }

    public int legacyCode() {
        return legacyCode;
    }

    public String description() {
        return description;
    }

    public static TradeDocumentStatus fromLegacyCode(int code) {
        if (code == 0) {
            return DRAFT;
        }
        if (code == 1) {
            return POSTED;
        }
        throw new DomainException("未知的旧单据状态：" + code);
    }
}
