package com.billing.service;

import com.billing.db.TxManager;
import com.billing.domain.ActiveStatus;
import com.billing.domain.AuditAction;
import com.billing.domain.AuditLog;
import com.billing.domain.Budget;
import com.billing.domain.BudgetPeriod;
import com.billing.domain.BudgetUsage;
import com.billing.domain.Category;
import com.billing.domain.CategoryType;
import com.billing.domain.Money;
import com.billing.infra.BusinessException;
import com.billing.repository.BudgetRepository;
import com.billing.security.AccessContext;
import com.billing.repository.CategoryRepository;
import com.billing.repository.TxnRepository;
import com.billing.service.validation.ValidationResult;
import com.billing.service.validation.Validators;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 预算业务（BR-701 ~ BR-710）。
 *
 * <h2>已用额是算出来的，不是存下来的</h2>
 * 预算行只存"打算花多少"，"已经花了多少"每次都由账单实时汇总
 * （{@link TxnRepository#sumBudgetExpense}）。这样补记一笔上个月的账、作废一笔、
 * 把余额调整改一改，预算页刷新就正确——不存在"预算用额缓存需要同步"的问题（BR-709）。
 *
 * <h2>三条口径</h2>
 * <ol>
 *   <li>只算支出、且只算计入统计的支出（{@code exclude_from_stats=0}）——
 *       转账和「余额调整」都不进预算（BR-704）；</li>
 *   <li>分类预算含其子分类（BR-703）：给"餐饮"设预算，"买菜""下馆子"都算进去；</li>
 *   <li>按账单时间归属周期，不按录入时间（BR-709）。</li>
 * </ol>
 */
public final class BudgetService {

    private static final Logger log = LoggerFactory.getLogger(BudgetService.class);

    // 设置键：默认提醒线（用户可在设置页改；每条预算也可单独覆盖）
    private static final String KEY_WARN_PERCENT = "budget.warn.percent";
    private static final String KEY_ALERT_PERCENT = "budget.alert.percent";
    private static final String KEY_SEVERE_PERCENT = "budget.severe.percent";

    private final BudgetRepository budgets;
    private final CategoryRepository categories;
    private final TxnRepository txns;
    private final TxManager transactions;
    private final AuditService audit;
    private final SettingService settings;

    public BudgetService(BudgetRepository budgets, CategoryRepository categories, TxnRepository txns,
                         TxManager transactions, AuditService audit, SettingService settings) {
        this.budgets = budgets;
        this.categories = categories;
        this.txns = txns;
        this.transactions = transactions;
        this.audit = audit;
        this.settings = settings;
    }

    // =====================================================================
    // 默认阈值
    // =====================================================================

    public int defaultWarnPercent() {
        return settings.getInt(KEY_WARN_PERCENT, Budget.DEFAULT_WARN_PERCENT);
    }

    public int defaultAlertPercent() {
        return settings.getInt(KEY_ALERT_PERCENT, Budget.DEFAULT_ALERT_PERCENT);
    }

    public int defaultSeverePercent() {
        return settings.getInt(KEY_SEVERE_PERCENT, Budget.DEFAULT_SEVERE_PERCENT);
    }

    // =====================================================================
    // 写入
    // =====================================================================

    /**
     * 设置预算（新增或覆盖已有）。
     *
     * <p><b>同一周期同一分类只保留一条</b>（BR-702）：再次设置是"改数值"而不是"报唯一索引冲突"。
     * 数据库那一层的部分唯一索引仍然存在，作为并发写入时的兜底；但正常情况下用户看到的是
     * "预算已更新"，而不是一句他无法理解的约束错误（T-Bud-01）。
     *
     * <p>覆盖时会把状态置回启用：用户既然在设置它，就说明打算用它（停用的预算不显示进度条）。
     */
    public BudgetUsage save(AccessContext actor, BudgetPeriod periodType, String periodKey, Long categoryId, Money amount,
                            int warnPercent, int alertPercent, int severePercent, String remark) {
        validate(periodType, periodKey, categoryId, amount, warnPercent, alertPercent, severePercent,
                remark);

        String key = periodKey.strip();
        Optional<Budget> existing = budgets.findOne(periodType, key, categoryId);
        long budgetId = transactions.inTransaction(() -> {
            if (existing.isPresent()) {
                Budget updated = existing.get()
                        .withAmount(amount, blankToNull(remark))
                        .withThresholds(warnPercent, alertPercent, severePercent)
                        .withStatus(ActiveStatus.ACTIVE);
                budgets.update(updated);
                audit.success(actor, AuditAction.BUDGET_UPDATE, AuditLog.TargetType.BUDGET, updated.id(),
                        Map.of("amountMinor", existing.get().amount().toMinor()),
                        Map.of("amountMinor", amount.toMinor(),
                                "period", periodType.dbValue() + " " + key,
                                "categoryId", categoryId == null ? -1L : categoryId,
                                "thresholds", updated.describeThresholds()));
                log.info("已更新预算 {}（{} {}）", updated.id(), periodType.dbValue(), key);
                return updated.id();
            }
            Budget created = Budget.create(periodType, key, categoryId, amount, warnPercent,
                    alertPercent, severePercent, blankToNull(remark));
            long id = budgets.insert(created);
            audit.success(actor, AuditAction.BUDGET_CREATE, AuditLog.TargetType.BUDGET, id, null,
                    Map.of("period", periodType.dbValue() + " " + key,
                            "categoryId", categoryId == null ? -1L : categoryId,
                            "amountMinor", amount.toMinor(),
                            "thresholds", created.describeThresholds()));
            log.info("已新增预算 {}（{} {}）", id, periodType.dbValue(), key);
            return id;
        });
        return usageOf(budgets.findById(budgetId).orElseThrow(), periodType, key);
    }

    /** 删除预算（预算不是财务记录，删除不会让历史账目失去解释）。 */
    public void delete(AccessContext actor, long budgetId) {
        Budget existing = require(budgetId);
        transactions.inTransaction(() -> {
            budgets.deleteById(budgetId);
            audit.success(actor, AuditAction.BUDGET_DELETE, AuditLog.TargetType.BUDGET, budgetId,
                    Map.of("period", existing.periodType().dbValue() + " " + existing.periodKey(),
                            "amountMinor", existing.amount().toMinor()),
                    Map.of("deleted", true));
            return null;
        });
        log.info("已删除预算 {}（{} {}）", budgetId, existing.periodType().dbValue(),
                existing.periodKey());
    }

    /** 启用 / 停用预算（停用后不在总览显示进度条，数据仍保留）。 */
    public void setStatus(AccessContext actor, long budgetId, ActiveStatus status) {
        Budget existing = require(budgetId);
        if (existing.status() == status) {
            throw new BusinessException(String.format("该预算已经是%s状态。", status.label()));
        }
        transactions.inTransaction(() -> {
            budgets.updateStatus(budgetId, status);
            audit.success(actor, AuditAction.BUDGET_STATUS_CHANGE, AuditLog.TargetType.BUDGET, budgetId,
                    Map.of("status", existing.status().dbValue()),
                    Map.of("status", status.dbValue()));
            return null;
        });
    }

    /**
     * 复制上一个周期的预算（BR-708）。
     *
     * <p>刻意做成<b>用户主动触发的按钮</b>而不是自动执行：家庭预算经常逐月调整，
     * 自动复制会让用户看到一堆"我没设过的预算"，而"没设过"与"设成 0"在界面上必须能分辨（BR-710）。
     *
     * @return 实际复制的条数（已存在的分类会被跳过，不会覆盖用户已经设好的数值）
     */
    public int copyFromPreviousPeriod(AccessContext actor, BudgetPeriod periodType, String periodKey) {
        String previousKey = periodType.previousKey(periodKey);
        List<Budget> source = budgets.findByPeriod(periodType, previousKey);
        if (source.isEmpty()) {
            return 0;
        }
        int copied = transactions.inTransaction(() -> {
            int count = 0;
            for (Budget budget : source) {
                if (budgets.findOne(periodType, periodKey, budget.categoryId()).isPresent()) {
                    continue;
                }
                long id = budgets.insert(Budget.create(periodType, periodKey, budget.categoryId(),
                        budget.amount(), budget.warnPercent(), budget.alertPercent(),
                        budget.severePercent(), budget.remark()));
                audit.success(actor, AuditAction.BUDGET_CREATE, AuditLog.TargetType.BUDGET, id, null,
                        Map.of("copiedFrom", previousKey,
                                "categoryId", budget.categoryId() == null ? -1L : budget.categoryId(),
                                "amountMinor", budget.amount().toMinor()));
                count++;
            }
            if (count > 0) {
                audit.success(actor, AuditAction.BUDGET_COPY, AuditLog.TargetType.BUDGET, null,
                        Map.of("period", periodType.dbValue() + " " + periodKey,
                                "source", previousKey),
                        Map.of("copied", count));
            }
            return count;
        });
        log.info("已从 {} 复制 {} 条预算到 {}", previousKey, copied, periodKey);
        return copied;
    }

    // =====================================================================
    // 查询
    // =====================================================================

    /** 某周期的全部预算（含已停用）及其使用情况，总预算排在最前。 */
    public List<BudgetUsage> list(BudgetPeriod periodType, String periodKey) {
        List<Budget> found = budgets.findByPeriod(periodType, periodKey);
        if (found.isEmpty()) {
            return List.of();
        }
        Map<Long, Category> categoryById = new LinkedHashMap<>();
        for (Category category : categories.findAll()) {
            categoryById.put(category.id(), category);
        }
        LocalDate from = periodType.startOf(periodKey);
        LocalDate to = periodType.endOf(periodKey);

        // 一次取回该周期各分类的支出，再按"一级分类 = 自身 + 子分类"归并（BR-703）
        Map<Long, Money> perCategory = new LinkedHashMap<>();
        for (TxnRepository.CategoryExpense expense : txns.sumBudgetExpenseByCategory(from, to)) {
            perCategory.merge(expense.categoryId(), expense.amount(), Money::add);
        }

        List<BudgetUsage> usages = new ArrayList<>();
        for (Budget budget : found) {
            Money used = budget.isTotal()
                    ? txns.sumBudgetExpense(from, to)
                    : usedForCategory(budget.categoryId(), perCategory, categoryById);
            usages.add(new BudgetUsage(budget, categoryPath(budget, categoryById), used));
        }
        return usages;
    }

    /** 只含启用中的预算（总览进度条）。 */
    public List<BudgetUsage> listActive(BudgetPeriod periodType, String periodKey) {
        return list(periodType, periodKey).stream().filter(usage -> usage.budget().isActive()).toList();
    }

    /**
     * 某周期的预算摘要文案（页面标题右侧那句）。
     *
     * <p>没设预算时明确说"未设置预算"，而不是显示 0%（BR-710）——后者会被理解成"完全没有预算"，
     * 而真相是"我们也不知道你的预算"。
     */
    public String summary(BudgetPeriod periodType, String periodKey) {
        List<BudgetUsage> usages = listActive(periodType, periodKey);
        if (usages.isEmpty()) {
            return String.format("%s 未设置预算", periodKey);
        }
        long attention = usages.stream().filter(BudgetUsage::needsAttention).count();
        return attention == 0
                ? String.format("%s 共 %d 项预算，均在计划内", periodKey, usages.size())
                : String.format("%s 共 %d 项预算，其中 %d 项需要注意", periodKey, usages.size(), attention);
    }

    public Budget require(long budgetId) {
        return budgets.findById(budgetId)
                .orElseThrow(() -> new BusinessException("找不到这条预算，可能已被删除。", "请刷新后重试。"));
    }

    public Optional<Budget> find(BudgetPeriod periodType, String periodKey, Long categoryId) {
        return budgets.findOne(periodType, periodKey, categoryId);
    }

    public long count() {
        return budgets.count();
    }

    /** 某分类被多少条预算引用（分类停用前的影响面提示）。 */
    public long referenceCount(long categoryId) {
        return budgets.countByCategory(categoryId);
    }

    // =====================================================================
    // 内部
    // =====================================================================

    private BudgetUsage usageOf(Budget budget, BudgetPeriod periodType, String periodKey) {
        LocalDate from = periodType.startOf(periodKey);
        LocalDate to = periodType.endOf(periodKey);
        if (budget.isTotal()) {
            return new BudgetUsage(budget, "总预算", txns.sumBudgetExpense(from, to));
        }
        Map<Long, Category> categoryById = new LinkedHashMap<>();
        for (Category category : categories.findAll()) {
            categoryById.put(category.id(), category);
        }
        Map<Long, Money> perCategory = new LinkedHashMap<>();
        for (TxnRepository.CategoryExpense expense : txns.sumBudgetExpenseByCategory(from, to)) {
            perCategory.merge(expense.categoryId(), expense.amount(), Money::add);
        }
        return new BudgetUsage(budget, categoryPath(budget, categoryById),
                usedForCategory(budget.categoryId(), perCategory, categoryById));
    }

    /** 分类预算的已用额：该分类自身 + 其直接子分类（两级分类，BR-703）。 */
    private static Money usedForCategory(Long categoryId, Map<Long, Money> perCategory,
                                         Map<Long, Category> categoryById) {
        Money total = perCategory.getOrDefault(categoryId, Money.ZERO);
        for (Map.Entry<Long, Money> entry : perCategory.entrySet()) {
            Category category = categoryById.get(entry.getKey());
            if (category != null && categoryId.equals(category.parentId())) {
                total = total.add(entry.getValue());
            }
        }
        return total;
    }

    /** 分类路径（"餐饮 / 买菜"），停用或已删除的分类也能显示出来。 */
    private static String categoryPath(Budget budget, Map<Long, Category> categoryById) {
        if (budget.categoryId() == null) {
            return "总预算";
        }
        Category category = categoryById.get(budget.categoryId());
        if (category == null) {
            return "（分类已不存在）";
        }
        if (category.parentId() == null) {
            return category.name();
        }
        Category parent = categoryById.get(category.parentId());
        return parent == null ? category.name() : parent.name() + " / " + category.name();
    }

    private void validate(BudgetPeriod periodType, String periodKey, Long categoryId, Money amount,
                          int warnPercent, int alertPercent, int severePercent, String remark) {
        ValidationResult result = new ValidationResult();
        if (periodType == null) {
            result.reject("periodType", "请选择预算周期");
        } else if (!periodType.isValidKey(periodKey)) {
            result.reject("periodKey", String.format("「%s」不是有效的%s周期（正确写法：%s）",
                    periodKey == null ? "" : periodKey, periodType.label(), periodType.exampleKey()));
        }
        Validators.amount(result, amount);
        Validators.remark(result, remark);
        if (!(warnPercent >= 1 && warnPercent <= 200)) {
            result.reject("warnPercent", "提醒线应在 1% ~ 200% 之间");
        }
        if (!(alertPercent >= 2 && alertPercent <= 300)) {
            result.reject("alertPercent", "超支线应在 2% ~ 300% 之间");
        }
        if (!(severePercent >= 3 && severePercent <= 500)) {
            result.reject("severePercent", "严重超支线应在 3% ~ 500% 之间");
        }
        if (warnPercent >= alertPercent || alertPercent >= severePercent) {
            result.reject("thresholds", "三条线必须依次增大：提醒 < 超支 < 严重超支");
        }
        if (categoryId != null) {
            Category category = categories.findById(categoryId).orElse(null);
            if (category == null) {
                result.reject("category", "该分类不存在，请重新选择");
            } else if (category.type() != CategoryType.EXPENSE) {
                result.reject("category", String.format("「%s」是收入分类，不能设预算", category.name()));
            } else if (!category.isSelectable()) {
                result.reject("category", String.format("「%s」不可用于预算（已停用或为系统分类）",
                        category.name()));
            }
        }
        result.throwIfInvalid();
    }

    private static String blankToNull(String text) {
        return text == null || text.isBlank() ? null : text.strip();
    }
}
