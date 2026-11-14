package com.billing.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.integration.finance.ApprovedFinancePolicy;
import com.billing.integration.finance.ApprovedFinancePolicy.ProfitResult;
import com.billing.integration.finance.ApprovedFinancePolicy.SalesComponents;
import com.billing.integration.finance.ApprovedFinancePolicy.TurnoverResult;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * D-08=A / D-09=A / D-10=A 金向量（与正式模块 TradeGrossProfitServiceTest 同一场景）。
 *
 * <p>正式模块与 p5-modern 无构建依赖，跨模块口径一致性以共享金向量证明：
 * 期初库存 1000.00 元；1 月销售 5×200=1000.00（成本 500.00）；2 月销售 3×200=600.00
 * （成本 300.00）。正式服务 GL 取数结果必须与已批政策原语逐项相等。
 */
class TradeProfitGoldenVectorTest {

    @Test
    @DisplayName("D-09=A 金向量：1 月净销售 1000/成本 500/毛利 500 与正式 GL 取数一致")
    void januaryProfitGoldenVector() {
        ProfitResult result = ApprovedFinancePolicy.grossProfit(
                List.of(new SalesComponents(new BigDecimal("1000.00"), BigDecimal.ZERO,
                        BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO)),
                new BigDecimal("500.00"));
        assertEquals(0, new BigDecimal("1000.00").compareTo(result.netSales()));
        assertEquals(0, new BigDecimal("500.00").compareTo(result.salesCost()));
        assertEquals(0, new BigDecimal("500.00").compareTo(result.grossProfit()));
        assertEquals(0, new BigDecimal("500.00").compareTo(result.operatingContribution()));
    }

    @Test
    @DisplayName("D-09=A 金向量：2 月净销售 600/成本 300/毛利 300 与正式 GL 取数一致")
    void februaryProfitGoldenVector() {
        ProfitResult result = ApprovedFinancePolicy.grossProfit(
                List.of(new SalesComponents(new BigDecimal("600.00"), BigDecimal.ZERO,
                        BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO)),
                new BigDecimal("300.00"));
        assertEquals(0, new BigDecimal("600.00").compareTo(result.netSales()));
        assertEquals(0, new BigDecimal("300.00").compareTo(result.grossProfit()));
    }

    @Test
    @DisplayName("D-10=A 金向量：1 月平均库存 750/周转 0.6667/46.50 天；2 月 350/0.8571")
    void turnoverGoldenVector() {
        TurnoverResult january = ApprovedFinancePolicy.inventoryTurnover(
                new BigDecimal("500.00"), new BigDecimal("1000.00"), new BigDecimal("500.00"),
                LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 31));
        assertTrue(january.defined());
        assertEquals(0, new BigDecimal("750.00").compareTo(january.averageInventory()));
        assertEquals(0, new BigDecimal("0.6667").compareTo(january.turnover()));
        assertEquals(0, new BigDecimal("46.50").compareTo(january.daysInPeriod()));

        TurnoverResult february = ApprovedFinancePolicy.inventoryTurnover(
                new BigDecimal("300.00"), new BigDecimal("500.00"), new BigDecimal("200.00"),
                LocalDate.of(2026, 2, 1), LocalDate.of(2026, 2, 28));
        assertTrue(february.defined());
        assertEquals(0, new BigDecimal("350.00").compareTo(february.averageInventory()));
        assertEquals(0, new BigDecimal("0.8571").compareTo(february.turnover()));
    }

    @Test
    @DisplayName("D-08=A 金向量：退货负向恢复后成本 400/毛利 400 与正式 GL 取数一致")
    void returnReversalGoldenVector() {
        // 1 月销售 1000.00，退货 200.00（净销售 800.00）；成本 500.00 − 100.00 = 400.00。
        ProfitResult result = ApprovedFinancePolicy.grossProfit(
                List.of(new SalesComponents(new BigDecimal("1000.00"), BigDecimal.ZERO,
                        new BigDecimal("200.00"), BigDecimal.ZERO, BigDecimal.ZERO)),
                new BigDecimal("400.00"));
        assertEquals(0, new BigDecimal("800.00").compareTo(result.netSales()));
        assertEquals(0, new BigDecimal("200.00").compareTo(result.returns()));
        assertEquals(0, new BigDecimal("400.00").compareTo(result.salesCost()));
        assertEquals(0, new BigDecimal("400.00").compareTo(result.grossProfit()));
    }
}
