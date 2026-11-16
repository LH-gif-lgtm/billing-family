package com.billing.integration;

import static org.junit.jupiter.api.Assertions.*;

import com.billing.integration.contract.Contracts.PageRequest;
import com.billing.integration.synthetic.ReportWorkspace;
import com.billing.integration.synthetic.SyntheticAdapters;
import com.billing.integration.synthetic.SyntheticSessions;
import com.billing.integration.synthetic.SyntheticWorld;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

/** R12-01b：过滤/排序/分组小计/合计/分页/方案恢复与权限。 */
class ReportWorkspaceTest {
    private final SyntheticWorld world = new SyntheticWorld();
    private final SyntheticSessions.Store sessions = new SyntheticSessions.Store();
    private final SyntheticAdapters adapters = new SyntheticAdapters(world, sessions);
    private final ReportWorkspace workspace = new ReportWorkspace(adapters.new ReportAdapter());

    private void login(String name) {
        sessions.switchTo(SyntheticSessions.identities().stream()
                .filter(identity -> identity.displayName().equals(name)).findFirst().orElseThrow());
    }

    private static ReportWorkspace.Plan plan(String reportId, List<String> fields, String sort,
                                              String group, boolean subtotal, boolean total) {
        return new ReportWorkspace.Plan(reportId, fields, List.of(), false, sort, false, group,
                subtotal, total, 2);
    }

    @Test void groupingSubtotalAndGrandTotalAreConsistentAcrossPages() {
        login("管理员");
        var preview = workspace.preview(plan("sales-orders",
                List.of("单号", "仓库", "金额"), "金额", "仓库", true, true), 0);
        assertTrue(preview.pages() > 1);
        var sum = preview.groups().stream().map(ReportWorkspace.Group::subtotal)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        assertEquals(0, sum.compareTo(preview.grandTotal()));
        var second = workspace.preview(plan("sales-orders",
                List.of("单号", "仓库", "金额"), "金额", "仓库", true, true), 1);
        assertEquals(0, preview.grandTotal().compareTo(second.grandTotal()),
                "翻页不得改变全表合计");
        assertNotEquals(preview.pageRows(), second.pageRows());
    }

    @Test void filtersAndSortApplyBeforeAggregation() {
        login("管理员");
        var filtered = new ReportWorkspace.Plan("sales-orders", List.of("单号", "金额"), List.of(),
                false, "金额", false, "", true, true, 50);
        var all = workspace.preview(filtered, 0);
        var condition = new ReportWorkspace.Plan("sales-orders", List.of("单号", "金额"),
                List.of(new ReportWorkspace.Condition("金额", "大于", "1000")), false,
                "金额", false, "", true, true, 50);
        var limited = workspace.preview(condition, 0);
        assertTrue(limited.matchedRows() < all.matchedRows());
        var values = limited.pageRows().stream().map(row -> new BigDecimal(row.get(1))).toList();
        assertTrue(values.stream().allMatch(value -> value.compareTo(BigDecimal.valueOf(1000)) > 0));
    }

    @Test void schemeLifecycleAndRestorePreservePlan() {
        login("管理员");
        var testPlan = plan("inventory-flow", List.of("商品编号", "仓库", "期末结存"), "期末结存",
                "仓库", true, true);
        var saved = workspace.save("库存月报", testPlan, null);
        assertEquals(1, workspace.schemes().size());
        var renamed = workspace.rename(saved.id(), "库存月报 · 修订");
        assertEquals("库存月报 · 修订", renamed.name());
        assertEquals("inventory-flow", workspace.schemes().getFirst().plan().reportId());
        assertEquals(java.util.List.of("sku", "warehouse", "closing"),
                workspace.schemes().getFirst().plan().fields(), "方案必须保存稳定字段 ID");
        workspace.delete(saved.id());
        assertTrue(workspace.schemes().isEmpty());
    }

    @Test void restoreCannotBypassCostPermission() {
        login("管理员");
        var saved = workspace.save("成本方案", plan("inventory-valuation",
                List.of("商品编号", "单位成本"), "", "", false, true), null);
        login("无成本权限");
        assertEquals(com.billing.integration.contract.Contracts.ErrorCode.COST_DENIED,
                assertThrows(com.billing.integration.contract.Contracts.AccessDeniedException.class,
                        () -> workspace.preview(saved.plan(), 0)).code());
    }

    @Test void columnOrderAndWidthsAreStableAndBounded() {
        login("管理员");
        var plan = new ReportWorkspace.Plan("sales-orders", List.of("金额", "单号"),
                List.of(), false, "", false, "", false, false, 20,
                java.util.Map.of("金额", 200, "单号", 999));
        assertEquals(200, plan.width("金额"));
        assertEquals(480, plan.width("单号"));
        assertEquals(50, new ReportWorkspace.Plan("sales-orders", List.of("金额"),
                List.of(), false, "", false, "", false, false, 20,
                java.util.Map.of("金额", 10)).width("金额"));
        var preview = workspace.preview(plan, 0);
        assertEquals(List.of("金额", "单号"), preview.columns());
    }

    @Test void saveAsCreatesNewSchemeAndBlankRenameRejected() {
        login("管理员");
        var base = plan("inventory-flow", List.of("商品编号"), "", "", false, false);
        var first = workspace.save("方案甲", base, null);
        var second = workspace.save("方案乙", base, null);
        assertNotEquals(first.id(), second.id());
        assertThrows(IllegalArgumentException.class, () -> workspace.rename(first.id(), "  "));
    }

    @Test void legacyLabelsMigrateOnceAndUnknownFieldsRejected() {
        login("管理员");
        var legacy = new ReportWorkspace.Plan("sales-orders", List.of("单号", "金额"),
                List.of(), false, "", false, "", false, false, 20);
        var preview = workspace.preview(legacy, 0);
        assertEquals(List.of("单号", "金额"), preview.columns());
        assertTrue(preview.warnings().stream().anyMatch(w -> w.contains("旧名称")), preview.warnings().toString());
        var saved = workspace.save("迁移方案", legacy, null);
        assertEquals(List.of("number", "amount"), saved.plan().fields());
        assertThrows(IllegalArgumentException.class, () -> workspace.save("坏方案",
                new ReportWorkspace.Plan("sales-orders", List.of("不存在的字段"),
                        List.of(), false, "", false, "", false, false, 20), null));
    }

    @Test void nameConflictsAndMissingSchemesAreReported() {
        login("管理员");
        var base = plan("inventory-flow", List.of("商品编号"), "", "", false, false);
        var first = workspace.save("重复名", base, null);
        var second = workspace.save("另一个", base, null);
        assertThrows(IllegalArgumentException.class, () -> workspace.save("重复名", base, null));
        assertThrows(IllegalArgumentException.class, () -> workspace.rename(second.id(), "重复名"));
        assertThrows(IllegalArgumentException.class, () -> workspace.delete("RPT-999"));
        assertThrows(IllegalArgumentException.class, () -> workspace.save("不存在",
                base, "RPT-999"));
    }

    @Test void hiddenSortFieldIsIgnoredWithWarning() {
        login("管理员");
        var hidden = new ReportWorkspace.Plan("sales-orders", List.of("单号"), List.of(),
                false, "金额", false, "仓库", true, true, 20);
        var preview = workspace.preview(hidden, 0);
        assertTrue(preview.warnings().stream().anyMatch(w -> w.contains("排序字段未显示")));
        assertTrue(preview.warnings().stream().anyMatch(w -> w.contains("分组字段未显示")));
        assertEquals("全部记录", preview.groups().getFirst().key(), "隐藏分组字段时不得静默分组");
    }

    @Test void singleWarehouseGroupingNeverMixesWarehouses() {
        login("A 仓操作员");
        var preview = workspace.preview(plan("inventory-flow",
                List.of("商品编号", "仓库", "期末结存"), "", "仓库", true, true), 0);
        assertEquals(1, preview.groups().size());
        assertEquals("A · 星港主仓", preview.groups().getFirst().key());
        assertEquals(8, preview.matchedRows());
    }

    @Test void aggregationNeverIncludesUnauthorizedWarehouseRows() {
        login("管理员");
        var all = workspace.preview(plan("sales-orders", List.of("单号", "金额"),
                "", "", true, true), 0);
        login("A 仓操作员");
        var limited = workspace.preview(plan("sales-orders", List.of("单号", "金额"),
                "", "", true, true), 0);
        assertTrue(limited.matchedRows() < all.matchedRows(), "受限身份可见行数必须更少");
        assertTrue(limited.grandTotal().compareTo(all.grandTotal()) < 0,
                "合计不得先对全账本求和再隐藏无权限明细");
        assertEquals(0, limited.groups().getFirst().subtotal()
                .compareTo(limited.grandTotal()), "分组小计与全表合计必须同口径");
    }
}
