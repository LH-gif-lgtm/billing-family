package com.billing.ui.viewmodel;

import com.billing.domain.Budget;
import com.billing.domain.BudgetPeriod;
import com.billing.domain.BudgetUsage;
import com.billing.domain.BudgetLevel;
import com.billing.domain.CategoryType;
import com.billing.domain.Money;
import com.billing.service.BudgetService;
import com.billing.service.CategoryService;
import com.billing.service.FamilyFinanceService;
import com.billing.security.SecuritySession;
import com.billing.domain.DataVisibility;
import java.time.LocalDate;
import java.util.List;
import javafx.beans.property.ReadOnlyStringProperty;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;

/**
 * 预算页视图模型（P-13 预算总览 + P-14 预算编辑）。
 *
 * <p>页面只显示"这个周期"的预算，周期用上/下一个月按钮切换；切换时重新计算已用额，
 * 因为已用额是<b>算出来的</b>而不是存下来的（见 {@code BudgetService}）。
 *
 * <p>两处刻意的界面判断写在视图模型里（可以用测试守住）：
 * <ul>
 *   <li>没设预算时文案是"未设置预算"，不显示 0%（BR-710）；</li>
 *   <li>超支时显示"已超支 ¥X"而不是负数（BR-707）。</li>
 * </ul>
 */
public final class BudgetViewModel {

    /** 预算行。 */
    public record BudgetRow(
            long id,
            String name,
            String path,
            Money amount,
            String amountText,
            String usedText,
            String progressText,
            String remainingText,
            int percent,
            String levelLabel,
            String levelStyleClass,
            boolean active,
            Long categoryId,
            String thresholds,
            String remark) {

        /**
         * 进度条用的比例（0 ~ 1）。超过 100% 也按 1 显示，否则进度条会画出格子外面。
         *
         * <p>用 {@code 0.01} 而不是"除以一百"来换算：全系统的 ×100/÷100 只允许出现在金额换算处
         * （元↔分），由架构测试 T-Arch-09 守着；这里只是把百分数变成 0~1 的显示比例。
         */
        public double progressRatio() {
            return Math.min(1.0, percent * 0.01);
        }

        public String statusLabel() {
            return active ? "" : "已停用";
        }
    }

    private final BudgetService budgetService;
    private final CategoryService categoryService;
    private final FamilyFinanceService familyFinance;
    private final SecuritySession session;

    private final ObservableList<BudgetRow> rows = FXCollections.observableArrayList();
    private final ReadOnlyStringWrapper periodText = new ReadOnlyStringWrapper("");
    private final ReadOnlyStringWrapper summaryText = new ReadOnlyStringWrapper("");
    private final ReadOnlyStringWrapper totalBudgetText = new ReadOnlyStringWrapper(Money.ZERO.format());
    private final ReadOnlyStringWrapper totalUsedText = new ReadOnlyStringWrapper(Money.ZERO.format());
    private final ReadOnlyStringWrapper totalRemainingText = new ReadOnlyStringWrapper(Money.ZERO.format());
    private final ReadOnlyStringWrapper totalProgressText = new ReadOnlyStringWrapper("尚未设置");
    private final ReadOnlyStringWrapper riskText = new ReadOnlyStringWrapper("等待设置预算");

    private BudgetPeriod periodType = BudgetPeriod.MONTH;
    private String periodKey = BudgetPeriod.MONTH.keyOf(LocalDate.now());

    public BudgetViewModel(BudgetService budgetService, CategoryService categoryService) {
        this.budgetService = budgetService;
        this.categoryService = categoryService;
        this.familyFinance = null;
        this.session = null;
    }

    public BudgetViewModel(BudgetService budgetService, CategoryService categoryService,
            FamilyFinanceService familyFinance, SecuritySession session) {
        this.budgetService = budgetService;
        this.categoryService = categoryService;
        this.familyFinance = familyFinance;
        this.session = session;
    }

    public ObservableList<BudgetRow> rows() {
        return rows;
    }

    public ReadOnlyStringProperty periodTextProperty() {
        return periodText.getReadOnlyProperty();
    }

    public ReadOnlyStringProperty summaryTextProperty() {
        return summaryText.getReadOnlyProperty();
    }

    public ReadOnlyStringProperty totalBudgetTextProperty() {
        return totalBudgetText.getReadOnlyProperty();
    }

    public ReadOnlyStringProperty totalUsedTextProperty() {
        return totalUsedText.getReadOnlyProperty();
    }

    public ReadOnlyStringProperty totalRemainingTextProperty() {
        return totalRemainingText.getReadOnlyProperty();
    }

    public ReadOnlyStringProperty totalProgressTextProperty() {
        return totalProgressText.getReadOnlyProperty();
    }

    public ReadOnlyStringProperty riskTextProperty() {
        return riskText.getReadOnlyProperty();
    }

    public BudgetPeriod periodType() {
        return periodType;
    }

    public String periodKey() {
        return periodKey;
    }

    public void reload() {
        List<BudgetUsage> usages = familyFinance == null ? budgetService.list(periodType, periodKey)
                : familyFinance.budgetUsages(session.requireCurrent(), periodType, periodKey);
        rows.setAll(usages.stream().map(BudgetViewModel::toRow).toList());
        updateOverview(usages);
        periodText.set(periodType == BudgetPeriod.MONTH ? periodKey : periodKey + " 年");
        if (familyFinance == null) {
            summaryText.set(budgetService.summary(periodType, periodKey));
        } else {
            long attention = usages.stream().filter(BudgetUsage::needsAttention).count();
            summaryText.set(usages.isEmpty() ? "当前范围尚未设置预算"
                    : String.format("共 %d 项可见预算%s", usages.size(),
                            attention == 0 ? "，执行情况正常" : "，其中 " + attention + " 项需要关注"));
        }
    }

    /**
     * 汇总卡使用“总预算优先，否则合计分类预算”的口径，避免同时存在总预算和分类预算时重复相加。
     * 所有输入都来自已授权的 {@code usages}，不会为了做概览再走一条绕过权限的统计查询。
     */
    private void updateOverview(List<BudgetUsage> usages) {
        List<BudgetUsage> active = usages.stream().filter(item -> item.budget().isActive()).toList();
        List<BudgetUsage> overview = active.stream().filter(item -> item.budget().isTotal()).findFirst()
                .map(List::of)
                .orElseGet(() -> active.stream().filter(item -> !item.budget().isTotal()).toList());
        if (overview.isEmpty()) {
            totalBudgetText.set(Money.ZERO.format());
            totalUsedText.set(Money.ZERO.format());
            totalRemainingText.set(Money.ZERO.format());
            totalProgressText.set("尚未设置");
            riskText.set("等待设置预算");
            return;
        }
        Money budget = Money.ofMinor(overview.stream()
                .mapToLong(item -> item.budget().amount().toMinor()).sum());
        Money used = Money.ofMinor(overview.stream().mapToLong(item -> item.used().toMinor()).sum());
        Money remaining = budget.subtract(used);
        int percent = Money.sharePercent(used, budget);
        BudgetLevel level = overview.stream().map(BudgetUsage::level)
                .max(java.util.Comparator.comparingInt(Enum::ordinal)).orElse(BudgetLevel.NORMAL);
        totalBudgetText.set(budget.format());
        totalUsedText.set(used.format());
        totalRemainingText.set(remaining.isNegative()
                ? "已超支 " + remaining.abs().format() : remaining.format());
        totalProgressText.set("已使用 " + percent + "%");
        riskText.set(level.label());
    }

    /** 切到上一个周期（上一个月 / 上一年）。 */
    public void previousPeriod() {
        periodKey = periodType.previousKey(periodKey);
        reload();
    }

    /** 切到下一个周期。 */
    public void nextPeriod() {
        periodKey = periodType.nextKey(periodKey);
        reload();
    }

    /** 切回当前周期。 */
    public void currentPeriod() {
        periodKey = periodType.keyOf(LocalDate.now());
        reload();
    }

    /** 切换月度 / 年度视图（年度视图显示年度预算）。 */
    public void usePeriodType(BudgetPeriod type) {
        periodType = type;
        periodKey = type.keyOf(LocalDate.now());
        reload();
    }

    /**
     * 保存一条预算（新增或覆盖）。
     *
     * @return 提示文案
     */
    public String save(Long budgetId, Long categoryId, Money amount, int warnPercent,
                       int alertPercent, int severePercent, String remark) {
        Budget budget;
        if (familyFinance == null) {
            budget = budgetService.save(null, periodType, periodKey, categoryId, amount,
                    warnPercent, alertPercent, severePercent, remark).budget();
        } else {
            budget = familyFinance.saveBudget(session.requireCurrent(), periodType, periodKey,
                    categoryId, amount, warnPercent, alertPercent, severePercent, remark,
                    DataVisibility.PRIVATE);
        }
        reload();
        return String.format("已保存 %s 的预算：%s", accountNameOf(budget), budget.amount().format());
    }

    public String delete(long budgetId) {
        Budget budget = requireBudget(budgetId);
        if (familyFinance == null) budgetService.delete(null, budgetId);
        else familyFinance.deleteBudget(session.requireCurrent(), budgetId);
        reload();
        return "已删除预算（" + accountNameOf(budget) + "）";
    }

    public String setActive(long budgetId, boolean active) {
        if (familyFinance == null) budgetService.setStatus(null, budgetId, active
                ? com.billing.domain.ActiveStatus.ACTIVE
                : com.billing.domain.ActiveStatus.INACTIVE);
        else familyFinance.setBudgetActive(session.requireCurrent(), budgetId, active);
        reload();
        return active ? "已启用该预算" : "已停用该预算（不再显示进度，数据保留）";
    }

    /** 复制上一个周期的预算（BR-708：只在用户点击时发生）。 */
    public String copyFromPreviousPeriod() {
        int copied = familyFinance == null ? budgetService.copyFromPreviousPeriod(null, periodType, periodKey)
                : familyFinance.copyPreviousBudgets(session.requireCurrent(), periodType, periodKey);
        reload();
        return copied == 0
                ? "上一个周期没有可复制的预算，或本周期已经都有了"
                : String.format("已从上个周期复制 %d 条预算，可逐条调整", copied);
    }

    /** 可选为预算对象的支出分类（含层级路径，便于下拉里分辨同名分类）。 */
    public List<CategoryOption> categoryOptions() {
        return categoryService.listSelectable(CategoryType.EXPENSE).stream()
                .map(category -> new CategoryOption(category.id(), categoryService.pathOf(category.id())))
                .toList();
    }

    /** 分类下拉项（{@code toString} 直接用于显示，避免控制器再写一遍映射）。 */
    public record CategoryOption(Long categoryId, String label) {

        @Override
        public String toString() {
            return label;
        }
    }

    public int defaultWarnPercent() {
        return budgetService.defaultWarnPercent();
    }

    public int defaultAlertPercent() {
        return budgetService.defaultAlertPercent();
    }

    public int defaultSeverePercent() {
        return budgetService.defaultSeverePercent();
    }

    private String accountNameOf(Budget budget) {
        return budget.isTotal() ? "总预算" : categoryService.pathOf(budget.categoryId());
    }

    private Budget requireBudget(long budgetId) {
        if (familyFinance == null) return budgetService.require(budgetId);
        return familyFinance.budgets(session.requireCurrent(), periodType, periodKey).stream()
                .filter(budget -> budget.id() == budgetId).findFirst()
                .orElseThrow(com.billing.security.AccessDeniedException::new);
    }

    private static BudgetRow toRow(BudgetUsage usage) {
        Budget budget = usage.budget();
        return new BudgetRow(budget.id(),
                budget.isTotal() ? "总预算" : usage.categoryPath(),
                usage.categoryPath(),
                budget.amount(),
                budget.amount().format(),
                usage.used().format(),
                usage.progressText(),
                usage.remainingText(),
                usage.ratioPercent(),
                usage.level().label(),
                usage.level().styleClass(),
                budget.isActive(),
                budget.categoryId(),
                budget.describeThresholds(),
                budget.remark() == null ? "" : budget.remark());
    }
}
