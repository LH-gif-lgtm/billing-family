package com.billing.trade.domain;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import com.billing.trade.security.TradeModule;

/**
 * 旧系统 17 个单据类型（含“期初余额”伪类型）的稳定映射。
 *
 * <p>证据：`bill_type.csv`（只读旧库 reference-data）。`legacyId` 是旧库的 `billtype`，
 * 新系统不得依赖该数字做业务分支；它只用于迁移与对账。新业务请使用枚举本身。
 */
public enum TradeDocumentType {

    OPENING_BALANCE(-1, "00001", "期初余额", "", StockEffect.NONE, false),
    PURCHASE(4, "00001", "采购开单", "p_purchase", StockEffect.INBOUND, true),
    SALE(14, "00001", "销售开单", "s_sale", StockEffect.OUTBOUND, true),
    OTHER_RECEIPT(22, "00001", "其他收货单", "h_otherin", StockEffect.INBOUND, true),
    OTHER_ISSUE(23, "00001", "其他发货单", "h_otherout", StockEffect.OUTBOUND, true),
    MATERIAL_ISSUE(25, "00001", "领料单", "h_linniao", StockEffect.OUTBOUND, true),
    TRANSFER(26, "00001", "调拨单", "h_tiaobu", StockEffect.TRANSFER, true),
    DAMAGE(29, "00001", "报损单", "h_baosun", StockEffect.OUTBOUND, true),
    STOCKTAKE(30, "00001", "盘点单", "h_pangdiang", StockEffect.ADJUSTMENT, true),
    PRICE_ADJUSTMENT(31, "00001", "调价单", "h_tiaojia", StockEffect.VALUATION, true),
    EXPENSE(52, "00001", "费用开支", "f_cost", StockEffect.NONE, true),
    OTHER_INCOME(53, "00001", "其他收入", "f_otherin", StockEffect.NONE, true),
    PAYABLE(61, "00001", "应付款单", "A_Pay", StockEffect.NONE, true),
    RECEIVABLE(62, "00001", "应收款单", "A_Charge", StockEffect.NONE, true),
    SETTLEMENT(63, "00001", "往来帐核销", "a_contacts", StockEffect.NONE, true),
    BANK_CASH(86, "00001", "银行存取款", "f_bankcash", StockEffect.NONE, true),
    LOAN(96, "00001", "资金拆借", "f_Loan", StockEffect.NONE, true);

    /** 旧库 `billtype` 值。 */
    private final int legacyId;
    /** 旧库 `code` 值（观察值均为 00001，保留以便迁移核对）。 */
    private final String legacyCode;
    private final String displayName;
    private final String legacyTable;
    private final StockEffect stockEffect;
    private final boolean businessDocument;

    TradeDocumentType(int legacyId, String legacyCode, String displayName, String legacyTable,
                      StockEffect stockEffect, boolean businessDocument) {
        this.legacyId = legacyId;
        this.legacyCode = legacyCode;
        this.displayName = displayName;
        this.legacyTable = legacyTable;
        this.stockEffect = stockEffect;
        this.businessDocument = businessDocument;
    }

    public int legacyId() {
        return legacyId;
    }

    public String legacyCode() {
        return legacyCode;
    }

    public String displayName() {
        return displayName;
    }

    public String legacyTable() {
        return legacyTable;
    }

    public StockEffect stockEffect() {
        return stockEffect;
    }

    /**
     * 是否为真实业务单据。`期初余额` 是建账伪类型，不生成普通单据。
     */
    public boolean businessDocument() {
        return businessDocument;
    }

    public static Optional<TradeDocumentType> findByLegacyId(int legacyId) {
        return Arrays.stream(values()).filter(type -> type.legacyId == legacyId).findFirst();
    }

    public static List<TradeDocumentType> businessTypes() {
        return Arrays.stream(values()).filter(TradeDocumentType::businessDocument).toList();
    }

    /** 单据编号前缀（旧系统 head 字段）。 */
    public String numberPrefix() {
        return switch (this) {
            case OPENING_BALANCE -> "OB";
            case PURCHASE -> "PK";
            case SALE -> "SS";
            case OTHER_RECEIPT -> "OI";
            case OTHER_ISSUE -> "OO";
            case MATERIAL_ISSUE -> "DR";
            case TRANSFER -> "AL";
            case DAMAGE -> "AR";
            case STOCKTAKE -> "BA";
            case PRICE_ADJUSTMENT -> "AD";
            case EXPENSE -> "FC";
            case OTHER_INCOME -> "BI";
            case PAYABLE -> "AP";
            case RECEIVABLE -> "AC";
            case SETTLEMENT -> "AT";
            case BANK_CASH -> "BM";
            case LOAN -> "LO";
        };
    }

    /** 该单据属于哪个商贸权限模块。 */
    public TradeModule module() {
        return switch (this) {
            case OPENING_BALANCE -> TradeModule.SYSTEM;
            case PURCHASE -> TradeModule.PURCHASE;
            case SALE -> TradeModule.SALES;
            case OTHER_RECEIPT, OTHER_ISSUE, MATERIAL_ISSUE, TRANSFER, DAMAGE,
                    STOCKTAKE, PRICE_ADJUSTMENT -> TradeModule.INVENTORY;
            case EXPENSE, OTHER_INCOME -> TradeModule.EXPENSE_INCOME;
            case PAYABLE, RECEIVABLE, SETTLEMENT -> TradeModule.RECEIVABLE_PAYABLE;
            case BANK_CASH, LOAN -> TradeModule.FUND;
        };
    }

    /** 旧系统库存/金额影响方向；不代表新系统已实现。 */
    public enum StockEffect {
        NONE,
        INBOUND,
        OUTBOUND,
        TRANSFER,
        ADJUSTMENT,
        VALUATION
    }
}
