package com.billing.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.integration.finance.OpeningBalancePlan;
import com.billing.integration.finance.OpeningBalancePlan.CashLine;
import com.billing.integration.finance.OpeningBalancePlan.InventoryLine;
import com.billing.integration.finance.OpeningBalancePlan.PayableLine;
import com.billing.integration.finance.OpeningBalancePlan.ReceivableLine;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

/** 期初建账隔离计划：只验证平衡/重复/负数/预览，不写数据库。 */
class OpeningBalancePlanTest {
    private static final LocalDate OPENING = LocalDate.of(2026, 1, 1);

    @Test
    void balancedPlanComputesAssetsLiabilitiesAndEquity() {
        var plan = OpeningBalancePlan.validate(OPENING,
                List.of(new CashLine("现金", new BigDecimal("1000.00"), "盘点表-现金")),
                List.of(new ReceivableLine("客户甲", new BigDecimal("500.00"),
                        LocalDate.of(2025, 12, 15), LocalDate.of(2026, 1, 15), "旧系统应收")),
                List.of(new PayableLine("供应商甲", new BigDecimal("300.00"), "旧系统应付")),
                List.of(new InventoryLine("SKU-1", "主仓", new BigDecimal("10"),
                        new BigDecimal("20.00"), "盘点表-库存")),
                new BigDecimal("1400.00"));
        assertEquals(0, new BigDecimal("1700.00").compareTo(plan.assets()));
        assertEquals(0, new BigDecimal("300.00").compareTo(plan.liabilities()));
        assertEquals(0, new BigDecimal("200.00").compareTo(plan.inventoryTotal()));
        assertEquals(0, new BigDecimal("1400.00").compareTo(plan.computedEquity()));
        assertTrue(plan.balanced());
        assertEquals(OpeningBalancePlan.Status.DRAFT_VALID, plan.status());
    }

    @Test
    void unbalancedPlanIsDraftUnbalancedNotWritten() {
        var plan = OpeningBalancePlan.validate(OPENING,
                List.of(new CashLine("现金", new BigDecimal("1000.00"), "盘点表")),
                List.of(), List.of(),
                List.of(new InventoryLine("SKU-1", "主仓", new BigDecimal("10"),
                        new BigDecimal("20.00"), "盘点表")),
                new BigDecimal("1100.00"));
        assertFalse(plan.balanced());
        assertEquals(OpeningBalancePlan.Status.DRAFT_UNBALANCED, plan.status());
        assertEquals(0, new BigDecimal("100.00").compareTo(plan.difference()));
        assertTrue(plan.note().contains("不平衡"));
    }

    @Test
    void duplicateKeysAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> OpeningBalancePlan.validate(OPENING,
                List.of(new CashLine("现金", new BigDecimal("1.00"), "S"),
                        new CashLine("现金", new BigDecimal("2.00"), "S")),
                List.of(), List.of(), List.of(), BigDecimal.ZERO));
        assertThrows(IllegalArgumentException.class, () -> OpeningBalancePlan.validate(OPENING,
                List.of(), List.of(), List.of(),
                List.of(new InventoryLine("SKU-1", "主仓", BigDecimal.ONE, BigDecimal.ONE, "S"),
                        new InventoryLine("SKU-1", "主仓", BigDecimal.ONE, BigDecimal.ONE, "S")),
                BigDecimal.ZERO));
        assertThrows(IllegalArgumentException.class, () -> OpeningBalancePlan.validate(OPENING,
                List.of(), List.of(),
                List.of(new PayableLine("供应商甲", BigDecimal.ONE, "S"),
                        new PayableLine("供应商甲", BigDecimal.ONE, "S")),
                List.of(), BigDecimal.ZERO));
    }

    @Test
    void multiplePayablesForSamePartyAreAllowed() {
        var plan = OpeningBalancePlan.validate(OPENING,
                List.of(new CashLine("现金", new BigDecimal("500.00"), "S")),
                List.of(),
                List.of(new PayableLine("供应商甲", new BigDecimal("100.00"), "发票-1"),
                        new PayableLine("供应商甲", new BigDecimal("200.00"), "发票-2")),
                List.of(), new BigDecimal("200.00"));
        assertTrue(plan.balanced());
        assertEquals(0, new BigDecimal("300.00").compareTo(plan.liabilities()));
    }

    @Test
    void negativeAmountsAndBadDatesAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> new CashLine("现金", new BigDecimal("-1"), "S"));
        assertThrows(IllegalArgumentException.class, () -> new InventoryLine("SKU", "主仓",
                BigDecimal.ZERO, BigDecimal.ONE, "S"));
        assertThrows(IllegalArgumentException.class, () -> OpeningBalancePlan.validate(OPENING,
                List.of(), List.of(new ReceivableLine("客户甲", BigDecimal.ONE,
                        OPENING.plusDays(1), null, "S")),
                List.of(), List.of(), BigDecimal.ZERO));
    }

    @Test
    void inventoryValueUsesHalfUpScale() {
        var line = new InventoryLine("SKU-1", "主仓", new BigDecimal("3"),
                new BigDecimal("12.345"), "盘点表");
        assertEquals(0, new BigDecimal("37.04").compareTo(line.value()));
    }

    @Test
    void previewShowsTotalsAndDoesNotWrite() {
        var plan = OpeningBalancePlan.validate(OPENING,
                List.of(new CashLine("现金", new BigDecimal("100.00"), "S")),
                List.of(), List.of(),
                List.of(new InventoryLine("SKU-1", "主仓", BigDecimal.ONE, new BigDecimal("20.00"), "S")),
                new BigDecimal("120.00"));
        String preview = OpeningBalancePlan.renderPreview(plan);
        assertTrue(preview.contains("期初建账计划（草稿，不写数据库）"));
        assertTrue(preview.contains("资产合计=120.00"));
        assertTrue(preview.contains("状态=DRAFT_VALID"));
        assertTrue(preview.contains("库存行：SKU-1@主仓"));
    }
}
