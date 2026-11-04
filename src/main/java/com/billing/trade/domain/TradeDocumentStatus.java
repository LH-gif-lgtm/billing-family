package com.billing.trade.domain;

import com.billing.domain.DomainException;

/**
 * 旧库观察到的单据状态。
 *
 * <p>旧库只有 0/1：销售额 708 行中 1 行 0、707 行 1；采购 541 行全部 1。根据命名与唯一草稿
 * 现象推断 0=草稿/未审核、1=已审核，但**没有通过旧 UI 操作验证**。因此这里保留
 * `INFERRED` 语义，不把状态机当成已证实。
 */
public enum TradeDocumentStatus {

    DRAFT(0, "草稿/未审核（推断）"),
    POSTED(1, "已审核（推断）");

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
        for (TradeDocumentStatus status : values()) {
            if (status.legacyCode == code) {
                return status;
            }
        }
        throw new DomainException("未知的旧单据状态：" + code);
    }
}
