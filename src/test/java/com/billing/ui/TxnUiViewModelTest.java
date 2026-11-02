package com.billing.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.app.AppPaths;
import com.billing.app.AppServices;
import com.billing.app.AppVersion;
import com.billing.db.Database;
import com.billing.domain.Account;
import com.billing.domain.AccountType;
import com.billing.domain.Category;
import com.billing.domain.CategoryType;
import com.billing.domain.Money;
import com.billing.domain.TxnType;
import com.billing.infra.BusinessException;
import com.billing.service.SaveOutcome;
import com.billing.service.TransactionCommand;
import com.billing.support.TempDb;
import com.billing.ui.viewmodel.QueryState;
import com.billing.ui.viewmodel.TxnEditViewModel;
import com.billing.ui.viewmodel.TxnListViewModel;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * 账单界面视图模型测试（阶段 9）。
 *
 * <p>本类刻意自带夹具（与 {@code ViewModelTest} 各自独立）：界面测试之间互不影响，
 * 一个页面夹具的调整不会牵动另一个页面的用例。夹具本身只有十几行，重复的代价小于耦合。
 *
 * <p>重点覆盖两条界面无法替代的规则：
 * <ol>
 *   <li><b>防重复提交</b>：同一表单连续保存两次只产生一笔（G-07），且"确认后重试"不会变成两笔；</li>
 *   <li><b>确认流程</b>：疑似重复/异常金额/余额转负时<b>先不写库</b>，确认后才写入。</li>
 * </ol>
 */
class TxnUiViewModelTest {

    @TempDir
    Path temp;

    private AppPaths paths;
    private Database database;
    private AppServices services;
    private long cashId;
    private long bankId;
    private long foodId;
    private long salaryId;

    @BeforeEach
    void setUp() {
        paths = TempDb.paths(temp);
        database = Database.open(paths, AppVersion.SCHEMA_VERSION, AppVersion.VERSION);
        services = AppServices.create(database, paths, AppVersion.VERSION);
        long identity = services.authenticationService().identities().getFirst().id();
        services.authenticationService().initializeCredential(identity, "PIN", "482913".toCharArray());
        services.securitySession().switchTo(
                services.authenticationService().authenticate(identity, "482913".toCharArray()));
        cashId = services.accounts().findByName("现金").orElseThrow().id();
        bankId = services.accounts().insert(Account.create("银行卡", AccountType.BANK_CARD,
                Money.parse("5000")));
        foodId = services.categoryService().resolveByName("买菜", CategoryType.EXPENSE).orElseThrow().id();
        salaryId = services.categoryService().resolveByName("工资", CategoryType.INCOME).orElseThrow().id();
    }

    @AfterEach
    void tearDown() {
        if (database != null) {
            database.close();
        }
    }

    // ================= 记一笔（P-03） =================

    @Test
    @DisplayName("记一笔：默认值合理（支出、默认成员、首个账户），下拉数据齐备")
    void createFormDefaults() {
        TxnEditViewModel viewModel = editViewModel();

        viewModel.startCreate();

        assertEquals(TxnType.EXPENSE, viewModel.typeProperty().get());
        assertFalse(viewModel.transferProperty().get());
        assertEquals("记一笔", viewModel.titleText());
        assertEquals("保存", viewModel.submitText());
        assertFalse(viewModel.accounts().isEmpty(), "应载入可选账户");
        assertFalse(viewModel.categories().isEmpty(), "应载入支出分类");
        assertEquals("买菜", viewModel.categories().stream()
                .filter(c -> c.id() == foodId).findFirst().orElseThrow().name());
        assertTrue(viewModel.memberProperty().get() != null, "应预选默认成员");
    }

    @Test
    @DisplayName("记一笔：最近使用的分类/账户按出现次数排序，且停用的不会出现在快捷项里（V2）")
    void recentPicksRankByUsage() {
        // 造出"买菜 5 次、房租 1 次"的用法史：常用项必须排在前面
        long rentId = services.categoryService().resolveByName("房租", CategoryType.EXPENSE)
                .orElseThrow().id();
        java.time.LocalDateTime now = java.time.LocalDateTime.now();
        for (int i = 0; i < 5; i++) {
            services.transactionService().create(services.securitySession().requireCurrent(), TransactionCommand
                    .expense(Money.parse("50"), cashId, foodId, now.minusDays(i))
                    .confirmedByUser());
        }
        services.transactionService().create(services.securitySession().requireCurrent(), TransactionCommand
                .expense(Money.parse("3000"), bankId, rentId, now.minusDays(6))
                .confirmedByUser());

        TxnEditViewModel viewModel = editViewModel();
        viewModel.startCreate();

        assertEquals(foodId, viewModel.recentCategories().get(0).id(),
                "用得最多的分类应当排在最近使用第一位");
        assertEquals(rentId, viewModel.recentCategories().get(1).id());
        assertEquals(cashId, viewModel.recentAccounts().get(0).id(),
                "用得最多的账户应当排在最近使用第一位（买菜都在现金上）");
        assertTrue(viewModel.recentAccounts().size() <= 3,
                "最近使用账户最多 3 个：" + viewModel.recentAccounts().size());

        // 停用之后不该再出现在快捷项里（快捷项只是便利，但"推荐一个不能用的分类"是误导）
        services.categoryService().deactivate(foodId);
        viewModel.reloadPickers();
        assertTrue(viewModel.recentCategories().stream().noneMatch(c -> c.id() == foodId),
                "已停用的分类不该出现在最近使用里");
    }

    @Test
    @DisplayName("记一笔：切换收入/支出后，常用分类必须跟着切换（不能保留另一类型的快捷项）")
    void recentPicksFollowTheSelectedTransactionType() {
        LocalDateTime now = LocalDateTime.now();
        services.transactionService().create(services.securitySession().requireCurrent(),
                TransactionCommand.income(Money.parse("1000"), bankId, salaryId, now)
                        .confirmedByUser());
        services.transactionService().create(services.securitySession().requireCurrent(),
                TransactionCommand.expense(Money.parse("20"), cashId, foodId, now.minusHours(1))
                        .confirmedByUser());

        TxnEditViewModel viewModel = editViewModel();
        viewModel.startCreate();
        assertTrue(viewModel.recentCategories().stream().anyMatch(c -> c.id() == foodId),
                "支出模式下应显示支出快捷分类");

        viewModel.typeProperty().set(TxnType.INCOME);

        assertTrue(viewModel.recentCategories().stream()
                        .allMatch(c -> c.type() == CategoryType.INCOME),
                "收入模式下快捷分类必须全部是收入类，实际："
                        + viewModel.recentCategories().stream().map(Category::name).toList());
        assertTrue(viewModel.recentCategories().stream().anyMatch(c -> c.id() == salaryId),
                "收入模式下应显示收入快捷分类「工资」");
        assertTrue(viewModel.recentCategories().stream().noneMatch(c -> c.id() == foodId),
                "支出分类「买菜」不能留在收入模式的快捷项里");
    }

    @Test
    @DisplayName("记一笔：空账本时最近使用为空（不显示快捷项，而不是显示一堆占位）")
    void recentPicksAreEmptyOnFreshLedger() {
        TxnEditViewModel viewModel = editViewModel();
        viewModel.startCreate();

        assertTrue(viewModel.recentCategories().isEmpty(), "还没有账单时不应当有常用分类");
        assertTrue(viewModel.recentAccounts().isEmpty(), "还没有账单时不应当有常用账户");
    }

    @Test
    @DisplayName("记一笔：表单不完整时给出具体缺什么（而不是让用户点了保存才被拒）")
    void createFormValidation() {
        TxnEditViewModel viewModel = editViewModel();
        viewModel.startCreate();

        assertTrue(viewModel.incompleteReason().orElseThrow().contains("金额"));

        viewModel.amountProperty().set(Money.parse("68"));
        assertTrue(viewModel.incompleteReason().orElseThrow().contains("分类"));

        viewModel.categoryProperty().set(category(foodId));
        assertTrue(viewModel.incompleteReason().isEmpty(), "填齐后不应再提示");

        viewModel.typeProperty().set(TxnType.TRANSFER);
        assertTrue(viewModel.incompleteReason().orElseThrow().contains("转入账户"),
                "转账必须选转入账户");
    }

    @Test
    @DisplayName("记一笔：转支出/收入切换时清掉类型不匹配的分类，转账时不带分类（BR-205/207）")
    void typeSwitchKeepsCategoryConsistent() {
        TxnEditViewModel viewModel = editViewModel();
        viewModel.startCreate();
        viewModel.amountProperty().set(Money.parse("68"));
        viewModel.categoryProperty().set(category(foodId));

        viewModel.typeProperty().set(TxnType.INCOME);

        assertTrue(viewModel.categoryProperty().get() == null, "支出分类不能用于收入");
        assertTrue(viewModel.categories().stream()
                .allMatch(c -> c.type() == CategoryType.INCOME), "分类下拉应切换为收入分类");

        viewModel.typeProperty().set(TxnType.TRANSFER);
        assertEquals(null, viewModel.toCommand().categoryId(), "转账命令不得带分类");
        assertEquals(null, viewModel.toCommand().targetAccountId());
    }

    @Test
    @DisplayName("记一笔：保存成功后能读回，且表单被重置以便连续记账")
    void saveExpenseThenReset() {
        TxnEditViewModel viewModel = editViewModel();
        viewModel.startCreate();
        // 用余额充足的账户，使这一笔不触发"余额转负"提示（该提示由 confirmationFlowBeforeSaving 覆盖）
        fill(viewModel, Money.parse("68"), bankId, foodId, "买菜");

        SaveOutcome outcome = viewModel.save();

        assertTrue(outcome.isSaved(), outcome.describe());
        assertEquals(493_200L, services.accounts().findById(bankId).orElseThrow().balanceMinor().toMinor());
        assertTrue(viewModel.successMessage(outcome).contains("已记一笔"),
                viewModel.successMessage(outcome));
    }

    @Test
    @DisplayName("G-07：同一表单连续保存两次只产生一笔；第二次返回「已保存过」")
    void doubleSubmitOnlyCreatesOne() {
        TxnEditViewModel viewModel = editViewModel();
        viewModel.startCreate();
        fill(viewModel, Money.parse("68"), bankId, foodId, "买菜");

        SaveOutcome first = viewModel.save();
        SaveOutcome second = viewModel.save();   // 模拟用户连点两次（令牌相同）

        assertTrue(first.isSaved());
        assertTrue(second.alreadySaved(), "第二次应被识别为重复提交：" + second.describe());
        assertEquals(first.txnId(), second.txnId());
        assertEquals(1, services.txns().count(com.billing.domain.TxnQuery.all()));
        assertEquals(493_200L, services.accounts().findById(bankId).orElseThrow().balanceMinor().toMinor(),
                "余额只能被扣一次");
    }

    @Test
    @DisplayName("G-07/G-09：新建表单换新令牌（不被幂等拦住），但同样内容会被「疑似重复」提示")
    void newFormGetsNewToken() {
        TxnEditViewModel viewModel = editViewModel();
        viewModel.startCreate();
        String firstToken = viewModel.toCommand().submitToken();
        fill(viewModel, Money.parse("68"), bankId, foodId, "买菜");
        viewModel.save();

        viewModel.startCreate();
        String secondToken = viewModel.toCommand().submitToken();

        assertNotEquals(firstToken, secondToken, "新表单必须有新令牌");
        fill(viewModel, Money.parse("68"), bankId, foodId, "买菜");
        SaveOutcome second = viewModel.save();

        // 令牌不同，因此不会被"幂等"直接判为已保存；但同金额、同账户、同备注在 24 小时内
        // 本就应当被"疑似重复"提示——这是两套机制，刻意分开（G-07 负责防技术性重放，G-09 负责提示业务重复）
        assertFalse(second.alreadySaved(), "新令牌不应被判为重复提交");
        assertTrue(second.isNeedsConfirmation(), second.describe());
        assertTrue(second.warnings().stream()
                        .anyMatch(warning -> warning.kind() == SaveOutcome.Warning.Kind.DUPLICATE),
                "应给出疑似重复警示：" + second.warnings());

        assertTrue(viewModel.saveConfirmed().isSaved(), "用户确认后仍然可以记上");
        assertEquals(2, services.txns().count(com.billing.domain.TxnQuery.all()));
    }

    @Test
    @DisplayName("G-17/G-09：余额转负或疑似重复时先不写库，用户确认后才写入")
    void confirmationFlowBeforeSaving() {
        TxnEditViewModel viewModel = editViewModel();
        viewModel.startCreate();
        fill(viewModel, Money.parse("68"), cashId, foodId, "买菜");

        SaveOutcome needsConfirm = viewModel.save();

        assertTrue(needsConfirm.isNeedsConfirmation(), needsConfirm.describe());
        assertEquals(0, services.txns().count(com.billing.domain.TxnQuery.all()), "未确认前不得写库");
        assertTrue(needsConfirm.warnings().stream().anyMatch(warning ->
                        warning.kind() == SaveOutcome.Warning.Kind.NEGATIVE_BALANCE
                                || warning.kind() == SaveOutcome.Warning.Kind.ABNORMAL_AMOUNT),
                "应给出警示类型：" + needsConfirm.warnings());

        SaveOutcome confirmed = viewModel.saveConfirmed();

        assertTrue(confirmed.isSaved(), confirmed.describe());
        assertEquals(1, services.txns().count(com.billing.domain.TxnQuery.all()));
    }

    @Test
    @DisplayName("转账：两个账户同时变化，界面提示写明去向")
    void createTransfer() {
        TxnEditViewModel viewModel = editViewModel();
        viewModel.startCreate();
        viewModel.typeProperty().set(TxnType.TRANSFER);
        viewModel.amountProperty().set(Money.parse("500"));
        viewModel.accountProperty().set(account(bankId));
        viewModel.targetAccountProperty().set(account(cashId));

        SaveOutcome outcome = viewModel.save();

        assertTrue(outcome.isSaved(), outcome.describe());
        assertEquals(450_000L, services.accounts().findById(bankId).orElseThrow().balanceMinor().toMinor());
        assertEquals(50_000L, services.accounts().findById(cashId).orElseThrow().balanceMinor().toMinor());
        assertTrue(viewModel.successMessage(outcome).contains("银行卡 → 现金"),
                viewModel.successMessage(outcome));
    }

    // ================= 修改账单（P-06） =================

    @Test
    @DisplayName("修改账单：载入原值、按钮文案变为「保存修改」、保存后余额按差值调整")
    void editExistingTxn() {
        long txnId = services.transactionService().create(services.securitySession().requireCurrent(), TransactionCommand
                .expense(Money.parse("68"), bankId, foodId, LocalDateTime.now()).confirmedByUser()).txnId();
        TxnEditViewModel viewModel = editViewModel();

        viewModel.loadForEdit(txnId);

        assertTrue(viewModel.editingProperty().get());
        assertEquals("修改账单", viewModel.titleText());
        assertEquals("保存修改", viewModel.submitText());
        assertEquals(6800L, viewModel.amountProperty().get().toMinor());
        assertEquals("银行卡", viewModel.accountProperty().get().name());
        assertEquals(foodId, viewModel.categoryProperty().get().id());

        viewModel.amountProperty().set(Money.parse("100"));
        assertTrue(viewModel.save().isSaved());

        assertEquals(490_000L, services.accounts().findById(bankId).orElseThrow().balanceMinor().toMinor(),
                "5000 − 100 = 4900 元（差额调整，不是再扣一次）");
        assertEquals(10_000L, services.transactionService().require(txnId).amountMinor().toMinor());
    }

    // ================= 账单列表（P-04） =================

    @Test
    @DisplayName("账单列表：默认只看正常账单，筛选与分页联动，页脚两套口径分别标注")
    void listFiltersAndFooters() {
        insertExpense(Money.parse("68"), cashId, foodId, "买菜");
        insertExpense(Money.parse("30"), cashId, foodId, "水果");
        insertIncome(Money.parse("5000"), bankId, salaryId);
        TxnListViewModel viewModel = listViewModel();

        viewModel.reload();

        assertEquals(3, viewModel.totalCount());
        assertTrue(viewModel.footerTextProperty().get().contains("本页筛选合计"), "列表口径要标清楚");
        assertTrue(viewModel.footerTextProperty().get().contains("¥5,000.00"));
        assertTrue(viewModel.statsFooterTextProperty().get().contains("不含转账与余额调整"),
                viewModel.statsFooterTextProperty().get());
        assertEquals("第 1 / 1 页", viewModel.pageTextProperty().get());

        viewModel.typeFilterProperty().set(TxnType.EXPENSE);
        viewModel.reloadFromFirstPage();
        assertEquals(2, viewModel.totalCount(), "只看支出");
        assertEquals(1, viewModel.page());

        viewModel.typeFilterProperty().set(null);
        viewModel.accountIdProperty().set(bankId);
        viewModel.reloadFromFirstPage();
        assertEquals(1, viewModel.totalCount(), "只看银行卡");
        assertTrue(viewModel.rows().get(0).amountText().startsWith("+"), "收入显示为正号");
    }

    @Test
    @DisplayName("账单列表：作废的账单默认不出现，切换状态筛选可以找回（BR-314）")
    void listStatusFilterFindsVoided() {
        long txnId = insertExpense(Money.parse("68"), cashId, foodId, "买菜");
        TxnListViewModel viewModel = listViewModel();
        viewModel.reload();
        assertEquals(1, viewModel.totalCount());

        String message = viewModel.voidOne(txnId, "记错了");

        assertTrue(message.contains("已作废"), message);
        assertTrue(message.contains("余额已回退"), message);
        assertEquals(0, viewModel.totalCount(), "默认列表不含已作废");

        viewModel.statusFilterProperty().set(TxnListViewModel.StatusFilter.VOIDED);
        viewModel.reloadFromFirstPage();
        assertEquals(1, viewModel.totalCount());
        assertTrue(viewModel.rows().get(0).voided());
        assertEquals(0L, services.accounts().findById(cashId).orElseThrow().balanceMinor().toMinor(),
                "作废后余额回到 0");
    }

    @Test
    @DisplayName("账单列表：撤销作废后重新计入余额与统计")
    void listUnvoidRestoresBalance() {
        long txnId = insertExpense(Money.parse("68"), cashId, foodId, "买菜");
        TxnListViewModel viewModel = listViewModel();
        viewModel.reload();
        viewModel.voidOne(txnId, "记错了");

        String message = viewModel.unvoidOne(txnId);

        assertTrue(message.contains("重新计入"), message);
        assertEquals(-6800L, services.accounts().findById(cashId).orElseThrow().balanceMinor().toMinor());
    }

    @Test
    @DisplayName("账单列表：批量作废显示影响面、写入成功并保留快照（G-31）")
    void batchVoidWithImpactPreview() throws Exception {
        long first = insertExpense(Money.parse("68"), cashId, foodId, "买菜");
        long second = insertExpense(Money.parse("30"), cashId, foodId, "水果");
        TxnListViewModel viewModel = listViewModel();
        viewModel.reload();

        String impact = viewModel.describeSelection(java.util.List.of(first, second));
        assertTrue(impact.contains("2 笔"), impact);
        assertTrue(impact.contains("¥98.00"), impact);

        String message = viewModel.voidSelected(java.util.List.of(first, second), "导入错误");

        assertTrue(message.contains("已作废 2 笔"), message);
        assertTrue(message.contains("快照"), message);
        assertEquals(0, viewModel.totalCount());
        assertTrue(java.nio.file.Files.list(paths.backupDir())
                        .anyMatch(path -> path.getFileName().toString().contains("PRE_BATCH")),
                "批量作废前必须生成快照");
        assertEquals(0L, services.accounts().findById(cashId).orElseThrow().balanceMinor().toMinor(),
                "两笔都回退后余额为 0");
    }

    @Test
    @DisplayName("账单列表：批量作废需要选择与原因；已作废的会被跳过而不是报错")
    void batchVoidValidationAndSkipping() {
        long txnId = insertExpense(Money.parse("68"), cashId, foodId, "买菜");
        TxnListViewModel viewModel = listViewModel();
        viewModel.reload();

        assertThrows(com.billing.infra.ValidationException.class,
                () -> viewModel.voidSelected(java.util.List.of(), "原因"));
        assertThrows(com.billing.infra.ValidationException.class,
                () -> viewModel.voidSelected(java.util.List.of(txnId), "   "));
        // 空白原因由字段级校验拦下（它会告诉界面"是哪个字段"）
        assertThrows(com.billing.infra.ValidationException.class,
                () -> viewModel.voidOne(txnId, "   "));

        viewModel.voidOne(txnId, "重复记账");
        String again = viewModel.voidSelected(java.util.List.of(txnId), "再来一次");
        assertTrue(again.contains("跳过 1 笔"), again);
    }

    @Test
    @DisplayName("账单列表：关键词/日期/成员筛选与清空筛选")
    void listKeywordDateMemberFilters() {
        insertExpense(Money.parse("68"), cashId, foodId, "超市采购");
        insertExpense(Money.parse("30"), cashId, foodId, "地铁票");
        TxnListViewModel viewModel = listViewModel();
        viewModel.reload();

        viewModel.keywordProperty().set("超市");
        viewModel.reloadFromFirstPage();
        assertEquals(1, viewModel.totalCount());
        assertEquals("超市采购", viewModel.rows().get(0).remarkText());

        viewModel.keywordProperty().set("");
        viewModel.dateFromProperty().set(LocalDate.now().plusDays(10));
        viewModel.reloadFromFirstPage();
        assertEquals(0, viewModel.totalCount(), "未来日期区间不应匹配今天的账单");
        assertTrue(viewModel.validateFilters().isValid(), "日期顺序本身是合法的");

        viewModel.dateFromProperty().set(LocalDate.now().plusDays(10));
        viewModel.dateToProperty().set(LocalDate.now());
        assertFalse(viewModel.validateFilters().isValid(), "开始晚于结束应被拦下");

        viewModel.clearFilters();
        assertEquals(2, viewModel.totalCount());
    }

    @Test
    @DisplayName("账单列表：排序选项来自白名单，且切换排序后数据仍完整")
    void listSortOptionsAreWhitelisted() {
        insertExpense(Money.parse("68"), cashId, foodId, "买菜");
        insertExpense(Money.parse("30"), cashId, foodId, "水果");
        TxnListViewModel viewModel = listViewModel();
        viewModel.reload();

        assertEquals(6, viewModel.sortOptions().size(), "3 个字段 × 2 个方向");
        assertTrue(viewModel.sortOptions().stream()
                .allMatch(option -> viewModel.allowedSortFields().contains(option.field())));

        viewModel.sortOptionProperty().set(viewModel.sortOptions().stream()
                .filter(option -> option.field() == com.billing.domain.TxnQuery.SortField.AMOUNT
                        && !option.descending())
                .findFirst().orElseThrow());
        viewModel.reloadFromFirstPage();

        assertEquals(2, viewModel.totalCount());
        assertEquals("¥30.00", viewModel.rows().get(0).amountText().replace("-", ""));
    }

    @Test
    @DisplayName("账单列表：分页边界（超出页数不翻、筛选后回到第一页）")
    void listPagingBoundaries() {
        for (int i = 0; i < 5; i++) {
            insertExpense(Money.parse("10"), cashId, foodId, "第 " + i + " 笔");
        }
        TxnListViewModel viewModel = listViewModel();
        viewModel.setPageSize(2);
        viewModel.reload();
        assertEquals(3, viewModel.totalPages());

        viewModel.nextPage();
        assertEquals(2, viewModel.page());
        viewModel.nextPage();
        viewModel.nextPage();
        assertEquals(3, viewModel.page(), "不能翻到不存在的页");

        viewModel.previousPage();
        viewModel.reloadFromFirstPage();
        assertEquals(1, viewModel.page(), "改筛选后应回到第一页");
    }

    @Test
    @DisplayName("账单列表：作废使总页数缩水时当前页自动夹回（不得出现「第 3 / 2 页」的空白页）")
    void pageClampsWhenTotalPagesShrinkAfterVoid() {
        // 造 5 笔账单、每页 2 条 → 3 页；把第三页（只有第 5 笔）作废后，
        // 总页数缩水为 2，当前页必须夹回有效范围。
        TxnListViewModel viewModel = listViewModel();
        viewModel.setPageSize(2);
        for (int i = 0; i < 5; i++) {
            insertExpense(Money.parse("10"), cashId, foodId, "待作废 " + i);
        }
        viewModel.reload();
        assertEquals(3, viewModel.totalPages());

        viewModel.nextPage();
        viewModel.nextPage();
        assertEquals(3, viewModel.page(), "应当翻到第三页");

        List<Long> lastPageIds = viewModel.rows().stream()
                .map(TxnListViewModel.TxnRow::id).toList();
        assertEquals(1, lastPageIds.size(), "第三页应当只有 1 笔");
        viewModel.voidOne(lastPageIds.get(0), "测试：作废最后一页的账单");
        viewModel.reload();

        assertEquals(2, viewModel.totalPages(), "作废后总页数应缩水为 2");
        assertEquals(2, viewModel.page(),
                "当前页必须夹回 2——停在第 3 页会显示空白表和「第 3 / 2 页」");
        assertTrue(viewModel.pageTextProperty().get().contains("2 / 2"),
                "页脚文字应当随之更新：" + viewModel.pageTextProperty().get());
        assertFalse(viewModel.rows().isEmpty(), "夹回后的页面应当有数据");
    }

    @Test
    @DisplayName("导出取数与当前筛选一致（阶段 12 的导出复用同一批条件）")
    void exportUsesSameFilters() {
        insertExpense(Money.parse("68"), cashId, foodId, "买菜");
        insertIncome(Money.parse("5000"), bankId, salaryId);
        TxnListViewModel viewModel = listViewModel();
        viewModel.typeFilterProperty().set(TxnType.EXPENSE);
        viewModel.reloadFromFirstPage();

        assertEquals(1, viewModel.fetchAllForExport().size());
        assertEquals("买菜", viewModel.fetchAllForExport().get(0).txn().remark());
    }

    // ================= 辅助 =================

    @Test
    @DisplayName("账单列表查询失败后清空旧行并进入 ERROR，重试可恢复")
    void listClearForErrorAndRecovery() {
        services.transactionService().create(services.securitySession().requireCurrent(),
                TransactionCommand.expense(Money.parse("26.00"), cashId, foodId,
                        LocalDateTime.of(2026, 10, 2, 9, 0)).confirmedByUser());
        TxnListViewModel viewModel = listViewModel();
        viewModel.reload();
        assertFalse(viewModel.rows().isEmpty(), "正常查询后应有账单行");
        assertEquals(QueryState.SUCCESS, viewModel.state());
        Instant lastSuccess = viewModel.lastSuccessAt();

        viewModel.clearForError();

        assertTrue(viewModel.rows().isEmpty(), "失败后不得保留旧账单行");
        assertEquals(QueryState.ERROR, viewModel.state());
        assertEquals(lastSuccess, viewModel.lastSuccessAt(), "失败不得推进最后成功时间");
        assertTrue(viewModel.rangeTextProperty().get().contains("读取失败"));

        viewModel.reload();
        assertEquals(QueryState.SUCCESS, viewModel.state(), "重试成功后必须恢复 SUCCESS");
        assertFalse(viewModel.rows().isEmpty());

        viewModel.invalidate();
        assertEquals(QueryState.STALE_SNAPSHOT, viewModel.state());
        assertTrue(viewModel.rows().isEmpty());
        assertEquals(0, viewModel.totalCount());
    }

    private TxnEditViewModel editViewModel() {
        return new TxnEditViewModel(services.transactionService(), services.accountService(),
                services.categoryService(), services.memberService());
    }

    private TxnListViewModel listViewModel() {
        return new TxnListViewModel(services.transactionService(), services.accountService(),
                services.categoryService(), services.memberService());
    }

    private void fill(TxnEditViewModel viewModel, Money amount, long accountId, long categoryId,
                      String remark) {
        viewModel.amountProperty().set(amount);
        viewModel.accountProperty().set(account(accountId));
        viewModel.categoryProperty().set(category(categoryId));
        viewModel.remarkProperty().set(remark);
    }

    private Account account(long id) {
        return services.accounts().findById(id).orElseThrow();
    }

    private Category category(long id) {
        return services.categoryService().require(id);
    }

    private long insertExpense(Money amount, long accountId, long categoryId, String remark) {
        return services.transactionService().create(services.securitySession().requireCurrent(), new TransactionCommand(TxnType.EXPENSE, amount,
                accountId, null, categoryId, null, LocalDateTime.now(), remark, null, true)).txnId();
    }

    private long insertIncome(Money amount, long accountId, long categoryId) {
        return services.transactionService().create(services.securitySession().requireCurrent(), new TransactionCommand(TxnType.INCOME, amount,
                accountId, null, categoryId, null, LocalDateTime.now(), null, null, true)).txnId();
    }

    // ================= 日期与时间的严格性（V3 复查） =================

    @Test
    @DisplayName("记一笔：日期或时间非法时必须明确拦住，**不能**静默换成今天（G-48）")
    void invalidDateOrTimeIsReportedInsteadOfSilentlyReplaced() {
        TxnEditViewModel viewModel = editViewModel();
        viewModel.startCreate();
        viewModel.amountProperty().set(Money.parse("68"));
        viewModel.categoryProperty().set(category(foodId));

        // 日期清空（界面上输入 2026-02-30 时 DateField 就是这么做的：解析失败 → 值为空）
        viewModel.dateProperty().set(null);
        assertTrue(viewModel.incompleteReason().orElseThrow().contains("日期"),
                "日期为空时必须提示用户，而不是拿今天顶上");

        // 时间写成无法解析的内容
        viewModel.dateProperty().set(LocalDate.of(2026, 9, 20));
        viewModel.timeTextProperty().set("下午三点");
        assertTrue(viewModel.incompleteReason().orElseThrow().contains("时间"),
                "时间解析不了时必须提示用户，而不是悄悄用默认时间");

        // 就算绕过界面直接组装命令，也不允许兜底
        assertThrows(com.billing.infra.ValidationException.class, viewModel::toCommand);

        // 填对了就正常
        viewModel.timeTextProperty().set("14:30");
        assertTrue(viewModel.incompleteReason().isEmpty(), "日期与时间都正确时不应再提示");
        assertEquals(java.time.LocalDateTime.of(2026, 9, 20, 14, 30), viewModel.toCommand().txnTime());
    }
}
