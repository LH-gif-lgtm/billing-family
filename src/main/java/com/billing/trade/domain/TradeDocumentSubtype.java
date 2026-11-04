package com.billing.trade.domain;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;

/**
 * 旧系统 32 条 `bill_kind` 记录：31 个业务子类 + 1 个“期初余额”伪子类。
 *
 * <p>证据：`bill_kind.csv`。`legacyTypeId/legacyKind` 只用于迁移映射；新系统使用枚举身份。
 */
public enum TradeDocumentSubtype {

    OPENING_BALANCE(-1, -1, "期初余额", TradeDocumentType.OPENING_BALANCE),

    PURCHASE_RECEIPT(4, 1, "采购收货", TradeDocumentType.PURCHASE),
    PURCHASE_RETURN(4, 2, "采购退货", TradeDocumentType.PURCHASE),

    SALE(14, 1, "销售开单", TradeDocumentType.SALE),
    SALE_RETURN(14, 2, "销售退货", TradeDocumentType.SALE),

    OTHER_RECEIPT(22, 1, "其他收货单", TradeDocumentType.OTHER_RECEIPT),
    OTHER_ISSUE(23, 1, "其他发货单", TradeDocumentType.OTHER_ISSUE),

    MATERIAL_ISSUE(25, 1, "领料单", TradeDocumentType.MATERIAL_ISSUE),
    MATERIAL_RETURN(25, 2, "退料单", TradeDocumentType.MATERIAL_ISSUE),

    TRANSFER_SAME_PRICE(26, 1, "同价调拨", TradeDocumentType.TRANSFER),
    TRANSFER_DIFFERENT_PRICE(26, 2, "异价调拨", TradeDocumentType.TRANSFER),

    DAMAGE(29, 1, "报损单", TradeDocumentType.DAMAGE),
    STOCKTAKE(30, 1, "盘点单", TradeDocumentType.STOCKTAKE),
    PRICE_ADJUSTMENT(31, 1, "调价单", TradeDocumentType.PRICE_ADJUSTMENT),

    CASH_EXPENSE(52, 1, "现金费用", TradeDocumentType.EXPENSE),
    NON_CASH_EXPENSE(52, 2, "非现金费用", TradeDocumentType.EXPENSE),
    OTHER_INCOME(53, 1, "其他收入", TradeDocumentType.OTHER_INCOME),

    PAYABLE(61, 2, "应付款单", TradeDocumentType.PAYABLE),
    RECEIVABLE(62, 2, "应收款单", TradeDocumentType.RECEIVABLE),

    SETTLEMENT_PAYABLE_TO_PAYABLE(63, 3, "应付转应付", TradeDocumentType.SETTLEMENT),
    SETTLEMENT_RECEIVABLE_TO_RECEIVABLE(63, 4, "应收转应收", TradeDocumentType.SETTLEMENT),
    SETTLEMENT_RECEIVABLE_OFFSET_PAYABLE(63, 5, "应收冲应付", TradeDocumentType.SETTLEMENT),
    SETTLEMENT_PAYABLE_OFFSET_RECEIVABLE(63, 6, "应付冲应收", TradeDocumentType.SETTLEMENT),

    BANK_CASH(86, 1, "银行存取单", TradeDocumentType.BANK_CASH),

    INTERNAL_LOAN_OUT(96, 1, "内部借款_借出", TradeDocumentType.LOAN),
    INTERNAL_LOAN_IN(96, 2, "内部借款_借入", TradeDocumentType.LOAN),
    INTERNAL_LOAN_OUT_REPAY(96, 3, "内部借款_借出收回", TradeDocumentType.LOAN),
    INTERNAL_LOAN_IN_REPAY(96, 4, "内部借款_借入还款", TradeDocumentType.LOAN),
    EXTERNAL_LOAN_OUT(96, 5, "对外借款_借出", TradeDocumentType.LOAN),
    EXTERNAL_LOAN_IN(96, 6, "对外借款_借入", TradeDocumentType.LOAN),
    EXTERNAL_LOAN_OUT_REPAY(96, 7, "对外借款_借出收回", TradeDocumentType.LOAN),
    EXTERNAL_LOAN_IN_REPAY(96, 8, "对外借款_借入还款", TradeDocumentType.LOAN);

    private final int legacyTypeId;
    private final int legacyKind;
    private final String displayName;
    private final TradeDocumentType documentType;

    TradeDocumentSubtype(int legacyTypeId, int legacyKind, String displayName,
                         TradeDocumentType documentType) {
        this.legacyTypeId = legacyTypeId;
        this.legacyKind = legacyKind;
        this.displayName = displayName;
        this.documentType = documentType;
    }

    public int legacyTypeId() {
        return legacyTypeId;
    }

    public int legacyKind() {
        return legacyKind;
    }

    public String displayName() {
        return displayName;
    }

    public TradeDocumentType documentType() {
        return documentType;
    }

    public boolean isOpeningBalance() {
        return this == OPENING_BALANCE;
    }

    public static List<TradeDocumentSubtype> forType(TradeDocumentType type) {
        return Arrays.stream(values())
                .filter(subtype -> subtype.documentType == type)
                .toList();
    }

    public static Optional<TradeDocumentSubtype> find(int legacyTypeId, int legacyKind) {
        return Arrays.stream(values())
                .filter(subtype -> subtype.legacyTypeId == legacyTypeId
                        && subtype.legacyKind == legacyKind)
                .findFirst();
    }

    /** 31 个真实业务子类（不含期初余额伪类型）。 */
    public static List<TradeDocumentSubtype> businessSubtypes() {
        return Arrays.stream(values()).filter(subtype -> !subtype.isOpeningBalance()).toList();
    }
}
