package com.billing.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.db.DbException;
import com.billing.domain.ActiveStatus;
import com.billing.domain.Budget;
import com.billing.domain.BudgetLevel;
import com.billing.domain.BudgetPeriod;
import com.billing.domain.BudgetUsage;
import com.billing.domain.Money;
import com.billing.infra.BusinessException;
import com.billing.infra.ValidationException;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 预算业务测试（TEST_PLAN §5.3 的 T-Bud-01 ~ T-Bud-05）。
 *
 * <p>预算最容易出的两类问题都在这里守着：
 * <ol>
 *   <li><b>口径错</b>：把转账、余额调整或已作废的账单算进已用额（T-Bud-03）——
 *       用户看到"预算超了"却找不到是哪笔花掉的；</li>
 *   <li><b>边界错</b>：80% / 100% / 120% 的判定差一点点（T-Bud-04）——
 *       恰好花到 80% 却不提醒，用户会认为提醒功能坏了。</li>
 * </ol>
 */
class BudgetServiceTest extends ServiceTestBase {

    private static final String SEPTEMBER = "2026-09";

    // ================= T-Bud-01：同一周期同一分类只有一条 =================

    @Test
    @DisplayName("T-Bud-01（BR-702）：同月同分类重复设置是「更新」而不是报唯一索引错误")
    void repeatedSaveUpdatesInsteadOfFailing() {
        budgetService.save(adminActor(), BudgetPeriod.MONTH, SEPTEMBER, foodParentId, Money.parse("1000"),
                80, 100, 120, null);
        BudgetUsage usage = budgetService.save(adminActor(), BudgetPeriod.MONTH, SEPTEMBER, foodParentId,
                Money.parse("1200"), 85, 105, 125, "调整后的餐饮预算");

        assertEquals(1, budgets.count(), "同一周期同一分类只能有一条预算");
        assertEquals(Money.parse("1200"), usage.budget().amount());
        assertEquals(85, usage.budget().warnPercent());
        assertEquals("调整后的餐饮预算", usage.budget().remark());

        // 总预算同理：两条总预算必须被拦在数据库这一层（NULL 互不相等的经典陷阱）
        budgetService.save(adminActor(), BudgetPeriod.MONTH, SEPTEMBER, null, Money.parse("5000"), 80, 100, 120, null);
        budgetService.save(adminActor(), BudgetPeriod.MONTH, SEPTEMBER, null, Money.parse("6000"), 80, 100, 120, null);
        assertEquals(2, budgets.count(), "一条分类预算 + 一条总预算");

        // 数据库的唯一索引仍然是最后一道防线（绕过服务层直接写就会撞上）
        DbException failure = assertThrows(DbException.class, () -> budgets.insert(
                Budget.create(BudgetPeriod.MONTH, SEPTEMBER, null, Money.parse("7000"), null)));
        assertTrue(failure.getMessage().contains("已经有预算"),
                "错误信息应当说人话，而不是一段数据库约束语句：" + failure.getMessage());
    }

    // ================= T-Bud-02：一级分类预算含子分类 =================

    @Test
    @DisplayName("T-Bud-02（BR-703/509）：一级分类预算包含其全部子分类支出")
    void parentBudgetIncludesChildren() {
        budgetService.save(adminActor(), BudgetPeriod.MONTH, SEPTEMBER, foodParentId, Money.parse("1000"),
                80, 100, 120, null);

        spend("100", foodCategoryId, "买菜");
        spend("200", lunchCategoryId, "午餐");

        BudgetUsage usage = single();
        assertEquals(Money.parse("300"), usage.used(), "餐饮预算应含买菜 100 + 午餐 200");
        assertEquals("餐饮", usage.categoryPath());
    }

    // ================= T-Bud-03：口径 =================

    @Test
    @DisplayName("T-Bud-03（BR-704/INV-5）：转账、余额调整、已作废账单都不影响预算已用额")
    void transferAdjustmentAndVoidedDoNotCount() {
        budgetService.save(adminActor(), BudgetPeriod.MONTH, SEPTEMBER, null, Money.parse("1000"), 80, 100, 120, null);
        SaveOutcome expense = transactionService.create(adminActor(), TransactionCommand
                .expense(Money.parse("300"), cashAccountId, foodCategoryId, at("2026-09-10"))
                .withRemark("买菜").confirmedByUser());
        assertEquals(Money.parse("300"), single().used());

        // 转账：不是收支，不能进预算
        transactionService.create(adminActor(), TransactionCommand
                .transfer(Money.parse("500"), bankAccountId, cashAccountId, at("2026-09-11"))
                .confirmedByUser());
        assertEquals(Money.parse("300"), single().used(), "转账不影响预算");

        // 余额调整：走系统分类「余额调整」，带 exclude_from_stats=1
        transactionService.adjustBalance(adminActor(), cashAccountId, Money.parse("-2000"), "对账");
        assertEquals(Money.parse("300"), single().used(), "余额调整不影响预算");

        // 作废：原本那笔 300 元不再计入
        transactionService.voidTxn(adminActor(), expense.txnId(), "记错了");
        assertEquals(Money.ZERO, single().used(), "作废的账单不计入预算");
    }

    // ================= T-Bud-04：三档阈值边界 =================

    @Test
    @DisplayName("T-Bud-04（BR-705）：79.99% 正常、80% 提醒、100% 超支、120% 严重超支")
    void thresholdsAtExactBoundaries() {
        budgetService.save(adminActor(), BudgetPeriod.MONTH, SEPTEMBER, null, Money.parse("1000"), 80, 100, 120, null);

        spend("799.99", foodCategoryId, "接近但没到");
        assertEquals(BudgetLevel.NORMAL, single().level(), "79.99% 不应提醒");
        assertEquals(79, single().ratioPercent());

        spend("0.01", foodCategoryId, "刚好到 80%");
        assertEquals(BudgetLevel.WARN, single().level(), "恰好 80% 必须提醒");
        assertEquals(80, single().ratioPercent());

        spend("200", foodCategoryId, "到 100%");
        assertEquals(BudgetLevel.ALERT, single().level(), "恰好 100% 是已超支");

        spend("200", foodCategoryId, "到 120%");
        assertEquals(BudgetLevel.SEVERE, single().level(), "恰好 120% 是严重超支");
        assertEquals("已超支 " + Money.parse("200").format(), single().remainingText(),
                "超支时文案要说「已超支 ¥X」而不是负号（BR-707）");
    }

    // ================= T-Bud-05：按账单时间归属周期 =================

    @Test
    @DisplayName("T-Bud-05（BR-709）：补记上个月的账单影响上个月预算，不影响本月")
    void usageFollowsTxnTimeNotEntryTime() {
        budgetService.save(adminActor(), BudgetPeriod.MONTH, "2026-08", null, Money.parse("1000"), 80, 100, 120, null);
        budgetService.save(adminActor(), BudgetPeriod.MONTH, SEPTEMBER, null, Money.parse("1000"), 80, 100, 120, null);

        // 今天才补记一笔 8 月 15 日的账
        spend("400", foodCategoryId, "补记上个月", at("2026-08-15"));

        assertEquals(Money.parse("400"), totalUsed("2026-08"), "补记应影响 8 月");
        assertEquals(Money.ZERO, totalUsed(SEPTEMBER), "不应影响 9 月");
    }

    // ================= 追加：其余规则 =================

    @Test
    @DisplayName("BR-710：没设预算时明确说「未设置预算」，而不是显示 0%")
    void noBudgetSaysSoInsteadOfZero() {
        assertEquals(SEPTEMBER + " 未设置预算", budgetService.summary(BudgetPeriod.MONTH, SEPTEMBER));
        assertTrue(budgetService.list(BudgetPeriod.MONTH, SEPTEMBER).isEmpty());

        budgetService.save(adminActor(), BudgetPeriod.MONTH, SEPTEMBER, null, Money.parse("1000"), 80, 100, 120, null);
        assertTrue(budgetService.summary(BudgetPeriod.MONTH, SEPTEMBER).contains("1 项预算"));
    }

    @Test
    @DisplayName("BR-708：复制上期预算是用户主动操作，已存在的分类不会被覆盖")
    void copyFromPreviousPeriod() {
        budgetService.save(adminActor(), BudgetPeriod.MONTH, "2026-08", null, Money.parse("3000"), 80, 100, 120, null);
        budgetService.save(adminActor(), BudgetPeriod.MONTH, "2026-08", foodParentId, Money.parse("1000"),
                80, 100, 120, "餐饮");
        budgetService.save(adminActor(), BudgetPeriod.MONTH, SEPTEMBER, foodParentId, Money.parse("1500"),
                80, 100, 120, "本月已单独调整过");

        int copied = budgetService.copyFromPreviousPeriod(adminActor(), BudgetPeriod.MONTH, SEPTEMBER);

        assertEquals(1, copied, "只复制本月没有的那一条（总预算）");
        List<BudgetUsage> usages = budgetService.list(BudgetPeriod.MONTH, SEPTEMBER);
        assertEquals(2, usages.size());
        assertEquals(Money.parse("1500"), usageOf(usages, foodParentId).budget().amount(),
                "本月已设过的分类预算不能被上月数值覆盖");
        assertEquals(Money.parse("3000"), usageOf(usages, null).budget().amount());

        assertEquals(0, budgetService.copyFromPreviousPeriod(adminActor(), BudgetPeriod.MONTH, SEPTEMBER),
                "再复制一次不会重复创建");
    }

    @Test
    @DisplayName("BR-701/校验：预算只能设在支出分类上，提醒线必须依次增大")
    void validationRules() {
        // 收入分类不能设预算（统计口径只算支出，设了永远是 0%）
        ValidationException wrongType = assertThrows(ValidationException.class,
                () -> budgetService.save(adminActor(), BudgetPeriod.MONTH, SEPTEMBER, salaryCategoryId,
                        Money.parse("1000"), 80, 100, 120, null));
        assertTrue(wrongType.getMessage().contains("收入分类"), wrongType.getMessage());

        // 阈值必须递增
        ValidationException badThresholds = assertThrows(ValidationException.class,
                () -> budgetService.save(adminActor(), BudgetPeriod.MONTH, SEPTEMBER, null, Money.parse("1000"),
                        100, 80, 120, null));
        assertTrue(badThresholds.getMessage().contains("依次增大"), badThresholds.getMessage());

        // 金额必须为正
        assertThrows(ValidationException.class, () -> budgetService.save(adminActor(), BudgetPeriod.MONTH,
                SEPTEMBER, null, Money.ZERO, 80, 100, 120, null));

        // 周期键格式
        assertThrows(ValidationException.class, () -> budgetService.save(adminActor(), BudgetPeriod.MONTH,
                "2026-13", null, Money.parse("1000"), 80, 100, 120, null));

        assertEquals(0, budgets.count(), "以上都不应当写入数据");
    }

    @Test
    @DisplayName("停用与删除：停用的预算不再显示进度条，删除后彻底消失")
    void deactivateAndDelete() {
        BudgetUsage usage = budgetService.save(adminActor(), BudgetPeriod.MONTH, SEPTEMBER, null,
                Money.parse("1000"), 80, 100, 120, null);

        budgetService.setStatus(adminActor(), usage.budget().id(), ActiveStatus.INACTIVE);
        assertEquals(0, budgetService.listActive(BudgetPeriod.MONTH, SEPTEMBER).size());
        assertEquals(1, budgetService.list(BudgetPeriod.MONTH, SEPTEMBER).size(), "停用不等于删除");

        budgetService.delete(adminActor(), usage.budget().id());
        assertEquals(0, budgets.count());
        BusinessException gone = assertThrows(BusinessException.class,
                () -> budgetService.require(usage.budget().id()));
        assertTrue(gone.getMessage().contains("找不到"), gone.getMessage());
    }

    @Test
    @DisplayName("年度预算按月归属：一次设一年，年内的月份都算在它里面")
    void yearlyBudgetUsesWholeYear() {
        budgetService.save(adminActor(), BudgetPeriod.YEAR, "2026", null, Money.parse("12000"), 80, 100, 120, null);

        spend("1000", foodCategoryId, "一月", at("2026-01-31"));
        spend("2000", foodCategoryId, "十二月", at("2026-12-31"));

        BudgetUsage usage = budgetService.list(BudgetPeriod.YEAR, "2026").get(0);
        assertEquals(Money.parse("3000"), usage.used(), "年度预算应包含全年");
        assertEquals(Money.parse("9000"), usage.remaining());
    }

    // ================= 夹具 =================

    private void spend(String amount, long categoryId, String remark) {
        spend(amount, categoryId, remark, at("2026-09-15"));
    }

    private void spend(String amount, long categoryId, String remark, LocalDateTime when) {
        transactionService.create(adminActor(), TransactionCommand.expense(Money.parse(amount), cashAccountId,
                categoryId, when).withRemark(remark).confirmedByUser());
    }

    private static LocalDateTime at(String date) {
        return LocalDateTime.parse(date + "T12:00:00");
    }

    private BudgetUsage single() {
        List<BudgetUsage> usages = budgetService.list(BudgetPeriod.MONTH, SEPTEMBER);
        assertEquals(1, usages.size(), "本用例只应有一条预算");
        return usages.get(0);
    }

    private Money totalUsed(String periodKey) {
        return usageOf(budgetService.list(BudgetPeriod.MONTH, periodKey), null).used();
    }

    private static BudgetUsage usageOf(List<BudgetUsage> usages, Long categoryId) {
        return usages.stream()
                .filter(usage -> java.util.Objects.equals(usage.budget().categoryId(), categoryId))
                .findFirst()
                .orElseThrow(() -> new AssertionError("找不到分类 " + categoryId + " 的预算"));
    }
}
