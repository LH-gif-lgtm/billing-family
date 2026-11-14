package com.billing.trade.service;

import com.billing.infra.BusinessException;
import com.billing.trade.repository.TradeVoucherRepository;
import com.billing.trade.security.InventoryAction;
import com.billing.trade.security.TradeAccessDeniedException;
import com.billing.trade.security.TradeAuthorizationService;
import com.billing.trade.security.TradeModule;
import com.billing.trade.security.TradeOperation;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Objects;

/**
 * D-08=A / D-09=A / D-10=A 正式侧落地：毛利与库存周转。
 *
 * <p>口径与 p5-modern `ApprovedFinancePolicy.grossProfit` / `inventoryTurnover`
 * 一致，由共享金向量测试对账：
 * <ul>
 *   <li>D-08=A：销售成本 = 5001 科目期间净额（借−贷）——退货在退货过账期自动
 *       以贷方负向恢复，与"成本按过账期、退货按退货过账期负向恢复"一致；</li>
 *   <li>D-09=A：净销售 = 4001 期间净贷方（不含税、扣退货记 4101，折扣已在
 *       单据层净额化）；毛利 = 净销售 − 退货（4101）− 销售成本；配送运费与
 *       采购运费在 TEST_CHART_V1 无对应科目，披露为 0 并注明；</li>
 *   <li>D-10=A：平均库存 =（期初 + 期末）/2，期间显式必填，无默认期间；
 *       周转率 = 销售成本 / 平均库存（scale 4），周转天数 = 期间天数 / 周转率
 *       （scale 2）；平均库存为 0 时「未定义」而非 0。</li>
 * </ul>
 *
 * <p>只读；RECEIVABLE_PAYABLE BROWSE 授权（与账龄/报表读取一致）。
 */
public final class TradeGrossProfitService {

    private final TradeVoucherRepository vouchers;
    private final TradeAuthorizationService authorization;
    private final TradeInventoryAccessService inventoryAccess;

    public TradeGrossProfitService(TradeVoucherRepository vouchers,
                                   TradeAuthorizationService authorization,
                                   TradeInventoryAccessService inventoryAccess) {
        this.vouchers = Objects.requireNonNull(vouchers);
        this.authorization = Objects.requireNonNull(authorization);
        this.inventoryAccess = inventoryAccess;
    }

    /**
     * 显式期间毛利/周转报表；期间无效拒绝，无默认期间（D-10=A）。
     *
     * <p>成本敏感：销售成本/毛利/周转全部依赖成本数据，必须同时具备
     * RECEIVABLE_PAYABLE BROWSE 与 COST 权限（含可见成本仓库），否则拒绝——
     * 无 COST 时不得经汇总/导出/打印泄漏成本，与现代
     * {@code grossProfit(..., hasCostPermission)} 语义一致。
     */
    public GrossProfitReport report(long operatorId, LocalDate from, LocalDate to) {
        Objects.requireNonNull(from, "期间起始日不能为空");
        Objects.requireNonNull(to, "期间截止日不能为空");
        if (to.isBefore(from)) {
            throw new BusinessException("期间无效：截止日早于起始日。");
        }
        authorization.require(operatorId, TradeModule.RECEIVABLE_PAYABLE, TradeOperation.BROWSE);
        requireCostAccess(operatorId);
        long netSales = -vouchers.accountNetWithinPeriod("4001", from, to);
        long returns = vouchers.accountNetWithinPeriod("4101", from, to);
        long salesCost = vouchers.accountNetWithinPeriod("5001", from, to);
        long inventoryOpening = vouchers.accountOpeningBalance("1201", from);
        long inventoryClosing = vouchers.accountSignedBalanceAsOf("1201", to);
        long grossProfit = netSales - returns - salesCost;
        int days = (int) ChronoUnit.DAYS.between(from, to) + 1;
        // 平均库存与周转率以元呈现（分 → 元），与 p5-modern FinanceMetrics 口径一致。
        BigDecimal average = BigDecimal.valueOf(inventoryOpening + inventoryClosing)
                .divide(BigDecimal.valueOf(200), 2, RoundingMode.HALF_UP);
        boolean defined = average.signum() > 0;
        BigDecimal cogsYuan = BigDecimal.valueOf(salesCost)
                .divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
        BigDecimal turnover = defined
                ? cogsYuan.divide(average, 4, RoundingMode.HALF_UP)
                : BigDecimal.ZERO;
        BigDecimal daysPerTurn = defined && turnover.signum() > 0
                ? BigDecimal.valueOf(days).divide(turnover, 2, RoundingMode.HALF_UP)
                : BigDecimal.ZERO;
        return new GrossProfitReport(from, to, days, netSales, returns, salesCost, grossProfit,
                inventoryOpening, inventoryClosing, average, turnover, daysPerTurn, defined,
                "D-08=A 成本按过账期，退货按退货过账期负向恢复；D-09=A 净销售不含税、扣退货"
                        + "（4101 单列），折扣已在单据层净额化；D-10=A 平均库存=(期初+期末)/2，"
                        + "期间显式；配送/采购运费在 TEST_CHART_V1 无对应科目，披露为 0。");
    }

    /** 无 COST 权限（或无可见成本仓库）时拒绝：不得经汇总推断成本。 */
    private void requireCostAccess(long operatorId) {
        if (inventoryAccess == null) {
            throw new TradeAccessDeniedException("库存成本需要有效的家庭登录会话。");
        }
        if (!inventoryAccess.can(operatorId, InventoryAction.COST)
                || inventoryAccess.visibleWarehouseIds(operatorId, InventoryAction.COST)
                        .isEmpty()) {
            throw new TradeAccessDeniedException("无 COST 权限，禁止读取销售成本、毛利与库存周转。");
        }
    }

    /** 期间毛利/周转报表记录（金额为分；平均库存/周转率/周转天数以元为基数）。 */
    public record GrossProfitReport(LocalDate from, LocalDate to, int days,
                                    long netSalesMinor, long returnsMinor, long salesCostMinor,
                                    long grossProfitMinor, long inventoryOpeningMinor,
                                    long inventoryClosingMinor, BigDecimal averageInventory,
                                    BigDecimal turnover, BigDecimal daysPerTurn,
                                    boolean turnoverDefined, String policyNote) {
    }
}
