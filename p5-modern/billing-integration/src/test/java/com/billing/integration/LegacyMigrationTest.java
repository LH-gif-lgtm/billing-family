package com.billing.integration;

import static org.junit.jupiter.api.Assertions.*;

import com.billing.integration.migration.LegacyMigration;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

/** R12-06 迁移引擎：映射、异常隔离、幂等、回滚、对账（合成源；真实 MDB 未验证）。 */
class LegacyMigrationTest {
    private static LegacyMigration.Source clean() {
        return new LegacyMigration.Source(
                List.of(new LegacyMigration.Sku("S1", "周转箱", "件", "10.00", "15.00"),
                        new LegacyMigration.Sku("S2", "标签纸", "卷", "3.50", "5.00")),
                List.of(new LegacyMigration.Party("P1", "客户甲", "CUSTOMER"),
                        new LegacyMigration.Party("P2", "供应商乙", "SUPPLIER")),
                List.of(new LegacyMigration.StockRow("S1", "A", 10, "10.00"),
                        new LegacyMigration.StockRow("S2", "B", 5, "3.50")),
                List.of(new LegacyMigration.OpenItem("AR-1", "P1", true, "100.00", "60.00", "2026-10-01")),
                List.of(new LegacyMigration.Voucher("V1", "2026-11-01", "100.00", "100.00")));
    }

    @Test void cleanSourceMapsAndCommitsIdempotently() {
        var plan = LegacyMigration.plan(clean());
        assertTrue(plan.clean(), plan.issues().toString());
        var store = new LegacyMigration.TargetStore();
        var target = LegacyMigration.apply(plan, store, false);
        assertEquals(2, target.skus().size());
        assertEquals(1, target.vouchers().size());
        assertTrue(LegacyMigration.reconcile(clean(), target).balanced());
        LegacyMigration.apply(plan, store, false);
        assertEquals(2, store.current().skus().size(), "重复执行不得重复导入");
    }

    @Test void dirtyRowsAreIsolatedWithTypedIssues() {
        var source = new LegacyMigration.Source(
                List.of(new LegacyMigration.Sku("S1", "同码", "件", "10", "15"),
                        new LegacyMigration.Sku("S1", "重复", "件", "10", "15"),
                        new LegacyMigration.Sku("S3", "坏金额", "件", "abc", "15")),
                List.of(new LegacyMigration.Party("P1", "客户", "CUSTOMER")),
                List.of(new LegacyMigration.StockRow("S1", "A", -1, "10"),
                        new LegacyMigration.StockRow("S9", "A", 5, "10"),
                        new LegacyMigration.StockRow("S1", "Z", 5, "10")),
                List.of(new LegacyMigration.OpenItem("AR-X", "P9", true, "10", "5", "2026-10-01"),
                        new LegacyMigration.OpenItem("AR-Y", "P1", true, "10", "5", "2026-13-40")),
                List.of(new LegacyMigration.Voucher("V1", "2026-11-01", "100", "90")));
        var plan = LegacyMigration.plan(source);
        var types = plan.issues().stream().map(LegacyMigration.Issue::type).toList();
        assertTrue(types.contains("DUPLICATE_OR_EMPTY_KEY"));
        assertTrue(types.contains("INVALID_MONEY"));
        assertTrue(types.contains("NEGATIVE_STOCK"));
        assertTrue(types.contains("ORPHAN_SKU"));
        assertTrue(types.contains("UNKNOWN_WAREHOUSE"));
        assertTrue(types.contains("ORPHAN_PARTY"));
        assertTrue(types.contains("INVALID_DATE"));
        assertTrue(types.contains("UNBALANCED"));
        assertEquals(1, plan.skus().size());
        assertEquals(0, plan.stocks().size());
        assertEquals(0, plan.vouchers().size());
        assertFalse(plan.clean());
    }

    @Test void midApplyFailureRollsBackAndCanRetry() {
        var plan = LegacyMigration.plan(clean());
        var store = new LegacyMigration.TargetStore();
        assertThrows(IllegalStateException.class, () -> LegacyMigration.apply(plan, store, true));
        assertTrue(store.current().skus().isEmpty(), "失败后不得残留部分数据");
        var target = LegacyMigration.apply(plan, store, false);
        assertEquals(2, target.skus().size(), "回滚后可安全重试");
    }

    @Test void moneyPrecisionAndOverflowAreHandled() {
        assertEquals(new BigDecimal("12.35"), LegacyMigration.money("12.345"));
        assertNull(LegacyMigration.money("100000000000000"));
        assertNull(LegacyMigration.money("not-money"));
        assertNull(LegacyMigration.date("2026-02-30"));
        assertEquals(java.time.LocalDate.of(2026, 11, 12), LegacyMigration.date("2026-11-12"));
    }

    @Test void sameCountsButDifferentContentAreNotTreatedAsApplied() {
        var first = new LegacyMigration.Source(
                List.of(new LegacyMigration.Sku("S1", "甲商品", "件", "10.00", "15.00")),
                List.of(new LegacyMigration.Party("P1", "客户甲", "CUSTOMER")),
                List.of(new LegacyMigration.StockRow("S1", "A", 1, "10.00")),
                List.of(new LegacyMigration.OpenItem("AR-1", "P1", true, "10.00", "5.00", "2026-10-01")),
                List.of(new LegacyMigration.Voucher("V1", "2026-11-01", "10.00", "10.00")));
        var second = new LegacyMigration.Source(
                List.of(new LegacyMigration.Sku("S1", "乙商品", "件", "10.00", "15.00")),
                List.of(new LegacyMigration.Party("P1", "客户甲", "CUSTOMER")),
                List.of(new LegacyMigration.StockRow("S1", "A", 1, "10.00")),
                List.of(new LegacyMigration.OpenItem("AR-1", "P1", true, "10.00", "5.00", "2026-10-01")),
                List.of(new LegacyMigration.Voucher("V1", "2026-11-01", "10.00", "10.00")));
        var firstPlan = LegacyMigration.plan(first);
        var secondPlan = LegacyMigration.plan(second);
        assertNotEquals(firstPlan.checksum(), secondPlan.checksum(), "同数量不同内容必须不同指纹");
        var store = new LegacyMigration.TargetStore();
        LegacyMigration.apply(firstPlan, store, false);
        var target = LegacyMigration.apply(secondPlan, store, false);
        assertEquals(2, target.skus().size(), "不同内容不得被幂等判断跳过");
    }

    @Test void rollbackKeepsPriorIdempotencyMarkers() {
        var first = LegacyMigration.plan(clean());
        var secondSource = new LegacyMigration.Source(
                List.of(new LegacyMigration.Sku("S3", "胶带", "卷", "2.00", "4.00")),
                List.of(), List.of(), List.of(), List.of());
        var second = LegacyMigration.plan(secondSource);
        var store = new LegacyMigration.TargetStore();
        LegacyMigration.apply(first, store, false);
        assertThrows(IllegalStateException.class, () -> LegacyMigration.apply(second, store, true));
        var afterRollback = LegacyMigration.apply(first, store, false);
        assertEquals(2, afterRollback.skus().size(), "回滚后重放已提交计划不得重复导入");
        assertFalse(store.applied(second.checksum()), "失败计划不得留下已提交标记");
    }

    @Test void duplicateStockAndVoucherKeysAreIsolatedWithoutGuessing() {
        var base = clean();
        var source = new LegacyMigration.Source(
                base.skus(),
                base.parties(),
                List.of(new LegacyMigration.StockRow("S1", "A", 10, "10.00"),
                        new LegacyMigration.StockRow("S2", "B", 5, "3.50"),
                        new LegacyMigration.StockRow("S1", "A", 3, "10.00")),
                base.openItems(),
                List.of(new LegacyMigration.Voucher("V1", "2026-11-01", "100.00", "100.00"),
                        new LegacyMigration.Voucher("V1", "2026-11-02", "50.00", "50.00")));
        var plan = LegacyMigration.plan(source);
        var types = plan.issues().stream().map(LegacyMigration.Issue::type).toList();
        assertTrue(types.contains("DUPLICATE_STOCK_KEY"));
        assertTrue(types.contains("DUPLICATE_VOUCHER_NUMBER"));
        assertEquals(2, plan.stocks().size(), "重复库存行不得被合并或重复导入");
        assertEquals(1, plan.vouchers().size());
    }

    @Test void whitespaceAroundCodesIsNormalizedBeforeLookup() {
        var source = new LegacyMigration.Source(
                List.of(new LegacyMigration.Sku(" S1 ", "商品", "件", "10.00", "15.00")),
                List.of(new LegacyMigration.Party(" P1 ", "客户", "CUSTOMER")),
                List.of(new LegacyMigration.StockRow(" S1 ", " A ", 3, "10.00")),
                List.of(new LegacyMigration.OpenItem(" AR-1 ", " P1 ", true, "10.00", "5.00", "2026-10-01")),
                List.of(new LegacyMigration.Voucher(" V1 ", "2026-11-01", "10.00", "10.00")));
        var plan = LegacyMigration.plan(source);
        assertTrue(plan.clean(), plan.issues().toString());
        assertEquals("S1", plan.skus().getFirst().code());
        assertEquals("S1", plan.stocks().getFirst().skuCode());
        assertEquals("P1", plan.openItems().getFirst().partyCode());
        assertEquals("V1", plan.vouchers().getFirst().number());
    }

    @Test void reconciliationReportsDifferencesWithoutAutoBalancing() {
        var plan = LegacyMigration.plan(clean());
        var store = new LegacyMigration.TargetStore();
        LegacyMigration.apply(plan, store, false);
        var tampered = new LegacyMigration.Target(store.current().skus(), store.current().parties(),
                List.of(new LegacyMigration.StockRow("S1", "A", 8, "10.00")),
                store.current().openItems(), store.current().vouchers());
        var result = LegacyMigration.reconcile(clean(), tampered);
        assertFalse(result.balanced());
        assertTrue(result.differences().stream().anyMatch(d -> d.object().equals("stock")));
    }
}
