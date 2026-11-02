package com.billing.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;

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
import com.billing.ui.shell.ThemeManager;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.Consumer;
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
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-10-20T08:00:00Z"),
            ZoneId.of("Asia/Shanghai"));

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
        AppServices services = AppServices.create(database, paths, AppVersion.VERSION, CLOCK);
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
        long grantId = services.accessControlService().grantPrivateAccess(member,
                services.securitySession().currentOrNull().identityId(),
                com.billing.domain.SecuredResourceType.TXN, txnId);
        var grantee = services.securitySession().currentOrNull();
        services.accessControlService().requireView(grantee,
                com.billing.domain.SecuredResourceType.TXN, txnId);
        var grantedList = services.familyFinanceService().transactions(grantee,
                com.billing.domain.TxnQuery.builder().includeVoided(true).pageSize(500).build());
        assertTrue(grantedList.items().stream().anyMatch(view -> view.txn().id() == txnId),
                "授权生效后，账单列表必须包含被授权的私人账单");
        var grantedReport = new com.billing.ui.viewmodel.ReportViewModel(
                services.familyFinanceService(), services.categoryService(),
                services.securitySession());
        grantedReport.selectMonth("2026-10");
        assertTrue(grantedReport.totalsTextProperty().get().contains("777.00"),
                "授权生效后，报表必须计入被授权的私人支出：" + grantedReport.totalsTextProperty().get());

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
        services.accessControlService().revokeGrant(member, grantId);
        assertThrows(com.billing.security.AccessDeniedException.class, () ->
                services.accessControlService().requireView(grantee,
                        com.billing.domain.SecuredResourceType.TXN, txnId),
                "撤销必须使用真实 grantId，并且授权链立即拒绝读取原交易");
        assertThrows(com.billing.security.AccessDeniedException.class, () ->
                services.familyFinanceService().transaction(grantee, txnId),
                "撤销后账单详情必须立即拒绝");
        var revokedList = services.familyFinanceService().transactions(grantee,
                com.billing.domain.TxnQuery.builder().includeVoided(true).pageSize(500).build());
        assertTrue(revokedList.items().stream().noneMatch(view -> view.txn().id() == txnId),
                "撤销后账单列表必须立即移除该账单（不得命中旧缓存）");
        var revokedReport = new com.billing.ui.viewmodel.ReportViewModel(
                services.familyFinanceService(), services.categoryService(),
                services.securitySession());
        revokedReport.selectMonth("2026-10");
        assertFalse(revokedReport.totalsTextProperty().get().contains("777.00"),
                "撤销后报表必须立即排除该账单：" + revokedReport.totalsTextProperty().get());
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

        onFx(() -> {
            var fields = page.lookupAll(".text-field").stream()
                    .map(javafx.scene.control.TextField.class::cast).toList();
            fields.stream().filter(field -> field.getPromptText().startsWith("金额"))
                    .findFirst().orElseThrow().setText("68");
            fields.stream().filter(field -> field.getPromptText().startsWith("备注"))
                    .findFirst().orElseThrow().setText("总结测试咖啡");
        });
        onFx(() -> ((javafx.scene.control.Button) lookupLabel(page, "获取推荐")).fire());
        awaitFx(() -> !page.lookup("#loadingOverlay").isVisible()
                        && !vbox(page, "#categoryRecommendationResult").getChildren().isEmpty(),
                "必须等待真实后台推荐返回，不能用静态标题里的推荐二字判定成功");
        assertFalse(textOf(page, "#categoryRecommendationResult").contains("金额无法识别"));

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
        onFx(() -> {
            var refresh = (javafx.scene.control.Button) page.lookup("#btnRefresh");
            var text = (javafx.scene.text.Text) refresh.lookup(".text");
            var foreground = (javafx.scene.paint.Color) text.getFill();
            var background = (javafx.scene.paint.Color) refresh.getBackground()
                    .getFills().getFirst().getFill();
            double first = relativeLuminance(foreground);
            double second = relativeLuminance(background);
            double contrast = (Math.max(first, second) + 0.05) / (Math.min(first, second) + 0.05);
            assertTrue(contrast >= 4.5, "深色主题真实按钮文本对比度应≥4.5，实际=" + contrast);
        });
    }

    private static double relativeLuminance(javafx.scene.paint.Color color) {
        double[] channels = {color.getRed(), color.getGreen(), color.getBlue()};
        for (int i = 0; i < channels.length; i++) {
            channels[i] = channels[i] <= 0.04045 ? channels[i] / 12.92
                    : Math.pow((channels[i] + 0.055) / 1.055, 2.4);
        }
        return channels[0] * 0.2126 + channels[1] * 0.7152 + channels[2] * 0.0722;
    }

    // ================= 首页洞察 =================

    @Test
    @DisplayName("首页洞察：卡片出现且重复刷新不叠加（在途合并）")
    void dashboardInsightCardAppearsOncePerState() throws Exception {
        seedCurrentMonth("3000", "120", null);
        Parent dashboard = show(NavItem.DASHBOARD);
        awaitFx(() -> lookupLabel(dashboard, "智能洞察 · 离线分析") != null,
                "洞察卡应出现在驾驶舱");
        onFx(() -> loader.controllerOf(NavItem.DASHBOARD)
                .filter(PageController.class::isInstance).map(PageController.class::cast)
                .ifPresent(PageController::onShow));
        awaitFx(() -> countInsightCards(dashboard) == 1,
                "重复 onShow 后洞察卡仍只有一张，不保留过期完成结果缓存");
    }

    @Test
    @DisplayName("首页异步洞察入口：浅色常态和悬停的真实文字对比度均至少4.5")
    void dashboardInsightEntryTextIsReadableInLightThemeAndHover() throws Exception {
        assertDashboardInsightEntryContrast("LIGHT");
    }

    @Test
    @DisplayName("首页异步洞察入口：深色常态和悬停的真实文字对比度均至少4.5")
    void dashboardInsightEntryTextIsReadableInDarkThemeAndHover() throws Exception {
        assertDashboardInsightEntryContrast("DARK");
    }

    private void assertDashboardInsightEntryContrast(String theme) throws Exception {
        seedCurrentMonth("3000", "120", null);
        Parent dashboard = show(NavItem.DASHBOARD);
        onFx(() -> {
            dashboard.getScene().getStylesheets().setAll(
                    Phase4EIntelligenceUiTest.class.getResource("/css/theme-" + theme.toLowerCase(java.util.Locale.ROOT)
                            + ".css").toExternalForm(),
                    Phase4EIntelligenceUiTest.class.getResource("/css/base.css").toExternalForm());
            dashboard.applyCss();
            dashboard.layout();
        });
        javafx.scene.control.Button button = awaitDashboardInsightEntry(dashboard);
        onFx(() -> {
            assertEquals("进入智能财务中心", button.getText());
            assertFalse(button.isDisabled());
            dashboard.applyCss();
            dashboard.layout();
            javafx.scene.paint.Color normalBackground = opaqueBackground(button);
            assertRenderedButtonContrast(button, theme + " 常态");
            button.pseudoClassStateChanged(javafx.css.PseudoClass.getPseudoClass("hover"), true);
            try {
                dashboard.applyCss();
                dashboard.layout();
                assertTrue(button.getPseudoClassStates().contains(javafx.css.PseudoClass.getPseudoClass("hover")));
                assertFalse(normalBackground.equals(opaqueBackground(button)), "悬停规则必须实际改变按钮底色");
                assertRenderedButtonContrast(button, theme + " 悬停");
            } finally {
                button.pseudoClassStateChanged(javafx.css.PseudoClass.getPseudoClass("hover"), false);
                dashboard.applyCss();
            }
        });
    }

    /** Observe the actual asynchronous card insertion; elapsed time alone never counts as readiness. */
    private javafx.scene.control.Button awaitDashboardInsightEntry(Parent dashboard) throws Exception {
        CountDownLatch ready = new CountDownLatch(1);
        AtomicReference<javafx.scene.control.Button> entry = new AtomicReference<>();
        AtomicReference<javafx.scene.layout.HBox> paneRef = new AtomicReference<>();
        AtomicReference<javafx.collections.ListChangeListener<Node>> listenerRef = new AtomicReference<>();
        onFx(() -> {
            var pane = (javafx.scene.layout.HBox) dashboard.lookup("#insightPane");
            assertNotNull(pane, "首页必须包含智能洞察容器");
            paneRef.set(pane);
            Runnable inspect = () -> {
                var card = pane.lookup(".intelligence-insight-card");
                if (pane.isVisible() && card instanceof Parent parent
                        && parent.lookup(".ghost-button") instanceof javafx.scene.control.Button button) {
                    entry.set(button);
                    ready.countDown();
                }
            };
            javafx.collections.ListChangeListener<Node> listener = change -> Platform.runLater(inspect);
            listenerRef.set(listener);
            pane.getChildren().addListener(listener);
            inspect.run();
        });
        try {
            assertTrue(ready.await(30, TimeUnit.SECONDS), "必须等待真实异步洞察入口生成后再测颜色");
        } finally {
            onFx(() -> paneRef.get().getChildren().removeListener(listenerRef.get()));
        }
        return entry.get();
    }

    private void assertRenderedButtonContrast(javafx.scene.control.Button button, String state) {
        Node rendered = button.lookup(".text");
        assertTrue(rendered instanceof javafx.scene.text.Text, state + " 必须存在真实Button皮肤文字节点");
        var text = (javafx.scene.text.Text) rendered;
        assertEquals(button.getText(), text.getText(), "必须检查入口本身的文字，而不是其他标签");
        assertTrue(text.getFill() instanceof javafx.scene.paint.Color);
        var foreground = (javafx.scene.paint.Color) text.getFill();
        var background = opaqueBackground(button);
        double first = relativeLuminance(foreground);
        double second = relativeLuminance(background);
        double contrast = (Math.max(first, second) + 0.05) / (Math.min(first, second) + 0.05);
        assertTrue(contrast >= 4.5, state + " 真实文字对比度必须≥4.5，实际=" + contrast);
    }

    private javafx.scene.paint.Color opaqueBackground(Node node) {
        for (Node current = node; current != null; current = current.getParent()) {
            if (current instanceof javafx.scene.layout.Region region && region.getBackground() != null) {
                for (var fill : region.getBackground().getFills()) {
                    if (fill.getFill() instanceof javafx.scene.paint.Color color && color.getOpacity() >= 0.99) {
                        return color;
                    }
                }
            }
        }
        throw new AssertionError("找不到按钮实际不透明背景，不能跳过对比度断言");
    }

    @Test
    @DisplayName("冷启动首查：不预热服务也能生成可靠预测，连续三次结果一致")
    void coldStartFirstForecastDoesNotNeedASecondRefresh() throws Exception {
        seedForecastHistory();
        Parent page = showIntelligenceCenter();
        awaitFx(() -> textOf(page, "#overviewContent").contains("月底总支出预测"), "首查预测完成");
        String first = textOf(page, "#overviewContent");
        assertFalse(first.contains("暂不出预测区间"), "六个完整历史月的首查不能误报样本不足");
        for (int refresh = 0; refresh < 2; refresh++) {
            onFx(() -> controller().onShow());
            awaitFx(() -> textOf(page, "#overviewContent").contains("月底总支出预测"), "再次预测完成");
            assertEquals(first, textOf(page, "#overviewContent"));
        }
    }

    @Test
    @DisplayName("完成回调乱序：新成员结果先显示后，旧成员结果不能覆盖")
    void completedOldIdentityCallbackCannotOverwriteNewIdentity() throws Exception {
        seedCurrentMonth("3000", "120", null);
        ConcurrentLinkedQueue<Runnable> completions = new ConcurrentLinkedQueue<>();
        Parent page = showWithHeldCompletions(completions);
        awaitCompletion(completions, 1);
        Runnable oldIdentity = completions.remove();
        var services = AppContext.current().services();
        var member = registerMember("乱序回调成员");
        onFx(() -> {
            services.securitySession().switchTo(member);
            controller().onShow();
        });
        awaitCompletion(completions, 1);
        onFx(completions.remove());
        String newIdentityText = textOf(page, "#overviewContent");
        assertFalse(newIdentityText.contains("3,000.00"));
        onFx(oldIdentity);
        assertEquals(newIdentityText, textOf(page, "#overviewContent"), "过期回调必须被丢弃");
        assertFalse(textOf(page, "#riskContent").contains("3,000.00"));
    }

    @Test
    @DisplayName("已完成但未渲染的回调遇到退出：五页持续无敏感金额")
    void logoutBetweenComputeAndRenderDiscardsEveryPanel() throws Exception {
        seedCurrentMonth("3000", "120", null);
        ConcurrentLinkedQueue<Runnable> completions = new ConcurrentLinkedQueue<>();
        Parent page = showWithHeldCompletions(completions);
        awaitCompletion(completions, 1);
        onFx(() -> {
            AppContext.current().services().securitySession().logout();
            controller().onShow();
        });
        onFx(completions.remove());
        for (String content : java.util.List.of("#overviewContent", "#riskContent", "#adviceContent",
                "#summaryContent", "#healthContent")) {
            assertTrue(textOf(page, content).contains("需要登录"));
            assertFalse(textOf(page, content).contains("3,000.00"));
        }
    }

    @Test
    @DisplayName("账单在计算完成后作废：待渲染结果失效，不保留旧金额")
    void mutationBetweenComputeAndRenderInvalidatesTheCompletedSnapshot() throws Exception {
        seedCurrentMonth("3000", "120", null);
        ConcurrentLinkedQueue<Runnable> completions = new ConcurrentLinkedQueue<>();
        Parent page = showWithHeldCompletions(completions);
        awaitCompletion(completions, 1);
        var services = AppContext.current().services();
        var actor = services.securitySession().currentOrNull();
        long expenseId = services.txns().search(com.billing.domain.TxnQuery.builder().build())
                .items().stream().filter(row -> row.txn().txnType() == com.billing.domain.TxnType.EXPENSE)
                .findFirst().orElseThrow().txn().id();
        services.familyFinanceService().voidTransaction(actor, expenseId, "隔离验收作废");
        onFx(completions.remove());
        assertTrue(stateText(page).contains("失效"));
        assertFalse(textOf(page, "#overviewContent").contains("120.00"));
        assertFalse(textOf(page, "#overviewContent").contains("3,000.00"));
    }

    @Test
    @DisplayName("家庭公开授权在回调前收回：家庭分析旧金额不能展示")
    void familyVisibilityRevokedBeforeRenderInvalidatesSensitiveSnapshot() throws Exception {
        var services = AppContext.current().services();
        var actor = services.securitySession().currentOrNull();
        long account = services.familyFinanceService().createAccount(actor,
                new AccountService.CreateCommand("撤回公开测试账户", AccountType.CASH,
                        Money.parse("10000"), null), DataVisibility.PRIVATE);
        long category = services.categoryService().create(new CategoryService.CreateCommand(
                "撤回公开测试分类", CategoryType.EXPENSE, null, null));
        long txn = services.familyFinanceService().createTransaction(actor,
                com.billing.service.TransactionCommand.expense(Money.parse("789"), account, category,
                        java.time.LocalDateTime.of(2026, 10, 8, 9, 0)).withRemark("撤回公开")
                        .confirmedByUser(), DataVisibility.FAMILY).txnId();
        Parent page = showIntelligenceCenter();
        awaitFx(() -> !vbox(page, "#overviewContent").getChildren().isEmpty(), "个人初始页加载");
        ConcurrentLinkedQueue<Runnable> completions = new ConcurrentLinkedQueue<>();
        onFx(() -> {
            setReflectedField(controller(), "completionDispatcher", (Consumer<Runnable>) completions::add);
            ((javafx.scene.control.ToggleButton) page.lookup("#btnFamilyScope")).fire();
        });
        awaitCompletion(completions, 1);
        services.familyFinanceService().changeVisibility(actor,
                com.billing.domain.SecuredResourceType.TXN, txn, DataVisibility.PRIVATE);
        onFx(completions.remove());
        assertTrue(stateText(page).contains("失效"));
        assertFalse(textOf(page, "#overviewContent").contains("789.00"));
        assertFalse(textOf(page, "#summaryContent").contains("789.00"));
    }

    @Test
    @DisplayName("风险不可用状态：样本不足、无权限与过期均不得显示无风险")
    void unavailableRiskStatusesNeverBecomeANormalZeroRiskConclusion() throws Exception {
        Parent page = showIntelligenceCenter();
        awaitFx(() -> !vbox(page, "#overviewContent").getChildren().isEmpty(), "空数据加载完成");
        var actor = AppContext.current().services().securitySession().currentOrNull();
        var scope = new com.billing.intelligence.model.AnalysisScope(actor.identityId(),
                actor.householdId(), actor.memberId(), com.billing.domain.DateRange.ofMonth("2026-10"),
                java.util.Set.of(com.billing.domain.TxnType.EXPENSE));
        for (var status : java.util.List.of(com.billing.intelligence.model.AnalysisStatus.INSUFFICIENT_DATA,
                com.billing.intelligence.model.AnalysisStatus.NO_PERMISSION,
                com.billing.intelligence.model.AnalysisStatus.STALE,
                com.billing.intelligence.model.AnalysisStatus.FAILED)) {
            var risks = new com.billing.intelligence.model.Phase4BRiskAnalysis(
                    com.billing.intelligence.model.AnalysisResult.unavailable(
                            com.billing.intelligence.model.AnalysisType.ANOMALY_CONSUMPTION,
                            scope, java.time.LocalDateTime.now(CLOCK), "test", status, "当前不可判断"),
                    com.billing.intelligence.model.AnalysisResult.unavailable(
                            com.billing.intelligence.model.AnalysisType.SUSPECTED_DUPLICATE,
                            scope, java.time.LocalDateTime.now(CLOCK), "test", status, "当前不可判断"),
                    com.billing.intelligence.model.AnalysisResult.unavailable(
                            com.billing.intelligence.model.AnalysisType.RECURRING_EXPENSE,
                            scope, java.time.LocalDateTime.now(CLOCK), "test", status, "当前不可判断"));
            onFx(() -> {
                try {
                    var method = controller().getClass().getDeclaredMethod("riskOverviewCard",
                            com.billing.intelligence.model.Phase4BRiskAnalysis.class);
                    method.setAccessible(true);
                    var card = (Node) method.invoke(controller(), risks);
                    StringBuilder text = new StringBuilder();
                    collectText(card, text);
                    assertFalse(text.toString().contains("无风险发现"), status.name());
                    assertFalse(text.toString().contains("未发现风险"), status.name());
                } catch (ReflectiveOperationException e) {
                    throw new AssertionError(e);
                }
            });
        }
    }

    @Test
    @DisplayName("首页：账单数量不变的金额编辑也必须刷新洞察")
    void dashboardRefreshRecomputesAfterAmountEditWithoutChangingCount() throws Exception {
        long first = seedDashboardDuplicate();
        var services = AppContext.current().services();
        Parent dashboard = show(NavItem.DASHBOARD);
        awaitFx(() -> insightText(dashboard).contains("1 条异常消费 / 疑似重复扣款提醒"), "首页出现真实重复提醒");
        long before = services.txns().count(com.billing.domain.TxnQuery.builder().build());
        changeTransactionAmount(first, "20");
        assertEquals(before, services.txns().count(com.billing.domain.TxnQuery.builder().build()));
        onFx(() -> dashboardController().onShow());
        awaitFx(() -> !insightText(dashboard).isBlank()
                && !insightText(dashboard).contains("1 条异常消费 / 疑似重复扣款提醒"),
                "金额编辑后不能复用只有账单数的旧缓存");
        assertEquals(1, countInsightCards(dashboard));
    }

    @Test
    @DisplayName("首页：已完成洞察在展示前发生编辑，必须拒绝旧提醒")
    void dashboardCompletedCallbackRejectsDataChangeBeforeRender() throws Exception {
        long first = seedDashboardDuplicate();
        ConcurrentLinkedQueue<Runnable> completions = new ConcurrentLinkedQueue<>();
        Parent dashboard = showDashboardWithHeldCompletions(completions);
        awaitCompletion(completions, 1);
        changeTransactionAmount(first, "20");
        onFx(completions.remove());
        assertTrue(insightText(dashboard).contains("数据或授权已变化"));
        assertFalse(insightText(dashboard).contains("1 条异常消费 / 疑似重复扣款提醒"));
    }

    @Test
    @DisplayName("首页：新成员回调先展示，旧成员延迟回调不能恢复风险数量")
    void dashboardOldMemberCallbackCannotReplaceNewMembersInsight() throws Exception {
        seedDashboardDuplicate();
        ConcurrentLinkedQueue<Runnable> completions = new ConcurrentLinkedQueue<>();
        Parent dashboard = showDashboardWithHeldCompletions(completions);
        awaitCompletion(completions, 1);
        Runnable oldCallback = completions.remove();
        var member = registerMember("首页回调新成员");
        onFx(() -> {
            AppContext.current().services().securitySession().switchTo(member);
            dashboardController().onShow();
        });
        awaitCompletion(completions, 1);
        onFx(completions.remove());
        String newInsight = insightText(dashboard);
        assertFalse(newInsight.isBlank());
        assertFalse(newInsight.contains("1 条异常消费 / 疑似重复扣款提醒"));
        onFx(oldCallback);
        assertEquals(newInsight, insightText(dashboard));
    }

    @Test
    @DisplayName("首页：退出清理在途洞察，旧回调不能恢复敏感内容")
    void dashboardLogoutClearsPendingInsightAndRejectsItsCallback() throws Exception {
        seedDashboardDuplicate();
        ConcurrentLinkedQueue<Runnable> completions = new ConcurrentLinkedQueue<>();
        Parent dashboard = showDashboardWithHeldCompletions(completions);
        awaitCompletion(completions, 1);
        onFx(() -> {
            AppContext.current().services().securitySession().logout();
            dashboardController().onShow();
        });
        onFx(completions.remove());
        assertTrue(insightText(dashboard).isBlank());
        assertEquals(0, countInsightCards(dashboard));
    }

    @Test
    @DisplayName("同一请求在途重复刷新合并，五标签快速切换不额外分析")
    void pendingRefreshAndFastTabSwitchesCoalesce() throws Exception {
        seedCurrentMonth("3000", "120", null);
        ConcurrentLinkedQueue<Runnable> completions = new ConcurrentLinkedQueue<>();
        Parent page = showWithHeldCompletions(completions);
        Object firstRequest = reflectedField(controller(), "activeRequest");
        onFx(() -> {
            TabPane tabs = (TabPane) page.lookup("#intelligenceTabs");
            for (int repeat = 0; repeat < 5; repeat++) {
                controller().onShow();
                for (int tab = 0; tab < 5; tab++) {
                    tabs.getSelectionModel().select(tab);
                }
            }
        });
        assertEquals(firstRequest, reflectedField(controller(), "activeRequest"));
        awaitCompletion(completions, 1);
        assertEquals(1, completions.size(), "同一在途状态只能提交一次真实后台任务");
        onFx(completions.remove());
        assertEquals(1, countOccurrences(textOf(page, "#overviewContent"), "本月关键变化"));
    }

    @Test
    @DisplayName("风险口径：个人重复交易不能进入家庭公开标签，家庭重复不能进入个人标签")
    void riskFindingsRespectTheSelectedPersonalOrFamilyScope() throws Exception {
        var services = AppContext.current().services();
        var actor = services.securitySession().currentOrNull();
        long account = services.familyFinanceService().createAccount(actor,
                new AccountService.CreateCommand("风险口径测试账户", AccountType.CASH,
                        Money.parse("10000"), null), DataVisibility.PRIVATE);
        long category = services.categoryService().create(new CategoryService.CreateCommand(
                "风险口径测试分类", CategoryType.EXPENSE, null, null));
        long personal = duplicatePair(actor, account, category, DataVisibility.PRIVATE, "私密重复");
        long family = duplicatePair(actor, account, category, DataVisibility.FAMILY, "家庭重复");
        Parent page = showIntelligenceCenter();
        awaitFx(() -> !vbox(page, "#riskContent").getChildren().isEmpty(), "个人风险渲染");
        assertTrue(textOf(page, "#riskContent").contains("账单 #" + personal));
        assertFalse(textOf(page, "#riskContent").contains("账单 #" + family));
        onFx(() -> ((javafx.scene.control.ToggleButton) page.lookup("#btnFamilyScope")).fire());
        awaitFx(() -> textOf(page, "#riskContent").contains("账单 #" + family), "家庭风险渲染");
        assertFalse(textOf(page, "#riskContent").contains("账单 #" + personal));
    }

    @Test
    @DisplayName("金额与大字号：实际内容宽1040时关键金额完整、类型中文、按钮仍可操作")
    void largeFontAtRealisticContentWidthRetainsAmountsAndChineseTypes() throws Exception {
        seedCurrentMonth("99999999.99", "120", null);
        Parent page = showIntelligenceCenter();
        awaitFx(() -> !vbox(page, "#overviewContent").getChildren().isEmpty(), "大金额渲染");
        onFx(() -> {
            page.setStyle("-fx-font-size: 19.5px;");
            ThemeManager.updateFontScaleStyleClass(page, 1.5);
            ((javafx.scene.layout.Region) page).setPrefSize(1040, 600);
            page.resize(1040, 600);
            page.applyCss();
            page.layout();
            assertTrue(textOf(page, "#overviewContent").contains("99,999,999.99"));
            TabPane tabs = (TabPane) page.lookup("#intelligenceTabs");
            tabs.getSelectionModel().select(2);
            page.applyCss();
            page.layout();
            var combo = page.lookupAll(".combo-box").stream()
                    .filter(javafx.scene.control.ComboBox.class::isInstance)
                    .map(javafx.scene.control.ComboBox.class::cast).findFirst().orElseThrow();
            @SuppressWarnings("unchecked")
            javafx.scene.control.ComboBox<com.billing.domain.TxnType> types = combo;
            assertNotNull(types.getConverter(), "交易类型需要中文转换器");
            assertEquals("支出", types.getConverter().toString(com.billing.domain.TxnType.EXPENSE));
            assertEquals("收入", types.getConverter().toString(com.billing.domain.TxnType.INCOME));
            Node refresh = page.lookup("#btnRefresh");
            var bounds = refresh.localToScene(refresh.getBoundsInLocal());
            assertTrue(bounds.getMinX() >= 0 && bounds.getMaxX() <= page.getScene().getWidth());
            assertFalse(refresh.isDisabled());
        });
    }

    private com.billing.ui.intelligence.IntelligenceCenterController controller() {
        return (com.billing.ui.intelligence.IntelligenceCenterController)
                loader.controllerOf(NavItem.INTELLIGENCE).orElseThrow();
    }

    private com.billing.ui.dashboard.DashboardController dashboardController() {
        return (com.billing.ui.dashboard.DashboardController)
                loader.controllerOf(NavItem.DASHBOARD).orElseThrow();
    }

    private Parent showDashboardWithHeldCompletions(ConcurrentLinkedQueue<Runnable> completions)
            throws Exception {
        loadOnFxThread(loader, NavItem.DASHBOARD);
        onFx(() -> setReflectedField(dashboardController(), "completionDispatcher",
                (Consumer<Runnable>) completions::add));
        return show(NavItem.DASHBOARD);
    }

    private String insightText(Parent dashboard) {
        Node pane = dashboard.lookup("#insightPane");
        if (pane == null) return "";
        StringBuilder text = new StringBuilder();
        collectText(pane, text);
        return text.toString();
    }

    private long seedDashboardDuplicate() {
        var services = AppContext.current().services();
        var actor = services.securitySession().currentOrNull();
        long account = services.familyFinanceService().createAccount(actor,
                new AccountService.CreateCommand("首页洞察重复测试账户", AccountType.CASH,
                        Money.parse("10000"), null), DataVisibility.PRIVATE);
        long category = services.categoryService().create(new CategoryService.CreateCommand(
                "首页洞察重复测试分类", CategoryType.EXPENSE, null, null));
        return duplicatePair(actor, account, category, DataVisibility.PRIVATE, "首页合成商户");
    }

    private void changeTransactionAmount(long id, String amount) {
        var services = AppContext.current().services();
        var actor = services.securitySession().currentOrNull();
        var txn = services.authorizedFinanceQueries().transactionDetail(actor, id).txn();
        services.familyFinanceService().updateTransaction(actor, id,
                com.billing.service.TransactionCommand.expense(Money.parse(amount), txn.accountId(),
                        txn.categoryId(), txn.txnTime()).withRemark(txn.remark()).confirmedByUser());
    }

    private String stateText(Parent page) {
        StringBuilder text = new StringBuilder();
        collectText(page.lookup("#stateBanner"), text);
        return text.toString();
    }

    private Parent showWithHeldCompletions(ConcurrentLinkedQueue<Runnable> completions) throws Exception {
        loadOnFxThread(loader, NavItem.INTELLIGENCE);
        onFx(() -> setReflectedField(controller(), "completionDispatcher",
                (Consumer<Runnable>) completions::add));
        return showIntelligenceCenter();
    }

    private Object reflectedField(Object target, String name) {
        try {
            var field = target.getClass().getDeclaredField(name);
            field.setAccessible(true);
            return field.get(target);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private void setReflectedField(Object target, String name, Object value) {
        try {
            var field = target.getClass().getDeclaredField(name);
            field.setAccessible(true);
            field.set(target, value);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private void awaitCompletion(ConcurrentLinkedQueue<Runnable> completions, int size)
            throws InterruptedException {
        awaitFx(() -> completions.size() >= size, "真实后台分析完成但尚未渲染");
    }

    private com.billing.security.AccessContext registerMember(String name) {
        var services = AppContext.current().services();
        var admin = services.securitySession().currentOrNull();
        long member = services.memberService().create(name, null);
        long identity = services.authenticationService().registerIdentity(admin, member, FamilyRole.MEMBER);
        services.authenticationService().initializeCredential(identity, "PIN", "246810".toCharArray());
        return services.authenticationService().authenticate(identity, "246810".toCharArray());
    }

    private void seedForecastHistory() {
        var services = AppContext.current().services();
        var actor = services.securitySession().currentOrNull();
        long account = services.familyFinanceService().createAccount(actor,
                new AccountService.CreateCommand("冷启动历史账户", AccountType.CASH,
                        Money.parse("100000"), null), DataVisibility.PRIVATE);
        long category = services.categoryService().create(new CategoryService.CreateCommand(
                "冷启动历史分类", CategoryType.EXPENSE, null, null));
        for (int month = 4; month <= 9; month++) {
            for (int day : java.util.List.of(8, 25)) {
                services.familyFinanceService().createTransaction(actor,
                        com.billing.service.TransactionCommand.expense(Money.parse("10"), account,
                                category, java.time.LocalDateTime.of(2026, month, day, 9, 0))
                                .withRemark("冷启动历史支出").confirmedByUser(), DataVisibility.PRIVATE);
            }
        }
        services.familyFinanceService().createTransaction(actor,
                com.billing.service.TransactionCommand.expense(Money.parse("20"), account,
                        category, java.time.LocalDateTime.of(2026, 10, 8, 9, 0))
                        .withRemark("冷启动本月支出").confirmedByUser(), DataVisibility.PRIVATE);
    }

    private long duplicatePair(com.billing.security.AccessContext actor, long account, long category,
            DataVisibility visibility, String remark) {
        var services = AppContext.current().services();
        long first = 0;
        for (int minute = 0; minute <= 1; minute++) {
            long id = services.familyFinanceService().createTransaction(actor,
                    com.billing.service.TransactionCommand.expense(Money.parse("10"), account,
                            category, java.time.LocalDateTime.of(2026, 10, 8, 9, minute))
                            .withRemark(remark).confirmedByUser(), visibility).txnId();
            if (minute == 0) first = id;
        }
        return first;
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
