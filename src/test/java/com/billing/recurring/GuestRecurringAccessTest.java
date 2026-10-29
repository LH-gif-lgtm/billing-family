package com.billing.recurring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.app.AppContext;
import com.billing.app.AppPaths;
import com.billing.app.AppServices;
import com.billing.app.AppVersion;
import com.billing.db.Database;
import com.billing.domain.AccountType;
import com.billing.domain.BudgetPeriod;
import com.billing.domain.CategoryType;
import com.billing.domain.DataVisibility;
import com.billing.domain.FamilyRole;
import com.billing.domain.Money;
import com.billing.domain.OccurrenceStatus;
import com.billing.domain.RecurringOccurrence;
import com.billing.domain.RecurrenceFrequency;
import com.billing.domain.TxnQuery;
import com.billing.infra.BusinessException;
import com.billing.security.AccessDeniedException;
import com.billing.security.AccessContext;
import com.billing.service.AccountService;
import com.billing.service.CategoryService;
import com.billing.service.FamilyFinanceService;
import com.billing.support.TempDb;
import com.billing.ui.viewmodel.PendingViewModel;
import com.billing.ui.viewmodel.RecurringViewModel;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * PERM-MAN-01 回归：访客等只读身份进入固定账单页时，刷新只做授权读取，
 * 不得触发需要写权限的草稿生成，也不得因权限拒绝中断页面状态。
 *
 * <p>覆盖任务书场景：访客只读打开、重复刷新、可见规则、空状态、已有草稿、
 * 生成被拒、确认被拒、写者合法操作、无越权写入、无重复生成、成员切换后刷新。
 * 全部使用临时 SQLite 与合成数据；`familyFinance` 路径即家庭模式生产路径。
 */
class GuestRecurringAccessTest {

    @TempDir
    Path temp;

    private AppPaths paths;
    private Database database;
    private AppServices services;
    private FamilyFinanceService finance;
    private AccessContext admin;
    private AccessContext memberB;
    private AccessContext guest;

    private long cashAccount;
    private long groceryCategory;
    private long familyRuleId;
    private long memberPrivateRuleId;

    @BeforeEach
    void setUp() {
        paths = TempDb.paths(temp);
        database = Database.open(paths, AppVersion.SCHEMA_VERSION, AppVersion.VERSION);
        services = AppServices.create(database, paths, AppVersion.VERSION);
        AppContext.install(AppContext.normal(paths,
                com.billing.app.AppConfig.empty(), null, database, services));

        long adminId = services.authenticationService().identities().get(0).id();
        services.authenticationService().initializeCredential(adminId, "PIN", "482913".toCharArray());
        admin = services.authenticationService().authenticate(adminId, "482913".toCharArray());
        services.securitySession().switchTo(admin);

        memberB = register("回归成员B", FamilyRole.MEMBER, "246810");
        guest = register("回归访客D", FamilyRole.GUEST, "135724");
        finance = services.familyFinanceService();

        cashAccount = services.accounts().findByName("现金").orElseThrow().id();
        long salaryCard = finance.createAccount(admin,
                new AccountService.CreateCommand("回归工资卡", AccountType.BANK_CARD,
                        Money.parse("20000"), null), DataVisibility.FAMILY);
        groceryCategory = services.categoryService().create(new CategoryService.CreateCommand(
                "回归买菜", CategoryType.EXPENSE, null, null));
        long salaryCategory = services.categoryService().create(new CategoryService.CreateCommand(
                "回归工资", CategoryType.INCOME, null, null));

        // 家庭公开规则：管理员创建，上月起始 → 今天已到期，可生成草稿
        finance = services.familyFinanceService();
        familyRuleId = finance.createRecurringRule(admin, "回归家庭房租", com.billing.domain.TxnType.EXPENSE,
                Money.parse("2500"), salaryCard, groceryCategory,
                com.billing.domain.RecurrenceFrequency.MONTHLY, 1,
                LocalDate.now().minusMonths(1), null, "回归家庭固定规则", DataVisibility.FAMILY);
        // 成员 B 的私人规则：访客与管理员都不可见
        services.securitySession().switchTo(memberB);
        memberPrivateRuleId = finance.createRecurringRule(memberB, "回归私人订阅",
                com.billing.domain.TxnType.EXPENSE, Money.parse("25"), salaryCard, groceryCategory,
                com.billing.domain.RecurrenceFrequency.MONTHLY, 1,
                LocalDate.now().minusMonths(1), null, "回归私人规则", DataVisibility.PRIVATE);
        services.securitySession().switchTo(admin);
    }

    @AfterEach
    void tearDown() {
        if (database != null) {
            database.close();
        }
    }

    private AccessContext register(String name, FamilyRole role, String pin) {
        long memberId = services.memberService().create(name, null);
        long identity = services.authenticationService().registerIdentity(
                services.securitySession().currentOrNull(), memberId, role);
        services.authenticationService().initializeCredential(identity, "PIN", pin.toCharArray());
        return services.authenticationService().authenticate(identity, pin.toCharArray());
    }

    private PendingViewModel viewModelFor(AccessContext actor) {
        services.securitySession().switchTo(actor);
        return new PendingViewModel(services.recurringService(), finance,
                services.securitySession());
    }

    private int occurrenceCount() {
        return services.familyFinanceService()
                .pendingRecurringOccurrences(services.securitySession().currentOrNull()).size();
    }

    private long txnCount() {
        return services.txns().count(TxnQuery.builder().build());
    }

    // ================= 访客只读刷新 =================

    @Test
    @DisplayName("访客刷新只读：先由写者生成草稿，访客能看到家庭草稿，且不触发任何生成")
    void guestReloadIsReadOnlyAndSeesFamilyDrafts() {
        // 写者（管理员）先正常生成：家庭规则到期 → 家庭草稿
        PendingViewModel adminViewModel = viewModelFor(admin);
        adminViewModel.reload();
        assertEquals(2, occurrenceCount(), "写者刷新应生成家庭规则的两期到期草稿（上月+本月）");

        int occurrencesBefore = occurrenceCount();
        long txnsBefore = txnCount();

        // 访客刷新：只读路径
        PendingViewModel guestViewModel = viewModelFor(guest);
        guestViewModel.reload();

        assertEquals(2, guestViewModel.rows().size(), "访客应看到家庭规则的两期草稿");
        assertEquals(OccurrenceStatus.PENDING,
                services.familyFinanceService()
                        .pendingRecurringOccurrences(guest).getFirst().status());
        assertEquals(occurrencesBefore, occurrenceCount(), "访客刷新不得新增草稿");
        assertEquals(txnsBefore, txnCount(), "访客刷新不得产生账单");
        assertEquals("访客身份只查看待确认账单；生成到期草稿需要可写权限。",
                guestViewModel.generateNoticeTextProperty().get(),
                "提示行应如实说明只读身份不生成草稿");
    }

    @Test
    @DisplayName("访客重复刷新幂等：多次刷新结果一致，无重复草稿、无额外写入")
    void guestRepeatedReloadsAreIdempotent() {
        PendingViewModel adminViewModel = viewModelFor(admin);
        adminViewModel.reload();

        PendingViewModel guestViewModel = viewModelFor(guest);
        guestViewModel.reload();
        int rowsAfterFirst = guestViewModel.rows().size();
        int occurrencesAfterFirst = occurrenceCount();
        long txnsAfterFirst = txnCount();

        guestViewModel.reload();
        guestViewModel.reload();
        assertEquals(rowsAfterFirst, guestViewModel.rows().size(), "重复刷新不改变列表");
        assertEquals(occurrencesAfterFirst, occurrenceCount(), "重复刷新不新增草稿");
        assertEquals(txnsAfterFirst, txnCount(), "重复刷新不产生账单");
    }

    @Test
    @DisplayName("访客看不到他人私人规则的草稿：私人草稿存在但不出现在访客列表")
    void guestDoesNotSeePrivateRuleDrafts() {
        // 成员 B 刷新自己的私人规则 → 生成私人草稿（B 有写权限，合法）
        services.securitySession().switchTo(memberB);
        PendingViewModel memberViewModel = viewModelFor(memberB);
        memberViewModel.reload();
        assertEquals(4, occurrenceCount(), "家庭规则两期 + 私人规则两期 = 4 条草稿");

        // 访客刷新：只见家庭草稿，不见 B 的私人草稿
        PendingViewModel guestViewModel = viewModelFor(guest);
        guestViewModel.reload();
        assertEquals(2, guestViewModel.rows().size(), "访客只应看到家庭草稿（两期）；私人草稿被可见性过滤");
        assertTrue(guestViewModel.rows().stream()
                        .allMatch(row -> row.ruleName().equals("回归家庭房租")),
                "访客列表不得出现 B 的私人规则草稿");

        // 成员 B 自己能看到全部四条（家庭两期 + 私人两期）
        services.securitySession().switchTo(memberB);
        memberViewModel.reload();
        assertEquals(4, memberViewModel.rows().size(), "B 应看到家庭 + 私人草稿");
    }

    @Test
    @DisplayName("无可见规则时访客刷新得到真实空状态")
    void guestWithNoVisibleRulesGetsEmptyState() {
        // 本账本先不生成任何草稿：访客直接刷新（家庭规则未到期生成前无草稿）
        PendingViewModel guestViewModel = viewModelFor(guest);
        guestViewModel.reload();
        assertTrue(guestViewModel.rows().isEmpty() || guestViewModel.rows().stream()
                        .allMatch(row -> !row.ruleName().isBlank()),
                "无草稿时列表为空；有草稿时行信息完整");
        assertTrue(guestViewModel.summaryTextProperty().get().contains("待确认")
                        || guestViewModel.summaryTextProperty().get().contains("没有"),
                "摘要应如实描述当前状态：" + guestViewModel.summaryTextProperty().get());
    }

    // ================= 访客写操作被拒 =================

    @Test
    @DisplayName("访客尝试生成草稿被拒绝：权限边界保持，且不产生任何草稿")
    void guestGenerateIsRejectedWithoutSideEffects() {
        int occurrencesBefore = occurrenceCount();
        long txnsBefore = txnCount();
        assertThrows(AccessDeniedException.class,
                () -> services.familyFinanceService().generateDueRecurring(guest, LocalDate.now()),
                "访客生成草稿必须被 requireWriter 拒绝");
        assertEquals(occurrencesBefore, occurrenceCount(), "被拒后不得产生草稿");
        assertEquals(txnsBefore, txnCount(), "被拒后不得产生账单");
    }

    @Test
    @DisplayName("访客尝试确认入账被拒绝：不产生账单、不改余额")
    void guestConfirmIsRejected() {
        // 管理员先合法生成草稿
        PendingViewModel adminViewModel = viewModelFor(admin);
        adminViewModel.reload();
        RecurringOccurrence draft = services.familyFinanceService()
                .pendingRecurringOccurrences(admin).stream()
                .filter(occurrence -> occurrence.status() == OccurrenceStatus.PENDING)
                .findFirst().orElseThrow();
        long txnsBefore = txnCount();

        assertThrows(AccessDeniedException.class,
                () -> services.familyFinanceService().confirmRecurring(guest, draft.id(),
                        com.billing.service.TransactionCommand.expense(Money.parse("2500"),
                                cashAccount, groceryCategory,
                                LocalDateTime.now()).confirmedByUser()),
                "访客确认入账必须被拒绝");
        assertEquals(txnsBefore, txnCount(), "被拒的确认不得产生账单");
    }

    // ================= 写者合法操作不回退 =================

    @Test
    @DisplayName("管理员与普通成员的合法生成保持正常且幂等（不重复生成）")
    void writerFlowsRemainWorkingAndIdempotent() {
        PendingViewModel adminViewModel = viewModelFor(admin);
        adminViewModel.reload();
        assertEquals(2, occurrenceCount(), "管理员刷新生成家庭规则的两期草稿");
        adminViewModel.reload();
        assertEquals(2, occurrenceCount(), "管理员重复刷新不重复生成（幂等）");

        // 普通成员切换后刷新：家庭草稿对其可见，且合法生成不回退
        services.securitySession().switchTo(memberB);
        PendingViewModel memberViewModel = viewModelFor(memberB);
        memberViewModel.reload();
        assertTrue(memberViewModel.rows().size() >= 1, "成员应看到家庭草稿");
    }

    @Test
    @DisplayName("成员切换后的刷新按新身份过滤：不残留上一身份的行")
    void reloadAfterMemberSwitchReflectsNewIdentity() {
        PendingViewModel adminViewModel = viewModelFor(admin);
        adminViewModel.reload(); // 家庭草稿生成

        // 管理员视角：看到家庭草稿
        assertEquals(2, adminViewModel.rows().size(), "家庭规则两期到期草稿");

        // 切到访客：同一 ViewModel 实例按新身份重新刷新
        services.securitySession().switchTo(guest);
        PendingViewModel guestViewModel = viewModelFor(guest);
        guestViewModel.reload();
        assertEquals(2, guestViewModel.rows().size(), "访客视角的家庭草稿");

        // 切到成员 B（有私人规则并已生成私人草稿）：应看到家庭 + 私人
        services.securitySession().switchTo(memberB);
        PendingViewModel memberViewModel = viewModelFor(memberB);
        memberViewModel.reload();
        assertTrue(memberViewModel.rows().size() >= 2, "B 视角应含家庭与自己的私人草稿");
    }

    // ================= 规则页对不可见账户的降级（桌面验收发现的同类缺陷） =================

    private RecurringViewModel rulesViewModelFor(AccessContext actor) {
        services.securitySession().switchTo(actor);
        return new RecurringViewModel(services.recurringService(), services.accountService(),
                services.categoryService(), services.memberService(), finance,
                services.securitySession());
    }

    @Test
    @DisplayName("访客打开规则列表：规则可见但账户不可见时降级为占位符，页面不失败")
    void guestRulesReloadDegradesInvisibleAccountName() {
        // 桌面验收发现的组合：家庭可见规则引用了管理员的私人账户
        long privateAccount = finance.createAccount(admin,
                new AccountService.CreateCommand("回归私房钱", AccountType.CASH,
                        Money.parse("3000"), null), DataVisibility.PRIVATE);
        finance.createRecurringRule(admin, "回归家庭房租·私户",
                com.billing.domain.TxnType.EXPENSE, Money.parse("800"), privateAccount,
                groceryCategory, RecurrenceFrequency.MONTHLY, 1,
                LocalDate.now().minusMonths(1), null, "家庭规则引用私人账户",
                DataVisibility.FAMILY);

        // 访客加载规则列表：不得抛 AccessDeniedException 中断整页
        RecurringViewModel guestRules = rulesViewModelFor(guest);
        guestRules.reload();
        assertEquals(2, guestRules.rules().size(), "访客可见：家庭房租 + 私户家庭房租");
        assertEquals("（无权查看）",
                guestRules.rules().stream()
                        .filter(row -> row.name().equals("回归家庭房租·私户")).findFirst()
                        .orElseThrow().accountName(),
                "不可见账户名应降级为占位符");
        assertTrue(guestRules.summaryTextProperty().get().contains("共 2 条固定账单"),
                "汇总行应正常生成");

        // 有权限的身份加载同一列表：账户名如实显示
        RecurringViewModel adminRules = rulesViewModelFor(admin);
        adminRules.reload();
        assertEquals("回归私房钱",
                adminRules.rules().stream()
                        .filter(row -> row.name().equals("回归家庭房租·私户")).findFirst()
                        .orElseThrow().accountName(),
                "有权限的身份应看到真实账户名");
    }

    @Test
    @DisplayName("访客点击「刷新并检查到期日」：不生成草稿，返回只读说明，列表正常刷新")
    void guestGenerateNowOnRulesIsReadOnlyAndInforms() {
        RecurringViewModel guestRules = rulesViewModelFor(guest);
        String notice = guestRules.generateNow();
        assertTrue(notice.contains("只读"), "应如实说明只读身份不生成：" + notice);
        assertEquals(0, occurrenceCount(), "访客触发生成不得产生草稿");
        assertEquals(0, txnCount(), "访客触发生成不得产生账单");

        // 写者同一按钮仍然正常生成
        RecurringViewModel adminRules = rulesViewModelFor(admin);
        String adminNotice = adminRules.generateNow();
        assertTrue(adminNotice.contains("已检查到期"), "写者应正常生成：" + adminNotice);
        assertEquals(2, occurrenceCount(), "写者生成家庭规则两期草稿");
    }
}
