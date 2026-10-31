package com.billing.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.app.AppPaths;
import com.billing.app.AppServices;
import com.billing.app.AppVersion;
import com.billing.db.Database;
import com.billing.domain.Account;
import com.billing.domain.AccountType;
import com.billing.domain.BudgetLevel;
import com.billing.domain.CategoryType;
import com.billing.domain.Money;
import com.billing.domain.RecurrenceFrequency;
import com.billing.domain.TxnType;
import com.billing.infra.ValidationException;
import com.billing.service.TransactionCommand;
import com.billing.support.TempDb;
import com.billing.ui.viewmodel.BudgetViewModel;
import com.billing.ui.viewmodel.PendingViewModel;
import com.billing.ui.viewmodel.RecurringViewModel;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * 预算与固定账单的界面视图模型测试（阶段 10）。
 *
 * <p>本类刻意自带夹具（与其它界面测试各自独立）：一个页面夹具的调整不会牵动另一个页面的用例。
 *
 * <p>最有价值的一条是 {@link #previewUsesTheSameAnchorRuleAsGeneration()}：
 * 它验的正是"预览给用户看的日期"和"将来真正生成的日期"完全一致。
 * 这两处一旦用了不同的算法，用户就会看到"预览写的 3/31，实际生成的是 3/28"，
 * 而这种错误在人工点几下的时候极难发现。
 */
class BudgetAndRecurringUiTest {

    @TempDir
    Path temp;

    private AppPaths paths;
    private Database database;
    private AppServices services;
    private long cashId;
    private long bankId;
    private long foodParentId;
    private long foodId;
    private long rentId;

    @BeforeEach
    void setUp() {
        paths = TempDb.paths(temp);
        database = Database.open(paths, AppVersion.SCHEMA_VERSION, AppVersion.VERSION);
        services = AppServices.create(database, paths, AppVersion.VERSION);
        // 家庭模式写入链路需要有效会话（AUDIT-OPERATOR-P1）：夹具建立管理员会话
        long adminIdentity = services.authenticationService().identities().get(0).id();
        services.authenticationService().initializeCredential(adminIdentity, "PIN",
                "121212".toCharArray());
        services.securitySession().switchTo(services.authenticationService()
                .authenticate(adminIdentity, "121212".toCharArray()));
        cashId = services.accounts().findByName("现金").orElseThrow().id();
        bankId = services.accounts().insert(Account.create("银行卡", AccountType.BANK_CARD,
                Money.parse("8000")));
        foodParentId = services.categoryService().resolveByName("餐饮", CategoryType.EXPENSE)
                .orElseThrow().id();
        foodId = services.categoryService().resolveByName("买菜", CategoryType.EXPENSE)
                .orElseThrow().id();
        rentId = services.categoryService().resolveByName("房租", CategoryType.EXPENSE)
                .orElseThrow().id();
    }

    @AfterEach
    void tearDown() {
        if (database != null) {
            database.close();
        }
    }

    // ================= 预算页 =================

    @Test
    @DisplayName("预算页：没设预算时说「未设置预算」，设了之后按分级显示进度")
    void budgetRowsCarryLevelAndPeriods() {
        BudgetViewModel viewModel = budgetViewModel();
        viewModel.reload();
        assertTrue(viewModel.rows().isEmpty());
        assertTrue(viewModel.summaryTextProperty().get().contains("未设置预算"),
                "没有预算时必须明说，而不是显示 0%（BR-710）");

        viewModel.save(null, null, Money.parse("1000"), 80, 100, 120, null);
        viewModel.save(null, foodParentId, Money.parse("600"), 80, 100, 120, "餐饮预算");

        assertEquals(2, viewModel.rows().size(), "一条总预算 + 一条分类预算");
        assertTrue(viewModel.summaryTextProperty().get().contains("2 项预算"),
                viewModel.summaryTextProperty().get());

        // 在餐饮下花掉 540 元 → 分类预算用掉 90%
        spendToday("540", foodId);
        viewModel.reload();

        BudgetViewModel.BudgetRow foodRow = viewModel.rows().stream()
                .filter(row -> row.categoryId() != null && row.categoryId() == foodParentId)
                .findFirst().orElseThrow();
        assertEquals("540.00", plain(foodRow.usedText()));
        assertEquals(90, foodRow.percent());
        assertEquals(BudgetLevel.WARN.label(), foodRow.levelLabel());
        assertEquals("budget-warn", foodRow.levelStyleClass());
        assertTrue(foodRow.progressRatio() > 0.89 && foodRow.progressRatio() < 0.91);
        assertEquals("¥1,000.00", viewModel.totalBudgetTextProperty().get(),
                "存在总预算时概览不能把分类预算重复相加");
        assertEquals("¥540.00", viewModel.totalUsedTextProperty().get());
        assertEquals("¥460.00", viewModel.totalRemainingTextProperty().get());
        assertEquals("已使用 54%", viewModel.totalProgressTextProperty().get());
    }

    @Test
    @DisplayName("预算页：切换周期会重新取数，切回本月数字一致")
    void budgetPeriodNavigation() {
        BudgetViewModel viewModel = budgetViewModel();
        viewModel.save(null, null, Money.parse("1000"), 80, 100, 120, null);
        spendToday("500", foodId);
        viewModel.reload();
        assertEquals("500.00", usedOf(viewModel, null));

        String thisMonth = viewModel.periodKey();
        viewModel.previousPeriod();
        assertFalse(thisMonth.equals(viewModel.periodKey()), "应当切到上一个月");
        assertTrue(viewModel.rows().isEmpty(), "上个月没有预算");

        viewModel.nextPeriod();
        assertEquals(thisMonth, viewModel.periodKey());
        assertEquals("500.00", usedOf(viewModel, null), "切回来数字应当一致");
    }

    @Test
    @DisplayName("预算页：停用后不再出现在启用列表，删除后彻底消失")
    void budgetDeactivateAndDelete() {
        BudgetViewModel viewModel = budgetViewModel();
        viewModel.save(null, foodParentId, Money.parse("600"), 80, 100, 120, null);
        BudgetViewModel.BudgetRow row = rowOf(viewModel, foodParentId);

        viewModel.setActive(row.id(), false);
        viewModel.reload();
        assertFalse(viewModel.rows().get(0).active());
        assertEquals("已停用", viewModel.rows().get(0).statusLabel());

        viewModel.delete(row.id());
        assertTrue(viewModel.rows().isEmpty());
    }

    @Test
    @DisplayName("预算页：负数为 0 或超过上限时服务层拒绝，视图模型把异常原样抛出")
    void budgetValidationReachesService() {
        BudgetViewModel viewModel = budgetViewModel();
        assertThrows(ValidationException.class,
                () -> viewModel.save(null, null, Money.ZERO, 80, 100, 120, null));
        assertThrows(ValidationException.class, () -> viewModel.save(null, null, Money.parse("1000"),
                100, 80, 120, null));
    }

    // ================= 固定账单页 =================

    @Test
    @DisplayName("固定账单页：预览与生成用同一套锚点算法（1/31 → 2/28 → 3/31）")
    void previewUsesTheSameAnchorRuleAsGeneration() {
        RecurringViewModel viewModel = recurringViewModel();

        List<LocalDate> preview = viewModel.previewDates(RecurrenceFrequency.MONTHLY, 1,
                LocalDate.of(2026, 1, 31), null, 3);

        assertEquals(List.of(LocalDate.of(2026, 1, 31), LocalDate.of(2026, 2, 28),
                LocalDate.of(2026, 3, 31)), preview, "预览必须显示 3 月回到 31 号");

        // 真正生成的期次必须与预览一致
        viewModel.create("房租", TxnType.EXPENSE, Money.parse("3000"), cashId, rentId,
                null, RecurrenceFrequency.MONTHLY, 1, LocalDate.of(2026, 1, 31), null, null);
        long ruleId = ruleIdOf("房租");
        services.recurringService().generateDue(services.securitySession().requireCurrent(), LocalDate.of(2026, 3, 31));
        List<LocalDate> generated = services.recurringService().occurrencesOf(ruleId).stream()
                .map(occurrence -> occurrence.dueDate()).sorted().toList();
        assertEquals(preview, generated, "预览与生成的到期日必须完全一致");
    }

    @Test
    @DisplayName("固定账单页：暂停后不再生成，恢复后下次到期日落在今天之后")
    void pauseAndResumeThroughViewModel() {
        RecurringViewModel viewModel = recurringViewModel();
        LocalDate today = LocalDate.now();
        viewModel.create("宽带", TxnType.EXPENSE, Money.parse("100"), cashId, rentId,
                null, RecurrenceFrequency.MONTHLY, 1, today.minusMonths(3), null, null);
        long ruleId = ruleIdOf("宽带");

        RecurringViewModel.RuleRow row = rowOf(viewModel, ruleId);
        assertTrue(row.canPause());
        assertFalse(row.canResume());

        viewModel.pause(ruleId);
        assertTrue(rowOf(viewModel, ruleId).canResume());
        assertTrue(services.recurringService().requireRule(ruleId).isPaused());

        viewModel.resume(ruleId);
        assertTrue(rowOf(viewModel, ruleId).active());
        assertFalse(services.recurringService().requireRule(ruleId).nextDueDate().isBefore(today),
                "恢复后下次到期日必须落在今天或之后");
    }

    @Test
    @DisplayName("固定账单页：删除只对从未生成过草稿的规则可用")
    void deleteOnlyWhenNoDrafts() {
        RecurringViewModel viewModel = recurringViewModel();
        LocalDate today = LocalDate.now();
        viewModel.create("房租", TxnType.EXPENSE, Money.parse("3000"), cashId,
                rentId, null, RecurrenceFrequency.MONTHLY, 1, today, null, null);
        long usedRule = ruleIdOf("房租");
        viewModel.generateNow();

        RecurringViewModel.RuleRow row = rowOf(viewModel, usedRule);
        assertFalse(row.canDelete(), "生成过草稿的规则界面上就不应给出删除入口");
        assertEquals(1, row.draftCount());
        assertTrue(row.canPause());

        // 结束之后仍然保留草稿
        viewModel.end(usedRule);
        assertEquals(1, services.recurringService().occurrencesOf(usedRule).size());

        viewModel.create("临时", TxnType.EXPENSE, Money.parse("10"), cashId,
                rentId, null, RecurrenceFrequency.MONTHLY, 1, today.plusYears(1), null, null);
        long unusedRule = ruleIdOf("临时");
        assertTrue(rowOf(viewModel, unusedRule).canDelete());

        viewModel.delete(unusedRule);
        assertEquals(1, viewModel.rules().size());
    }

    // ================= 待确认账单页 =================

    @Test
    @DisplayName("待确认页：进入时生成草稿并提示条数，确认后余额才变化")
    void pendingPageGeneratesThenConfirms() {
        PendingViewModel viewModel = pendingViewModel();
        createMonthlyRule(LocalDate.now().minusMonths(2), Money.parse("3000"));
        long cashBefore = balanceOf(cashId);

        viewModel.reload();

        assertEquals(3, viewModel.rows().size(), "今天起往前 2 个月共 3 期");
        assertTrue(viewModel.generateNoticeTextProperty().get().contains("已生成 3 条待确认账单"),
                viewModel.generateNoticeTextProperty().get());
        assertEquals(cashBefore, balanceOf(cashId), "生成草稿不得改动余额");
        assertTrue(viewModel.summaryTextProperty().get().contains("3 笔待确认"));

        String message = viewModel.confirm(viewModel.rows().get(0).id(), Money.parse("3000"),
                LocalDate.now(), null);

        assertTrue(message.contains("已按"), message);
        assertEquals(2, viewModel.rows().size());
        assertEquals(cashBefore - Money.parse("3000").toMinor(), balanceOf(cashId),
                "确认之后余额才扣减");
    }

    @Test
    @DisplayName("待确认页：可以改金额后入账，草稿金额本身不变")
    void pendingConfirmWithModifiedAmount() {
        PendingViewModel viewModel = pendingViewModel();
        createMonthlyRule(LocalDate.now(), Money.parse("120"));
        viewModel.reload();
        long cashBefore = balanceOf(cashId);

        viewModel.confirm(viewModel.rows().get(0).id(), Money.parse("138.60"), LocalDate.now(), "水费");

        assertEquals(cashBefore - Money.parse("138.60").toMinor(), balanceOf(cashId));
        assertTrue(viewModel.rows().isEmpty());
    }

    @Test
    @DisplayName("待确认页：跳过必须填原因，跳过后不产生账单")
    void pendingSkipNeedsReason() {
        PendingViewModel viewModel = pendingViewModel();
        createMonthlyRule(LocalDate.now(), Money.parse("120"));
        viewModel.reload();
        long pendingId = viewModel.rows().get(0).id();
        long cashBefore = balanceOf(cashId);

        assertThrows(ValidationException.class, () -> viewModel.skip(pendingId, "   "));

        String message = viewModel.skip(pendingId, "本月免租");

        assertTrue(message.contains("已跳过"), message);
        assertTrue(viewModel.rows().isEmpty());
        assertEquals(cashBefore, balanceOf(cashId));
    }

    @Test
    @DisplayName("待确认页：重复确认同一条草稿会被拒绝（不会记两笔）")
    void pendingCannotConfirmTwice() {
        PendingViewModel viewModel = pendingViewModel();
        createMonthlyRule(LocalDate.now(), Money.parse("80"));
        viewModel.reload();
        long pendingId = viewModel.rows().get(0).id();
        long cashBefore = balanceOf(cashId);

        viewModel.confirm(pendingId, Money.parse("80"), LocalDate.now(), null);

        assertThrows(RuntimeException.class,
                () -> viewModel.confirm(pendingId, Money.parse("80"), LocalDate.now(), null));
        assertEquals(cashBefore - Money.parse("80").toMinor(), balanceOf(cashId),
                "只应扣一次");
    }

    @Test
    @DisplayName("待确认页：逾期会显示天数，清理过期只影响超期未处理的草稿")
    void pendingOverdueAndExpire() {
        PendingViewModel viewModel = pendingViewModel();
        services.recurringService().createRule(services.securitySession().requireCurrent(), "每日通勤", TxnType.EXPENSE, Money.parse("10"),
                cashId, rentId, null, RecurrenceFrequency.DAILY, 1, LocalDate.now().minusDays(10),
                null, null);
        viewModel.reload();

        assertEquals(11, viewModel.rows().size());
        assertTrue(viewModel.rows().get(0).overdue(), "最早那期已经逾期");
        assertTrue(viewModel.rows().get(0).overdueText().contains("逾期"),
                viewModel.rows().get(0).overdueText());
        assertTrue(viewModel.summaryTextProperty().get().contains("已逾期"));

        String message = viewModel.expireOld(5);

        assertTrue(message.contains("5 条"), message);
        assertEquals(6, viewModel.rows().size());
    }

    // ================= 夹具 =================

    private BudgetViewModel budgetViewModel() {
        return new BudgetViewModel(services.budgetService(), services.categoryService());
    }

    private RecurringViewModel recurringViewModel() {
        return new RecurringViewModel(services.recurringService(), services.accountService(),
                services.categoryService(), services.memberService());
    }

    private PendingViewModel pendingViewModel() {
        return new PendingViewModel(services.recurringService());
    }

    private void createMonthlyRule(LocalDate start, Money amount) {
        services.recurringService().createRule(services.securitySession().requireCurrent(), "房租", TxnType.EXPENSE, amount, cashId, rentId,
                null, RecurrenceFrequency.MONTHLY, 1, start, null, null);
    }

    private void spendToday(String amount, long categoryId) {
        services.transactionService().create(services.securitySession().requireCurrent(), TransactionCommand
                .expense(Money.parse(amount), cashId, categoryId, LocalDateTime.now())
                .confirmedByUser());
    }

    private long balanceOf(long accountId) {
        return services.accounts().findById(accountId).orElseThrow().balanceMinor().toMinor();
    }

    /** 按名称取规则 id（视图模型的动作返回的是提示文案，测试需要 id 时按名字查）。 */
    private long ruleIdOf(String name) {
        return services.recurringService().listRules().stream()
                .filter(rule -> rule.name().equals(name))
                .findFirst()
                .orElseThrow(() -> new AssertionError("找不到名为「" + name + "」的固定账单"))
                .id();
    }

    private BudgetViewModel.BudgetRow rowOf(BudgetViewModel viewModel, Long categoryId) {
        viewModel.reload();
        return viewModel.rows().stream()
                .filter(row -> java.util.Objects.equals(row.categoryId(), categoryId))
                .findFirst()
                .orElseThrow(() -> new AssertionError("找不到该分类的预算行"));
    }

    private RecurringViewModel.RuleRow rowOf(RecurringViewModel viewModel, long ruleId) {
        viewModel.reload();
        return viewModel.rules().stream()
                .filter(row -> row.id() == ruleId)
                .findFirst()
                .orElseThrow(() -> new AssertionError("找不到规则行 " + ruleId));
    }

    private static String usedOf(BudgetViewModel viewModel, Long categoryId) {
        return viewModel.rows().stream()
                .filter(row -> java.util.Objects.equals(row.categoryId(), categoryId))
                .findFirst()
                .map(row -> plain(row.usedText()))
                .orElseThrow();
    }

    /** 去掉货币符号与千分位，便于断言数字。 */
    private static String plain(String amountText) {
        return amountText.replace("¥", "").replace(",", "");
    }
}
