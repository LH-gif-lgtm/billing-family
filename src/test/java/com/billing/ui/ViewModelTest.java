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
import com.billing.domain.CategoryType;
import com.billing.domain.LedgerEffects;
import com.billing.domain.Money;
import com.billing.domain.Txn;
import com.billing.infra.BusinessException;
import com.billing.support.TempDb;
import com.billing.ui.viewmodel.AccountDetailViewModel;
import com.billing.ui.viewmodel.AccountListViewModel;
import com.billing.ui.viewmodel.BalanceAdjustViewModel;
import com.billing.ui.viewmodel.CategoryViewModel;
import com.billing.ui.viewmodel.MemberViewModel;
import java.nio.file.Path;
import java.time.LocalDateTime;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * 界面视图模型测试（阶段 8）。
 *
 * <p>为什么界面逻辑要这样测：JavaFX 控件的行为依赖界面事件，自动化测试代价高且脆弱；
 * 而界面里真正可能出错的是"数据取对了没有、文案对不对、按钮该不该禁用"。
 * 把这些放进视图模型之后，它们就变成了普通的、可断言的对象——本类覆盖的正是这部分。
 */
class ViewModelTest {

    @TempDir
    Path temp;

    private AppPaths paths;
    private Database database;
    private AppServices services;
    private long cashId;
    private long bankId;
    private long foodId;
    private long meId;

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
                Money.parse("2000")));
        foodId = services.categoryService().resolveByName("买菜", CategoryType.EXPENSE).orElseThrow().id();
        meId = services.members().findDefault().orElseThrow().id();
    }

    @AfterEach
    void tearDown() {
        if (database != null) {
            database.close();
        }
    }

    // ================= 账户列表（P-08） =================

    @Test
    @DisplayName("账户列表：分行展示、总资产、汇总文案")
    void accountListLoads() {
        AccountListViewModel viewModel = new AccountListViewModel(services.accountService(),
                services.transactionService());

        viewModel.reload();

        assertEquals(2, viewModel.activeAccounts().size(), "现金 + 银行卡都是启用中");
        assertTrue(viewModel.inactiveAccounts().isEmpty());
        assertEquals("总资产 ¥2,000.00", viewModel.totalAssetsTextProperty().get());
        assertTrue(viewModel.summaryTextProperty().get().contains("共 2 个账户"));
        assertEquals("启用中", viewModel.activeAccounts().get(0).statusBadge());
    }

    @Test
    @DisplayName("账户列表：停用后进入停用分组，并可给出「为什么不能删除」")
    void accountListExplainsDeleteRestriction() {
        AccountListViewModel viewModel = new AccountListViewModel(services.accountService(),
                services.transactionService());
        long id = services.transactionService().create(services.securitySession().requireCurrent(),
                com.billing.service.TransactionCommand
                        .expense(Money.parse("68"), cashId, foodId, LocalDateTime.now())
                        .confirmedByUser()).txnId();
        assertTrue(id > 0);

        assertTrue(viewModel.deleteDisabledReason(cashId).isPresent(),
                "有账单的账户应给出不可删除的原因");
        assertTrue(viewModel.deleteDisabledReason(cashId).orElseThrow().contains("账单"),
                viewModel.deleteDisabledReason(cashId).orElseThrow());
        long unused = services.accountService().create(services.securitySession().requireCurrent(), new com.billing.service.AccountService.CreateCommand(
                "备用现金", AccountType.CASH, Money.ZERO, null));
        assertTrue(viewModel.deleteDisabledReason(unused).isEmpty(),
                "未使用且余额为 0 的账户可以删除，实际原因："
                        + viewModel.deleteDisabledReason(unused).orElse("（无）"));
        assertTrue(viewModel.deleteDisabledReason(bankId).isPresent(),
                "余额不为 0 的账户同样不能删除");

        viewModel.deactivate(bankId);
        viewModel.reload();
        assertEquals(2, viewModel.activeAccounts().size(), "现金与备用现金仍启用");
        assertEquals(1, viewModel.inactiveAccounts().size());
        assertEquals("已停用", viewModel.inactiveAccounts().get(0).statusBadge());
    }

    @Test
    @DisplayName("账户列表：停用失败时抛出业务异常（由控制器统一展示）")
    void accountListSurfacesBusinessFailure() {
        AccountListViewModel viewModel = new AccountListViewModel(services.accountService(),
                services.transactionService());
        viewModel.deactivate(bankId);

        BusinessException failure = assertThrows(BusinessException.class,
                () -> viewModel.deactivate(cashId));

        assertTrue(failure.userMessage().contains("至少要保留一个启用中"), failure.userMessage());
    }

    // ================= 账户详情（P-09） =================

    @Test
    @DisplayName("账户详情：余额构成恰好六项，合计等于余额，无一致性告警")
    void accountDetailBreakdownIsConsistent() {
        insertExpense(Money.parse("68"), cashId);
        insertIncome(Money.parse("5000"), bankId);
        AccountDetailViewModel viewModel = new AccountDetailViewModel(services.accountService(),
                services.transactionService());

        viewModel.load(cashId);

        assertEquals(6, viewModel.breakdown().size(), "初始/收入/支出/转入/转出/余额调整");
        assertEquals("-¥68.00", viewModel.computedBalanceTextProperty().get());
        assertEquals("", viewModel.consistencyWarningProperty().get(), "一致时不应有告警");
        assertEquals("现金 现金", viewModel.titleProperty().get());
        assertFalse(viewModel.transactions().isEmpty(), "该账户的流水应被列出");
    }

    @Test
    @DisplayName("账户详情：余额与流水不符时给出明确告警（而不是把差异藏起来）")
    void accountDetailWarnsOnInconsistency() {
        insertExpense(Money.parse("68"), cashId);
        services.accounts().overwriteBalance(cashId, Money.parse("999"));
        AccountDetailViewModel viewModel = new AccountDetailViewModel(services.accountService(),
                services.transactionService());

        viewModel.load(cashId);

        String warning = viewModel.consistencyWarningProperty().get();
        assertTrue(warning.contains("按流水重算"), warning);
        assertTrue(warning.contains("数据安全"), "要告诉用户去哪里处理：" + warning);
    }

    @Test
    @DisplayName("账户详情：清空后不残留上一个账户的数据")
    void accountDetailClearsOnSelectionChange() {
        AccountDetailViewModel viewModel = new AccountDetailViewModel(services.accountService(),
                services.transactionService());
        viewModel.load(cashId);

        viewModel.clear();

        assertTrue(viewModel.breakdown().isEmpty());
        assertTrue(viewModel.transactions().isEmpty());
        assertEquals("", viewModel.consistencyWarningProperty().get());
    }

    // ================= 分类管理（P-11） =================

    @Test
    @DisplayName("分类树：子分类紧跟父分类，支出在前收入在后，系统分类带标记")
    void categoryTreeFlattening() {
        CategoryViewModel viewModel = new CategoryViewModel(services.categoryService());

        viewModel.reload();

        assertEquals(66, viewModel.rows().size());
        int foodIndex = indexOf(viewModel, "餐饮");
        assertEquals("早餐", viewModel.rows().get(foodIndex + 1).name(), "子分类紧跟父分类");
        assertEquals(2, viewModel.rows().get(foodIndex + 1).level());

        CategoryViewModel.CategoryRow adjustment = viewModel.rows().stream()
                .filter(row -> row.name().equals("余额调整") && row.typeLabel().equals("支出"))
                .findFirst().orElseThrow();
        assertTrue(adjustment.badges().contains("系统"), adjustment.badges());
        assertTrue(adjustment.badges().contains("不计入统计"), adjustment.badges());
        assertTrue(adjustment.badges().contains("不显示"), adjustment.badges());
    }

    @Test
    @DisplayName("分类停用：返回影响面文案；使用中的分类会说明历史统计不受影响")
    void categoryDeactivateExplainsImpact() {
        insertExpense(Money.parse("68"), cashId);
        CategoryViewModel viewModel = new CategoryViewModel(services.categoryService());
        viewModel.reload();
        viewModel.select(foodId);
        assertTrue(viewModel.selectedUsageTextProperty().get().contains("1 笔账单"),
                viewModel.selectedUsageTextProperty().get());

        String message = viewModel.deactivate(foodId);

        assertTrue(message.contains("已停用"), message);
        assertTrue(message.contains("1 笔历史账单与统计保持不变"), message);
        assertTrue(viewModel.rows().stream().filter(row -> row.id() == foodId)
                .allMatch(row -> !row.active()));
    }

    @Test
    @DisplayName("系统分类受保护：改名与停用都被 Service 拒绝")
    void systemCategoriesAreProtected() {
        CategoryViewModel viewModel = new CategoryViewModel(services.categoryService());
        viewModel.reload();
        long adjustmentId = viewModel.rows().stream()
                .filter(row -> row.name().equals("余额调整") && row.typeLabel().equals("支出"))
                .findFirst().orElseThrow().id();

        assertThrows(BusinessException.class, () -> viewModel.rename(adjustmentId, "新名字", 0, null));
        assertThrows(BusinessException.class, () -> viewModel.deactivate(adjustmentId));
    }

    @Test
    @DisplayName("新建分类：重名时由 Service 拒绝并给出恢复建议")
    void categoryCreateRejectsDuplicate() {
        CategoryViewModel viewModel = new CategoryViewModel(services.categoryService());

        BusinessException failure = assertThrows(BusinessException.class,
                () -> viewModel.create("买菜", CategoryType.EXPENSE,
                        services.categoryService().resolveByName("餐饮", CategoryType.EXPENSE)
                                .orElseThrow().id(), null));

        assertTrue(failure.userMessage().contains("买菜"), failure.userMessage());
    }

    // ================= 家庭成员（P-12） =================

    @Test
    @DisplayName("成员列表：默认成员带标记且停用按钮不可用；账单数与成员统计一致")
    void memberListRules() {
        insertExpense(Money.parse("68"), cashId);
        MemberViewModel viewModel = new MemberViewModel(services.memberService());

        viewModel.reload();

        MemberViewModel.MemberRow me = viewModel.members().get(0);
        assertEquals("我", me.name());
        assertTrue(me.isDefault());
        assertEquals("默认成员", me.badges());
        assertFalse(me.canDeactivate(), "默认成员不可停用");

        viewModel.create("妈妈", null);
        MemberViewModel.MemberRow mom = viewModel.members().stream()
                .filter(row -> row.name().equals("妈妈")).findFirst().orElseThrow();
        assertTrue(mom.canDeactivate());

        String message = viewModel.setDefault(mom.id());
        assertTrue(message.contains("妈妈"), message);
        assertTrue(viewModel.members().stream().filter(MemberViewModel.MemberRow::isDefault)
                .allMatch(row -> row.name().equals("妈妈")));
    }

    @Test
    @DisplayName("成员停用与启用：返回提示并更新状态")
    void memberDeactivateAndActivate() {
        MemberViewModel viewModel = new MemberViewModel(services.memberService());
        viewModel.create("妈妈", null);
        long momId = viewModel.members().stream().filter(row -> row.name().equals("妈妈"))
                .findFirst().orElseThrow().id();

        assertTrue(viewModel.deactivate(momId).contains("已停用"));
        assertTrue(viewModel.members().stream().filter(row -> row.id() == momId)
                .allMatch(row -> !row.active()));
        assertTrue(viewModel.activate(momId).contains("已启用"));
    }

    // ================= 余额调整（P-10） =================

    @Test
    @DisplayName("余额调整：显示系统余额、差额预览与说明；确认后生成调整账单")
    void balanceAdjustPreviewAndConfirm() {
        insertExpense(Money.parse("68"), cashId);
        BalanceAdjustViewModel viewModel = new BalanceAdjustViewModel(services.accountService(),
                services.transactionService());

        viewModel.load(cashId);
        assertEquals("系统当前余额：-¥68.00", viewModel.systemBalanceTextProperty().get());
        assertEquals("无需调整", viewModel.deltaTextProperty().get(),
                "打开时预填当前余额，因此先显示「无需调整」");

        viewModel.actualBalanceInputProperty().set("100");
        assertEquals("+¥168.00", viewModel.deltaTextProperty().get(), "系统 -68 → 实际 100，差额 +168");
        assertTrue(viewModel.deltaHintProperty().get().contains("不计入收支统计"),
                viewModel.deltaHintProperty().get());
        assertTrue(viewModel.canConfirm());

        String message = viewModel.confirm();

        assertTrue(message.contains("余额调整"), message);
        assertEquals(10_000L, services.accounts().findById(cashId).orElseThrow()
                .balanceMinor().toMinor(), "余额被调整到 100 元");
    }

    @Test
    @DisplayName("余额调整：输入非法时不能确认并给出原因；实际余额一致时提示无需调整")
    void balanceAdjustValidation() {
        BalanceAdjustViewModel viewModel = new BalanceAdjustViewModel(services.accountService(),
                services.transactionService());
        viewModel.load(bankId);

        viewModel.actualBalanceInputProperty().set("abc");
        assertFalse(viewModel.canConfirm());
        assertTrue(viewModel.errorTextProperty().get().contains("abc"), viewModel.errorTextProperty().get());

        viewModel.actualBalanceInputProperty().set("2000");
        assertEquals("无需调整", viewModel.deltaTextProperty().get());
        assertTrue(viewModel.deltaHintProperty().get().contains("不会有任何变化"),
                viewModel.deltaHintProperty().get());

        // 实际上一致时确认会被 Service 拒绝（差额为 0），因此不会产生多余的调整账单
        assertThrows(BusinessException.class, viewModel::confirm);
    }

    // ================= 辅助 =================

    private int indexOf(CategoryViewModel viewModel, String name) {
        for (int i = 0; i < viewModel.rows().size(); i++) {
            if (viewModel.rows().get(i).name().equals(name)
                    && viewModel.rows().get(i).level() == 1) {
                return i;
            }
        }
        return -1;
    }

    private void insertExpense(Money amount, long accountId) {
        insertWithEffects(Txn.expense(amount, accountId, foodId, LocalDateTime.now())
                .withMember(meId));
    }

    private void insertIncome(Money amount, long accountId) {
        long salary = services.categoryService()
                .resolveByName("工资", CategoryType.INCOME).orElseThrow().id();
        insertWithEffects(Txn.income(amount, accountId, salary, LocalDateTime.now()));
    }

    private void insertWithEffects(Txn txn) {
        long id = services.transactionService()
                .create(services.securitySession().requireCurrent(), new com.billing.service.TransactionCommand(txn.txnType(), txn.amountMinor(),
                        txn.accountId(), null, txn.categoryId(), txn.memberId(), txn.txnTime(),
                        txn.remark(), null, true))
                .txnId();
        assertTrue(id > 0, "测试数据写入失败");
    }
}
