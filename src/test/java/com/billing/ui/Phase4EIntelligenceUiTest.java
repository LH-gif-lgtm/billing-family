package com.billing.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.app.AppConfig;
import com.billing.app.AppContext;
import com.billing.app.AppPaths;
import com.billing.app.AppServices;
import com.billing.app.AppVersion;
import com.billing.app.SingleInstanceLock;
import com.billing.db.Database;
import com.billing.domain.AccountType;
import com.billing.domain.CategoryType;
import com.billing.domain.DataVisibility;
import com.billing.domain.FamilyRole;
import com.billing.domain.Money;
import com.billing.service.AccountService;
import com.billing.service.CategoryService;
import com.billing.support.TempDb;
import com.billing.ui.shell.NavItem;
import com.billing.ui.shell.PageLoader;
import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.TabPane;
import javafx.scene.layout.VBox;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * 第四阶段 E：智能财务中心 UI 的真实数据绑定与状态处理测试。
 *
 * <p>覆盖任务书八的重点：真实数据绑定、Tab 切换、预测/实际视觉区分、数据不足状态、
 * 身份切换后的敏感内容清理、授权撤销、会话过期、重复刷新、异步任务失败、
 * 主题切换、建议交互不写库。大字号与全场景截图由 {@code UiSnapshotTool} 的 E5 批次负责。
 */
class Phase4EIntelligenceUiTest {

    private static boolean toolkitAvailable;

    @TempDir
    Path temp;

    private Database database;
    private PageLoader loader;

    @BeforeAll
    static void startToolkit() {
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
            toolkitAvailable = true;
        } catch (IllegalStateException alreadyStarted) {
            Platform.runLater(() -> Platform.setImplicitExit(false));
            toolkitAvailable = true;
        } catch (Throwable noDisplay) {
            toolkitAvailable = false;
        }
    }

    @BeforeEach
    void installContext() {
        Assumptions.assumeTrue(toolkitAvailable, "当前环境无法启动 JavaFX 工具包，跳过智能中心界面测试");
        AppPaths paths = TempDb.paths(temp);
        database = Database.open(paths, AppVersion.SCHEMA_VERSION, AppVersion.VERSION);
        AppServices services = AppServices.create(database, paths, AppVersion.VERSION);
        AppContext.install(AppContext.normal(paths, AppConfig.empty(), (SingleInstanceLock) null,
                database, services));
        long identityId = services.authenticationService().identities().get(0).id();
        services.authenticationService().initializeCredential(identityId, "PIN", "482913".toCharArray());
        services.securitySession().switchTo(services.authenticationService()
                .authenticate(identityId, "482913".toCharArray()));
        loader = new PageLoader();
    }

    @AfterEach
    void closeDatabase() {
        if (database != null) {
            database.close();
        }
    }

    // ================= 数据绑定与状态区分 =================

    @Test
    @DisplayName("概览绑定真实数据：金额正确，实际/算法估算徽标并存，预测不混入实际区块")
    void overviewBindsRealAmountsWithDistinctStateChips() throws Exception {
        seedCurrentMonth("3000", "120", "45");
        Parent page = showIntelligenceCenter();

        awaitFx(() -> !vbox(page, "#overviewContent").getChildren().isEmpty(),
                "概览应在后台分析完成后渲染");
        String overviewText = textOf(page, "#overviewContent");
        assertTrue(overviewText.contains("¥3,000.00") || overviewText.contains("3,000.00"),
                "实际收入应出现在概览：" + overviewText);
        assertTrue(overviewText.contains("¥165.00") || overviewText.contains("165.00"),
                "实际支出（120+45）应出现在概览");
        assertTrue(overviewText.contains("实际"), "真实金额必须带「实际」徽标");
        assertTrue(overviewText.contains("月末预测"), "概览必须有预测区块");
        // 单月数据：预测数据不足也要明确说明，绝不能把估算写进实际
        assertTrue(overviewText.contains("暂不出预测区间") || overviewText.contains("数据不足")
                        || overviewText.contains("算法估算"),
                "预测区块要么给出估算区间、要么明确数据不足：" + overviewText);
    }

    @Test
    @DisplayName("五个标签页都可切换且各自渲染：总结页实际与预测分区展示")
    void allFiveTabsRenderAndSummarySeparatesActualFromForecast() throws Exception {
        for (int month = 4; month <= 9; month++) {
            expense(month + "-05", "100");
        }
        seedCurrentMonth("2000", "150", null);
        Parent page = showIntelligenceCenter();
        awaitFx(() -> !vbox(page, "#overviewContent").getChildren().isEmpty(), "概览渲染");
        TabPane tabs = (TabPane) page.lookup("#intelligenceTabs");

        onFx(() -> tabs.getSelectionModel().select(3));
        awaitFx(() -> !vbox(page, "#summaryContent").getChildren().isEmpty(), "总结页渲染");
        String summaryText = textOf(page, "#summaryContent");
        assertTrue(summaryText.contains("实际收支"), "总结页应有「实际」分区");
        assertTrue(summaryText.contains("月末预测"), "总结页应有「预测」分区");
        assertTrue(summaryText.contains("严格分开"), "预测分区必须写明与实际分开");
        assertTrue(summaryText.contains("¥150.00") || summaryText.contains("150.00"),
                "实际支出金额出现在总结页");

        onFx(() -> tabs.getSelectionModel().select(4));
        awaitFx(() -> !vbox(page, "#healthContent").getChildren().isEmpty(), "健康页渲染");
        String healthText = textOf(page, "#healthContent");
        assertTrue(healthText.contains("储蓄率"), "健康页应展示储蓄率指标");
        // 精修后公式在展开区：默认视图只有数值与简评，展开后才可见
        assertFalse(healthText.contains("计算公式"), "默认视图不应铺开公式长文本");
        onFx(() -> fireAllExpandToggles(page, "#healthContent"));
        awaitFx(() -> textOf(page, "#healthContent").contains("计算公式"), "展开后应显示计算公式");
        assertTrue(textOf(page, "#healthContent")
                .contains("不代表家庭真实财富状况或个人信用"), "免责声明必须在场");

        onFx(() -> tabs.getSelectionModel().select(1));
        awaitFx(() -> !vbox(page, "#riskContent").getChildren().isEmpty(), "风险页渲染");
        assertTrue(textOf(page, "#riskContent").contains("异常消费"), "风险页应有异常消费区块");

        onFx(() -> tabs.getSelectionModel().select(2));
        awaitFx(() -> !vbox(page, "#adviceContent").getChildren().isEmpty(), "建议页渲染");
        String adviceText = textOf(page, "#adviceContent");
        assertTrue(adviceText.contains("下月预算建议"), "建议页应有预算建议区块");
        assertTrue(adviceText.contains("分类推荐"), "建议页应有分类推荐区块");
    }

    @Test
    @DisplayName("空账本：各页明确显示数据不足，不出现编造的分数")
    void emptyLedgerShowsInsufficientStates() throws Exception {
        Parent page = showIntelligenceCenter();
        awaitFx(() -> !vbox(page, "#overviewContent").getChildren().isEmpty(), "概览渲染");
        String overview = textOf(page, "#overviewContent");
        assertTrue(overview.contains("数据不足") || overview.contains("没有任何计入统计"),
                "空账本概览应说明数据不足或如实为零：" + overview);

        TabPane tabs = (TabPane) page.lookup("#intelligenceTabs");
        onFx(() -> tabs.getSelectionModel().select(4));
        awaitFx(() -> !vbox(page, "#healthContent").getChildren().isEmpty(), "健康页渲染");
        String health = textOf(page, "#healthContent");
        assertTrue(health.contains("数据不足"), "空账本健康页必须整体数据不足：" + health);
        assertFalse(health.contains("储蓄率 0"), "不得把空账本说成储蓄率 0%");
    }

    @Test
    @DisplayName("展开/收起是真实交互：公式与依据默认收起，点击展开可见，再点收起隐藏")
    void expandCollapseIsARealInteraction() throws Exception {
        for (int month = 4; month <= 9; month++) {
            expense(month + "-05", "100");
        }
        seedCurrentMonth("2000", "150", null);
        Parent page = showIntelligenceCenter();
        awaitFx(() -> !vbox(page, "#overviewContent").getChildren().isEmpty(), "概览渲染");
        TabPane tabs = (TabPane) page.lookup("#intelligenceTabs");

        // 健康页：默认无公式 → 展开全部 → 公式可见 → 再点一次收起 → 公式隐藏
        onFx(() -> tabs.getSelectionModel().select(4));
        awaitFx(() -> !vbox(page, "#healthContent").getChildren().isEmpty(), "健康页渲染");
        awaitFx(() -> !textOf(page, "#healthContent").contains("计算公式"),
                "默认收起：公式不可见");
        onFx(() -> fireAllExpandToggles(page, "#healthContent"));
        awaitFx(() -> textOf(page, "#healthContent").contains("计算公式"), "展开后公式可见");
        onFx(() -> fireAllExpandToggles(page, "#healthContent"));
        awaitFx(() -> !textOf(page, "#healthContent").contains("计算公式"),
                "再次点击后收起：公式重新隐藏");

        // 建议页：预测依据（历史样本 / 预测局限）也在展开区
        onFx(() -> tabs.getSelectionModel().select(2));
        awaitFx(() -> !vbox(page, "#adviceContent").getChildren().isEmpty(), "建议页渲染");
        awaitFx(() -> !textOf(page, "#adviceContent").contains("预测局限"),
                "默认视图不铺开算法说明长文本");
        onFx(() -> fireAllExpandToggles(page, "#adviceContent"));
        awaitFx(() -> textOf(page, "#adviceContent").contains("历史样本")
                && textOf(page, "#adviceContent").contains("预测局限"), "展开后依据齐全");
    }

    @Test
    @DisplayName("概览三张核心财务卡等宽平分一行（宽屏自适应，金额不截断）")
    void overviewKpiCardsAreEqualWidth() throws Exception {
        seedCurrentMonth("3000", "120", "45");
        Parent page = showIntelligenceCenter();
        awaitFx(() -> !vbox(page, "#overviewContent").getChildren().isEmpty(), "概览渲染");
        awaitFx(() -> {
            page.applyCss();
            page.layout();
            var cards = vbox(page, "#overviewContent").lookupAll(".overview-kpi");
            if (cards.size() < 3) {
                return false;
            }
            double first = -1;
            for (javafx.scene.Node node : cards) {
                double width = node.getLayoutBounds().getWidth();
                if (first < 0) {
                    first = width;
                } else if (Math.abs(width - first) > 1.0) {
                    return false;
                }
            }
            return first > 200; // 1280 宽下每卡约 1/3 内容区，远大于 200px
        }, "三张核心财务卡应等宽平分一行（每张 >200px）");
        awaitFx(() -> textOf(page, "#overviewContent").contains("较9月")
                || textOf(page, "#overviewContent").contains("较 9 月")
                || textOf(page, "#overviewContent").contains("上月为 0"), "环比标注比较月份");
    }

    // ================= 权限与状态处理 =================

    @Test
    @DisplayName("退出登录后：全部标签页变为需要登录，且不残留任何金额")
    void loggedOutShowsBlockedPanelsWithoutAmounts() throws Exception {
        seedCurrentMonth("3000", "120", null);
        Parent page = showIntelligenceCenter();
        awaitFx(() -> !vbox(page, "#overviewContent").getChildren().isEmpty(), "概览渲染");
        assertTrue(textOf(page, "#overviewContent").contains("3,000.00"), "登录时先渲染出金额");

        onFx(() -> AppContext.current().services().securitySession().logout());
        onFx(() -> loader.controllerOf(NavItem.INTELLIGENCE)
                .filter(PageController.class::isInstance).map(PageController.class::cast)
                .ifPresent(PageController::onShow));
        awaitFx(() -> textOf(page, "#overviewContent").contains("需要登录"),
                "退出后概览应显示需要登录");
        assertFalse(textOf(page, "#overviewContent").contains("3,000.00"),
                "退出后不得残留任何金额");
    }

    @Test
    @DisplayName("成员切换：旧身份的数字被清空，新身份看到自己的口径")
    void memberSwitchClearsOldNumbersAndRendersNewIdentity() throws Exception {
        seedCurrentMonth("3000", "120", null);
        Parent page = showIntelligenceCenter();
        awaitFx(() -> textOf(page, "#overviewContent").contains("3,000.00"), "管理员数据渲染");

        var services = AppContext.current().services();
        long memberId = services.memberService().create("智能中心测试成员", null);
        long identity = services.authenticationService().registerIdentity(
                services.securitySession().currentOrNull(), memberId, FamilyRole.MEMBER);
        services.authenticationService().initializeCredential(identity, "PIN", "246810".toCharArray());
        var member = services.authenticationService().authenticate(identity, "246810".toCharArray());
        onFx(() -> services.securitySession().switchTo(member));
        onFx(() -> loader.controllerOf(NavItem.INTELLIGENCE)
                .filter(PageController.class::isInstance).map(PageController.class::cast)
                .ifPresent(PageController::onShow));

        awaitFx(() -> !textOf(page, "#overviewContent").contains("3,000.00"),
                "切换后旧金额必须消失");
        awaitFx(() -> textOf(page, "#overviewContent").contains("数据不足")
                        || textOf(page, "#overviewContent").contains("没有任何计入统计"),
                "新成员没有数据：显示数据不足而不是管理员的数字");
    }

    @Test
    @DisplayName("重复刷新：忙碌遮罩挡住并发，完成后内容只渲染一份")
    void doubleRefreshDoesNotDuplicateContent() throws Exception {
        seedCurrentMonth("3000", "120", null);
        Parent page = showIntelligenceCenter();
        awaitFx(() -> !vbox(page, "#overviewContent").getChildren().isEmpty(), "首次渲染");
        // 快速连点两次刷新：忙碌期间第二次应被忽略
        onFx(() -> {
            loader.controllerOf(NavItem.INTELLIGENCE)
                    .filter(PageController.class::isInstance).map(PageController.class::cast)
                    .map(c -> (com.billing.ui.intelligence.IntelligenceCenterController) c)
                    .ifPresent(controller -> {
                        controller.onShow();
                        controller.onShow();
                    });
        });
        awaitFx(() -> !vbox(page, "#overviewContent").getChildren().isEmpty()
                && countOccurrences(textOf(page, "#overviewContent"), "本月关键变化") >= 1,
                "刷新后内容恢复");
        awaitFx(() -> countOccurrences(textOf(page, "#overviewContent"), "本月关键变化") == 1,
                "无论刷新多少次，区块标题只出现一份");
    }

    @Test
    @DisplayName("异步任务失败：数据库关闭后刷新给出状态横幅，而不是白屏或崩溃")
    void asyncFailureShowsStateBanner() throws Exception {
        seedCurrentMonth("3000", "120", null);
        Parent page = showIntelligenceCenter();
        awaitFx(() -> !vbox(page, "#overviewContent").getChildren().isEmpty(), "首次渲染");

        database.close();
        onFx(() -> {
            loader.controllerOf(NavItem.INTELLIGENCE)
                    .filter(PageController.class::isInstance).map(PageController.class::cast)
                    .ifPresent(PageController::onShow);
            // 后台失败的兜底路径会弹模态错误框；排入关闭任务（嵌套事件循环里 runLater 仍会执行）
            for (int i = 0; i < 8; i++) {
                Platform.runLater(this::dismissAnyErrorDialog);
            }
        });
        // IntelligenceService 把数据库异常降级为各模块的 FAILED 状态——
        // UI 的正确反应是逐模块显示"暂未完成"，不崩溃、不残留旧金额
        awaitFx(() -> textOf(page, "#overviewContent").contains("暂未完成"),
                "失败后各模块应显示暂未完成的降级状态");
        assertFalse(textOf(page, "#overviewContent").contains("3,000.00"),
                "降级状态下不得残留旧金额");
        database = null; // AfterEach 不再重复关闭
    }

    @Test
    @DisplayName("授权撤销：临时授权不改变归属——管理员口径始终看不到成员私人金额")
    void revokedGrantKeepsPrivateAmountsOutOfAdminScopes() throws Exception {
        var services = AppContext.current().services();
        long memberId = services.memberService().create("授权撤销测试成员", null);
        long identity = services.authenticationService().registerIdentity(
                services.securitySession().currentOrNull(), memberId, FamilyRole.MEMBER);
        services.authenticationService().initializeCredential(identity, "PIN", "135724".toCharArray());
        var member = services.authenticationService().authenticate(identity, "135724".toCharArray());
        long account = services.familyFinanceService().createAccount(member,
                new AccountService.CreateCommand("授权撤销测试账户", AccountType.CASH,
                        Money.parse("100000"), null), DataVisibility.PRIVATE);
        long category = services.categoryService().create(new CategoryService.CreateCommand(
                "授权撤销测试分类", CategoryType.EXPENSE, null, null));
        long txnId = services.familyFinanceService().createTransaction(member,
                com.billing.service.TransactionCommand.expense(Money.parse("777"),
                        account, category, java.time.LocalDateTime.of(2026, 10, 8, 9, 0))
                        .withRemark("私人账单").confirmedByUser(), DataVisibility.PRIVATE).txnId();
        services.accessControlService().grantPrivateAccess(member,
                services.securitySession().currentOrNull().identityId(),
                com.billing.domain.SecuredResourceType.TXN, txnId);

        // 管理员的个人口径与家庭口径都不得出现这笔私人账单（临时授权不改变归属）
        Parent page = showIntelligenceCenter();
        awaitFx(() -> !vbox(page, "#overviewContent").getChildren().isEmpty(), "概览渲染");
        assertFalse(textOf(page, "#overviewContent").contains("777"),
                "管理员个人口径不得出现成员私人账单");
        onFx(() -> ((javafx.scene.control.ToggleButton) page.lookup("#btnFamilyScope")).fire());
        awaitFx(() -> textOf(page, "#overviewContent").contains("家庭公开口径")
                        || !vbox(page, "#overviewContent").getChildren().isEmpty(),
                "切到家庭口径后重渲染");
        awaitFx(() -> !textOf(page, "#overviewContent").contains("777"),
                "家庭公开口径同样不得出现私人账单");

        // 撤销授权后重新分析：依旧看不到
        services.accessControlService().revokeGrant(member,
                services.securitySession().currentOrNull().identityId());
        onFx(() -> loader.controllerOf(NavItem.INTELLIGENCE)
                .filter(PageController.class::isInstance).map(PageController.class::cast)
                .ifPresent(PageController::onShow));
        awaitFx(() -> !textOf(page, "#overviewContent").contains("777"),
                "撤销后依旧看不到");
        // 成员自己的个人口径可以看到自己的账单
        services.securitySession().switchTo(member);
        onFx(() -> loader.controllerOf(NavItem.INTELLIGENCE)
                .filter(PageController.class::isInstance).map(PageController.class::cast)
                .ifPresent(PageController::onShow));
        awaitFx(() -> textOf(page, "#overviewContent").contains("777"),
                "成员个人口径下自己的账单可见");
    }

    // ================= 建议交互安全 =================

    @Test
    @DisplayName("分类推荐交互：只出建议不写库；账单与预算数量不变")
    void categoryAdviceInteractionWritesNothing() throws Exception {
        seedCurrentMonth("500", "30", null);
        Parent page = showIntelligenceCenter();
        awaitFx(() -> !vbox(page, "#overviewContent").getChildren().isEmpty(), "概览渲染");
        TabPane tabs = (TabPane) page.lookup("#intelligenceTabs");
        onFx(() -> tabs.getSelectionModel().select(2));
        awaitFx(() -> lookupLabel(page, "获取推荐") != null, "建议页渲染");
        var services = AppContext.current().services();
        long txnsBefore = services.txns().count(com.billing.domain.TxnQuery.builder().build());
        int budgetsBefore = services.familyFinanceService()
                .analysisBudgets(services.securitySession().currentOrNull()).size();

        javafx.scene.control.TextField amount = (javafx.scene.control.TextField)
                page.lookup(".text-field");
        assertNotNull(amount, "应存在金额输入框");
        onFx(() -> {
            // 找到推荐表单的三个输入框：金额、备注（页面只有这两个 TextField）
            var fields = page.lookupAll(".text-field").stream()
                    .map(javafx.scene.control.TextField.class::cast).toList();
            fields.get(0).setText("68");
            fields.get(1).setText("总结测试咖啡");
        });
        onFx(() -> ((javafx.scene.control.Button) lookupLabel(page, "获取推荐")).fire());
        awaitFx(() -> textOf(page, "#adviceContent").contains("推荐")
                        || textOf(page, "#adviceContent").contains("不可用"),
                "推荐结果或不可用说明出现");

        assertEquals(txnsBefore, services.txns().count(com.billing.domain.TxnQuery.builder().build()),
                "推荐交互不得写账单");
        assertEquals(budgetsBefore, services.familyFinanceService()
                        .analysisBudgets(services.securitySession().currentOrNull()).size(),
                "推荐交互不得写预算");
    }

    @Test
    @DisplayName("主题切换：同一页面在深色主题下正常渲染（不建第二套样式）")
    void pageRendersUnderDarkTheme() throws Exception {
        seedCurrentMonth("3000", "120", null);
        Parent page = showIntelligenceCenter();
        awaitFx(() -> !vbox(page, "#overviewContent").getChildren().isEmpty(), "概览渲染");
        onFx(() -> {
            var scene = page.getScene() == null ? new javafx.scene.Scene(page, 1280, 800)
                    : page.getScene();
            scene.getStylesheets().clear();
            scene.getStylesheets().addAll(
                    Phase4EIntelligenceUiTest.class.getResource("/css/theme-dark.css").toExternalForm(),
                    Phase4EIntelligenceUiTest.class.getResource("/css/base.css").toExternalForm());
            page.applyCss();
            page.layout();
        });
        onFx(() -> {
            page.applyCss();
            page.layout();
        });
        assertTrue(textOf(page, "#overviewContent").contains("本月关键变化"),
                "深色主题下内容照常渲染");
    }

    // ================= 首页洞察 =================

    @Test
    @DisplayName("首页洞察：卡片出现且重复刷新不叠加（指纹复用）")
    void dashboardInsightCardAppearsOncePerState() throws Exception {
        seedCurrentMonth("3000", "120", null);
        Parent dashboard = show(NavItem.DASHBOARD);
        awaitFx(() -> lookupLabel(dashboard, "智能洞察 · 离线分析") != null,
                "洞察卡应出现在驾驶舱");
        onFx(() -> loader.controllerOf(NavItem.DASHBOARD)
                .filter(PageController.class::isInstance).map(PageController.class::cast)
                .ifPresent(PageController::onShow));
        awaitFx(() -> countInsightCards(dashboard) == 1,
                "重复 onShow 后洞察卡仍只有一张（指纹命中，不重复计算也不叠加）");
    }

    // ================= 夹具 =================

    private Parent showIntelligenceCenter() throws Exception {
        return show(NavItem.INTELLIGENCE);
    }

    private Parent showIntelligenceCenterAs(com.billing.security.AccessContext actor) throws Exception {
        Parent page = show(NavItem.INTELLIGENCE);
        onFx(() -> loader.controllerOf(NavItem.INTELLIGENCE)
                .filter(PageController.class::isInstance).map(PageController.class::cast)
                .ifPresent(PageController::onShow));
        return page;
    }

    private Parent show(NavItem item) throws Exception {
        Parent page = loadOnFxThread(loader, item);
        onFx(() -> {
            // ScrollPane 的内容要挂进 Scene 并 layout 后才进入场景图，lookup 才可达
            if (page.getScene() == null) {
                javafx.scene.Scene scene = new javafx.scene.Scene(page, 1280, 800);
                scene.getStylesheets().addAll(
                        Phase4EIntelligenceUiTest.class.getResource("/css/theme-light.css").toExternalForm(),
                        Phase4EIntelligenceUiTest.class.getResource("/css/base.css").toExternalForm());
            }
            page.applyCss();
            page.layout();
            loader.controllerOf(item)
                    .filter(PageController.class::isInstance).map(PageController.class::cast)
                    .ifPresent(PageController::onShow);
        });
        return page;
    }

    /** 给当前登录的默认成员种一笔收入 + 两笔支出（本月）。 */
    private void seedCurrentMonth(String income, String expenseA, String expenseB) {
        var services = AppContext.current().services();
        var actor = services.securitySession().currentOrNull();
        long account = services.familyFinanceService().createAccount(actor,
                new AccountService.CreateCommand("智能中心测试账户-" + System.nanoTime(),
                        AccountType.CASH, Money.parse("1000000"), null), DataVisibility.PRIVATE);
        long expenseCategory = services.categoryService().create(new CategoryService.CreateCommand(
                "智能中心测试分类", CategoryType.EXPENSE, null, null));
        long incomeCategory = services.categoryService().create(new CategoryService.CreateCommand(
                "智能中心测试收入", CategoryType.INCOME, null, null));
        if (income != null) {
            services.familyFinanceService().createTransaction(actor,
                    com.billing.service.TransactionCommand.income(Money.parse(income), account,
                            incomeCategory, java.time.LocalDateTime.of(2026, 10, 1, 9, 0))
                            .withRemark("测试收入").confirmedByUser(), DataVisibility.PRIVATE);
        }
        if (expenseA != null) {
            services.familyFinanceService().createTransaction(actor,
                    com.billing.service.TransactionCommand.expense(Money.parse(expenseA), account,
                            expenseCategory, java.time.LocalDateTime.of(2026, 10, 8, 9, 0))
                            .withRemark("测试支出A").confirmedByUser(), DataVisibility.PRIVATE);
        }
        if (expenseB != null) {
            services.familyFinanceService().createTransaction(actor,
                    com.billing.service.TransactionCommand.expense(Money.parse(expenseB), account,
                            expenseCategory, java.time.LocalDateTime.of(2026, 10, 9, 9, 0))
                            .withRemark("测试支出B").confirmedByUser(), DataVisibility.PRIVATE);
        }
    }

    private void expense(String monthDay, String amount) {
        var services = AppContext.current().services();
        var actor = services.securitySession().currentOrNull();
        long account = services.familyFinanceService().createAccount(actor,
                new AccountService.CreateCommand("历史月账户-" + System.nanoTime(),
                        AccountType.CASH, Money.parse("100000"), null), DataVisibility.PRIVATE);
        long category = services.categoryService().create(new CategoryService.CreateCommand(
                "历史月分类-" + System.nanoTime(), CategoryType.EXPENSE, null, null));
        String[] parts = monthDay.split("-");
        services.familyFinanceService().createTransaction(actor,
                com.billing.service.TransactionCommand.expense(Money.parse(amount), account,
                        category, java.time.LocalDateTime.of(2026, Integer.parseInt(parts[0]),
                                Integer.parseInt(parts[1]), 9, 0))
                        .withRemark("历史支出").confirmedByUser(), DataVisibility.PRIVATE);
    }

    /** 点击指定容器里全部展开切换按钮（真实 fire 交互）。 */
    private void fireAllExpandToggles(Parent page, String fxId) {
        vbox(page, fxId).lookupAll(".expand-toggle").stream()
                .filter(javafx.scene.control.Button.class::isInstance)
                .map(javafx.scene.control.Button.class::cast)
                .forEach(javafx.scene.control.Button::fire);
    }

    private VBox vbox(Parent root, String fxId) {
        Node node = root.lookup(fxId);
        return node instanceof VBox box ? box : null;
    }

    private String textOf(Parent root, String fxId) {
        VBox box = vbox(root, fxId);
        if (box == null) {
            return "";
        }
        StringBuilder text = new StringBuilder();
        collectText(box, text);
        return text.toString();
    }

    private void collectText(Node node, StringBuilder builder) {
        // 只采集可见内容：展开区（visible=false）里的公式/依据不算"界面上铺开的文本"
        if (!node.isVisible()) {
            return;
        }
        if (node instanceof javafx.scene.control.Labeled labeled) {
            builder.append(labeled.getText() == null ? "" : labeled.getText()).append('\n');
        }
        if (node instanceof javafx.scene.Parent parent) {
            parent.getChildrenUnmodifiable().forEach(child -> collectText(child, builder));
        }
    }

    private javafx.scene.control.Labeled lookupLabel(Parent root, String text) {
        return root.lookupAll("*").stream()
                .filter(javafx.scene.control.Labeled.class::isInstance)
                .map(javafx.scene.control.Labeled.class::cast)
                .filter(label -> text.equals(label.getText()))
                .findFirst().orElse(null);
    }

    private long countInsightCards(Parent dashboard) {
        return dashboard.lookupAll(".intelligence-insight-card").size();
    }

    /** 关闭任何正在显示的错误弹窗（renderFailure 的 UiErrors.show 是模态框）。 */
    private void dismissAnyErrorDialog() {
        javafx.stage.Window.getWindows().stream()
                .filter(window -> window.isShowing() && window.getScene() != null
                        && window.getScene().getRoot() instanceof javafx.scene.control.DialogPane)
                .map(window -> (javafx.scene.control.DialogPane) window.getScene().getRoot())
                .findFirst()
                .ifPresent(pane -> pane.getButtonTypes().stream()
                        .filter(type -> type.getButtonData()
                                == javafx.scene.control.ButtonBar.ButtonData.CANCEL_CLOSE)
                        .findFirst()
                        .map(pane::lookupButton)
                        .ifPresent(button -> ((javafx.scene.control.Button) button).fire()));
    }

    private static long countOccurrences(String text, String token) {
        long count = 0;
        int index = 0;
        while ((index = text.indexOf(token, index)) >= 0) {
            count++;
            index += token.length();
        }
        return count;
    }

    /** 等待界面线程上的条件成立（通过探针任务检查，避免直接读场景图）。 */
    private void awaitFx(java.util.function.BooleanSupplier condition, String message)
            throws InterruptedException {
        long deadline = System.currentTimeMillis() + 30_000;
        AtomicReference<Boolean> state = new AtomicReference<>(false);
        while (System.currentTimeMillis() < deadline) {
            CountDownLatch done = new CountDownLatch(1);
            Platform.runLater(() -> {
                try {
                    dismissAnyErrorDialog();
                    state.set(condition.getAsBoolean());
                } finally {
                    done.countDown();
                }
            });
            done.await(5, TimeUnit.SECONDS);
            if (Boolean.TRUE.equals(state.get())) {
                return;
            }
            Thread.sleep(80);
        }
        throw new AssertionError("等待界面条件超时：" + message);
    }

    private void onFx(Runnable action) throws Exception {
        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Platform.runLater(() -> {
            try {
                action.run();
            } catch (Throwable t) {
                failure.set(t);
            } finally {
                done.countDown();
            }
        });
        assertTrue(done.await(30, TimeUnit.SECONDS), "界面操作超时");
        if (failure.get() != null) {
            throw new AssertionError("界面操作失败：" + failure.get(), failure.get());
        }
    }

    private Parent loadOnFxThread(PageLoader loader, NavItem item) throws Exception {
        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<Parent> result = new AtomicReference<>();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Platform.runLater(() -> {
            try {
                result.set(loader.load(item));
            } catch (Throwable t) {
                failure.set(t);
            } finally {
                done.countDown();
            }
        });
        assertTrue(done.await(20, TimeUnit.SECONDS), "页面加载超时：" + item.label());
        if (failure.get() != null) {
            throw new AssertionError("页面加载失败：" + item.label(), failure.get());
        }
        return result.get();
    }
}
