package com.billing.ui.viewmodel;

import com.billing.domain.Account;
import com.billing.domain.Category;
import com.billing.domain.CategoryType;
import com.billing.domain.Member;
import com.billing.domain.Money;
import com.billing.domain.RecurrenceFrequency;
import com.billing.domain.RecurringRule;
import com.billing.domain.RecurringStatus;
import com.billing.domain.TxnType;
import com.billing.service.AccountService;
import com.billing.service.CategoryService;
import com.billing.service.MemberService;
import com.billing.service.RecurringService;
import com.billing.service.FamilyFinanceService;
import com.billing.security.AccessDeniedException;
import com.billing.security.SecuritySession;
import com.billing.domain.DataVisibility;
import java.time.LocalDate;
import java.util.List;
import javafx.beans.property.ReadOnlyStringProperty;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;

/**
 * 固定账单页视图模型（P-15 规则列表 + P-16 规则编辑）。
 *
 * <p>P-16 的"前 12 期到期日预览"是这一页最必要的部分：仅仅填"每月、从 1 月 31 日开始"，
 * 用户无法确认系统算出来的到底是 2/28 还是 3/28。把接下来 12 期直接列给他看，
 * 有歧义一眼就能发现——这比事后解释锚点规则有效得多。
 */
public final class RecurringViewModel {

    /**
     * 规则行。
     *
     * <p>除了显示用的文本，还<b>带上了编辑所需的原始值</b>（类型、金额、账户、分类、周期配置）：
     * 打开「修改」对话框时直接用它们回填，而不是从格式化后的文本反解析回去——
     * "从 ¥3,000.00 里再解析出金额"这种往返是错误的高发地。
     */
    public record RuleRow(
            long id,
            String name,
            String typeLabel,
            String amountText,
            String accountName,
            String categoryPath,
            String memberName,
            String frequencyText,
            String scheduleText,
            String nextDueText,
            String statusLabel,
            boolean active,
            boolean paused,
            boolean ended,
            long draftCount,
            String remark,
            TxnType txnType,
            Money amount,
            long accountId,
            Long categoryId,
            Long memberId,
            RecurrenceFrequency frequency,
            int intervalCount,
            LocalDate startDate,
            LocalDate endDate) {

        /** 能否暂停（已结束的规则没什么可暂停的）。 */
        public boolean canPause() {
            return !paused && !ended;
        }

        /** 能否恢复。 */
        public boolean canResume() {
            return paused;
        }

        /** 能否删除：只有从未产生过草稿的规则才删得掉（BR-814，由数据库外键兜底）。 */
        public boolean canDelete() {
            return draftCount == 0;
        }

        /** 状态列的文字（生效中 / 已暂停 / 已结束）。 */
        public String stateText() {
            return statusLabel;
        }
    }

    private final RecurringService recurringService;
    private final AccountService accountService;
    private final CategoryService categoryService;
    private final MemberService memberService;
    private final FamilyFinanceService familyFinance;
    private final SecuritySession session;

    private final ObservableList<RuleRow> rules = FXCollections.observableArrayList();
    private final ReadOnlyStringWrapper summaryText = new ReadOnlyStringWrapper("");

    public RecurringViewModel(RecurringService recurringService, AccountService accountService,
                              CategoryService categoryService, MemberService memberService) {
        this.recurringService = recurringService;
        this.accountService = accountService;
        this.categoryService = categoryService;
        this.memberService = memberService;
        this.familyFinance = null;
        this.session = null;
    }

    public RecurringViewModel(RecurringService recurringService, AccountService accountService,
            CategoryService categoryService, MemberService memberService,
            FamilyFinanceService familyFinance, SecuritySession session) {
        this.recurringService = recurringService;
        this.accountService = accountService;
        this.categoryService = categoryService;
        this.memberService = memberService;
        this.familyFinance = familyFinance;
        this.session = session;
    }

    public ObservableList<RuleRow> rules() {
        return rules;
    }

    public ReadOnlyStringProperty summaryTextProperty() {
        return summaryText.getReadOnlyProperty();
    }

    public void reload() {
        List<RecurringRule> visible = familyFinance == null ? recurringService.listRules()
                : familyFinance.recurringRules(session.requireCurrent());
        rules.setAll(visible.stream().map(this::toRow).toList());
        long active = rules.stream().filter(RuleRow::active).count();
        summaryText.set(String.format("共 %d 条固定账单，其中 %d 条生效中；待确认 %d 笔",
                rules.size(), active, familyFinance == null ? recurringService.pendingCount()
                        : familyFinance.pendingRecurringCount(session.requireCurrent())));
    }

    /** 立即检查到期并生成草稿（可以随便点：同一期只会有一条草稿）。 */
    public String generateNow() {
        if (familyFinance != null) {
            var actor = session.requireCurrent();
            if (!actor.role().canWrite()) {
                // 只读身份：不触发草稿生成，只刷新可见列表并如实说明
                reload();
                return "当前身份只读，已刷新可见固定账单；生成到期草稿需要可写权限。";
            }
            familyFinance.generateDueRecurring(actor, LocalDate.now());
            reload();
            return "已检查到期固定账单，仅显示当前成员有权查看的待确认项";
        }
        RecurringService.GenerationResult result = recurringService.generateDue(null, LocalDate.now());
        reload();
        return result.describe();
    }

    public String pause(long ruleId) {
        RecurringRule rule = requireRule(ruleId);
        if (familyFinance == null) recurringService.pause(null, ruleId);
        else familyFinance.setRecurringStatus(session.requireCurrent(), ruleId, RecurringStatus.PAUSED);
        reload();
        return String.format("已暂停「%s」，暂停期间不再生成待确认账单", rule.name());
    }

    public String resume(long ruleId) {
        RecurringRule rule = requireRule(ruleId);
        if (familyFinance == null) recurringService.resume(null, ruleId);
        else familyFinance.setRecurringStatus(session.requireCurrent(), ruleId, RecurringStatus.ACTIVE);
        reload();
        return String.format("已恢复「%s」，下次到期日 %s",
                rule.name(), requireRule(ruleId).nextDueDate());
    }

    public String end(long ruleId) {
        RecurringRule rule = requireRule(ruleId);
        if (familyFinance == null) recurringService.end(null, ruleId);
        else familyFinance.setRecurringStatus(session.requireCurrent(), ruleId, RecurringStatus.ENDED);
        reload();
        return String.format("已结束「%s」，不再生成新的待确认账单", rule.name());
    }

    public String delete(long ruleId) {
        RecurringRule rule = requireRule(ruleId);
        if (familyFinance == null) recurringService.deleteRule(null, ruleId);
        else familyFinance.deleteRecurringRule(session.requireCurrent(), ruleId);
        reload();
        return String.format("已删除固定账单「%s」", rule.name());
    }

    /** 新建规则；返回提示。 */
    public String create(String name, TxnType txnType, Money amount, long accountId, Long categoryId,
                         Long memberId, RecurrenceFrequency frequency, int intervalCount,
                         LocalDate startDate, LocalDate endDate, String remark) {
        long ruleId = familyFinance == null
                ? recurringService.createRule(null, name, txnType, amount, accountId, categoryId,
                        memberId, frequency, intervalCount, startDate, endDate, remark)
                : familyFinance.createRecurringRule(session.requireCurrent(), name, txnType, amount,
                        accountId, categoryId, frequency, intervalCount, startDate, endDate, remark,
                        DataVisibility.PRIVATE);
        reload();
        return String.format("已新增固定账单「%s」，下次到期日 %s", name.strip(),
                requireRule(ruleId).nextDueDate());
    }

    /** 修改规则；返回提示。 */
    public String update(long ruleId, String name, TxnType txnType, Money amount, long accountId,
                         Long categoryId, Long memberId, RecurrenceFrequency frequency,
                         int intervalCount, LocalDate startDate, LocalDate endDate, String remark) {
        if (familyFinance == null) {
            recurringService.updateRule(null, ruleId, name, txnType, amount, accountId, categoryId, memberId,
                    frequency, intervalCount, startDate, endDate, remark);
        } else {
            familyFinance.updateRecurringRule(session.requireCurrent(), ruleId, name, txnType, amount,
                    accountId, categoryId, frequency, intervalCount, startDate, endDate, remark);
        }
        reload();
        return String.format("已保存固定账单「%s」", name.strip());
    }

    /**
     * 前 12 期到期日预览（P-16）。
     *
     * <p>用一条"还没保存的规则"来算，因此预览与保存后实际生成的期次走的是同一套算法
     * （{@code RecurringRule.occurrenceAt}），不存在"预览是一套、实际是另一套"的经典问题。
     */
    public List<LocalDate> previewDates(RecurrenceFrequency frequency, int intervalCount,
                                        LocalDate startDate, LocalDate endDate, int count) {
        if (frequency == null || startDate == null) {
            return List.of();
        }
        // 预览只关心日期推算，因此用一条"收入、无分类"的最小规则——它不需要账户与分类就能构造
        RecurringRule probe = RecurringRule.create("预览", TxnType.INCOME, Money.parse("1"), 1L,
                null, null, frequency, Math.max(1, intervalCount), startDate, endDate, null);
        return probe.upcomingDates(count);
    }

    /** 某条规则的草稿数量（删除前的说明）。 */
    public long draftCount(long ruleId) {
        if (familyFinance == null) return recurringService.draftCount(ruleId);
        return familyFinance.pendingRecurringOccurrences(session.requireCurrent()).stream()
                .filter(item -> item.ruleId() == ruleId).count();
    }

    public int generateLimitPerRun() {
        return recurringService.generateLimitPerRun();
    }

    public List<Account> accounts() {
        return familyFinance == null ? accountService.listActive()
                : familyFinance.accounts(session.requireCurrent(), true);
    }

    public List<Category> expenseCategories() {
        return categoryService.listSelectable(CategoryType.EXPENSE);
    }

    public List<Category> incomeCategories() {
        return categoryService.listSelectable(CategoryType.INCOME);
    }

    public List<Member> members() {
        return familyFinance == null ? memberService.listActive()
                : List.of(memberService.require(session.requireCurrent().memberId()));
    }

    private RuleRow toRow(RecurringRule rule) {
        return new RuleRow(rule.id(), rule.name(), rule.txnType().label(), rule.amount().format(),
                accountNameOf(rule), categoryPathOf(rule), memberNameOf(rule),
                rule.describeFrequency(), rule.describeSchedule(), rule.nextDueDate().toString(),
                rule.status().label(), rule.isActive(), rule.isPaused(), rule.isEnded(),
                draftCount(rule.id()), rule.remark() == null ? "" : rule.remark(),
                rule.txnType(), rule.amount(), rule.accountId(), rule.categoryId(), rule.memberId(),
                rule.frequency(), rule.intervalCount(), rule.startDate(), rule.endDate());
    }

    private String accountNameOf(RecurringRule rule) {
        if (familyFinance == null) {
            return accountService.require(rule.accountId()).name();
        }
        try {
            return familyFinance.account(session.requireCurrent(), rule.accountId()).name();
        } catch (AccessDeniedException e) {
            // 规则本身对当前身份可见，但引用的账户不可见：名称降级为占位符，不让整页失败
            return "（无权查看）";
        }
    }

    private String categoryPathOf(RecurringRule rule) {
        return rule.categoryId() == null ? "—" : categoryPathOf(rule.categoryId());
    }

    /** 分类路径（"居住 / 房租"），供列表与下拉共用。 */
    public String categoryPathOf(long categoryId) {
        return categoryService.pathOf(categoryId);
    }

    private String memberNameOf(RecurringRule rule) {
        return rule.memberId() == null ? "" : memberService.require(rule.memberId()).name();
    }

    private RecurringRule requireRule(long ruleId) {
        if (familyFinance == null) return recurringService.requireRule(ruleId);
        return familyFinance.recurringRules(session.requireCurrent()).stream()
                .filter(rule -> rule.id() == ruleId).findFirst()
                .orElseThrow(com.billing.security.AccessDeniedException::new);
    }
}
