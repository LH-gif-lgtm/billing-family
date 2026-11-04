package com.billing.trade.security;

import java.util.Arrays;
import java.util.Optional;

/**
 * 旧权限表的 15 个模块分组（`o_PrivilType.privilid`）。
 *
 * <p>证据：148 条权限行按 privilid 分组。编号仅用于迁移映射；新系统按模块身份授权。
 * 报表模块拆成采购/销售/库存/应收应付/财务五组，保留旧系统的报表边界。
 */
public enum TradeModule {

    MASTER_DATA(2, "基础资料"),
    PURCHASE(4, "采购"),
    SALES(5, "销售"),
    INVENTORY(6, "库存"),
    FUND(7, "资金"),
    RECEIVABLE_PAYABLE(8, "应收应付"),
    EXPENSE_INCOME(9, "费用与其他收入"),
    ONLINE_ORDER(13, "网店/订单"),
    SYSTEM(14, "系统管理"),
    REPORT_PURCHASE(16, "采购报表"),
    REPORT_SALES(17, "销售报表"),
    REPORT_INVENTORY(18, "库存报表"),
    REPORT_RECEIVABLE_PAYABLE(19, "应收应付报表"),
    REPORT_FINANCE(20, "财务报表"),
    PRICING(103, "价格录入");

    private final int legacyPrivilId;
    private final String displayName;

    TradeModule(int legacyPrivilId, String displayName) {
        this.legacyPrivilId = legacyPrivilId;
        this.displayName = displayName;
    }

    public int legacyPrivilId() {
        return legacyPrivilId;
    }

    public String displayName() {
        return displayName;
    }

    public static Optional<TradeModule> findByLegacyPrivilId(int privilId) {
        return Arrays.stream(values())
                .filter(module -> module.legacyPrivilId == privilId)
                .findFirst();
    }
}
