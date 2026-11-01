package com.billing.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.domain.DataVisibility;
import com.billing.domain.Money;
import com.billing.report.ComparisonMode;
import com.billing.report.ReportPeriod;
import com.billing.ui.viewmodel.ReportCenterViewModel;
import java.time.LocalDateTime;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** H4：报表缓存键必须包含身份/权限与数据版本，且页签级结果可安全复用。 */
class ReportCenterViewModelCacheTest extends ServiceTestBase {

    @Test
    @DisplayName("H4-01：同一 actor/范围重复读取命中缓存；数据变化后分析版本使缓存失效")
    void cacheIsScopedToActorAndDataRevision() {
        createExpense("100.00");
        ReportCenterViewModel model = new ReportCenterViewModel(reportQueryService);

        var first = model.loadSummary(adminActor(), ReportPeriod.THIS_MONTH, null,
                ComparisonMode.NONE, 10);
        assertEquals(Money.parse("100.00"), first.data().totals().expense());
        assertEquals(1, model.cachedEntryCount());

        var second = model.loadSummary(adminActor(), ReportPeriod.THIS_MONTH, null,
                ComparisonMode.NONE, 10);
        assertEquals(first.data().totals().expense(), second.data().totals().expense());
        assertEquals(1, model.cachedEntryCount(), "相同键不应重复写入缓存");

        createExpense("50.00");
        var afterChange = model.loadSummary(adminActor(), ReportPeriod.THIS_MONTH, null,
                ComparisonMode.NONE, 10);
        assertEquals(Money.parse("150.00"), afterChange.data().totals().expense(),
                "数据变化后不能返回旧缓存");
        assertEquals(2, model.cachedEntryCount(), "分析版本变化应产生新键");
    }

    @Test
    @DisplayName("H4-02：页签级缓存区分成员/成员×分类，按需装载不串结果")
    void sectionCachesDoNotCollide() {
        createExpense("20.00");
        ReportCenterViewModel model = new ReportCenterViewModel(reportQueryService);

        assertTrue(model.loadMembers(adminActor(), ReportPeriod.THIS_MONTH, null,
                ComparisonMode.NONE, 10).data().rows().size() >= 1);
        assertTrue(model.loadMemberCategories(adminActor(), ReportPeriod.THIS_MONTH, null,
                ComparisonMode.NONE, 10).data().rows().size() >= 1);
        assertEquals(2, model.cachedEntryCount());
        // 再读一次两个页签都应命中各自缓存，而不是返回另一个类型。
        assertEquals(1, model.loadMembers(adminActor(), ReportPeriod.THIS_MONTH, null,
                ComparisonMode.NONE, 10).data().rows().size());
        assertEquals(1, model.loadMemberCategories(adminActor(), ReportPeriod.THIS_MONTH, null,
                ComparisonMode.NONE, 10).data().rows().size());
        assertEquals(2, model.cachedEntryCount());
    }

    private void createExpense(String amount) {
        familyFinanceService.createTransaction(adminActor(), TransactionCommand.expense(
                        Money.parse(amount), cashAccountId, foodCategoryId,
                        LocalDateTime.of(2026, 9, 10, 12, 0)).confirmedByUser(),
                DataVisibility.PRIVATE);
    }
}
