package com.billing.support;

import com.billing.app.AppConfig;
import com.billing.app.AppContext;
import com.billing.app.AppPaths;
import com.billing.app.AppServices;
import com.billing.app.AppVersion;
import com.billing.app.SingleInstanceLock;
import com.billing.db.Database;
import com.billing.domain.Account;
import com.billing.domain.AccountType;
import com.billing.domain.BudgetPeriod;
import com.billing.domain.CategoryType;
import com.billing.domain.Money;
import com.billing.domain.RecurrenceFrequency;
import com.billing.domain.TxnType;
import com.billing.service.TransactionCommand;
import com.billing.service.SaveOutcome;
import com.billing.ui.account.AccountEditDialog;
import com.billing.ui.budget.BudgetEditDialog;
import com.billing.ui.PageController;
import com.billing.ui.recurring.OccurrenceConfirmDialog;
import com.billing.ui.recurring.RecurringEditDialog;
import com.billing.ui.shell.NavItem;
import com.billing.ui.shell.ThemeManager;
import com.billing.ui.txn.SaveConfirmDialog;
import com.billing.ui.viewmodel.BudgetViewModel;
import com.billing.ui.viewmodel.RecurringViewModel;
import java.awt.image.BufferedImage;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import javafx.application.Platform;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.TextField;
import javafx.scene.image.PixelFormat;
import javafx.scene.image.WritableImage;
import javafx.stage.Stage;

/**
 * UI 截图工具（V2 视觉走查用，默认不运行）。
 *
 * <h2>为什么需要它</h2>
 * "界面改好看了"如果没有留痕，就只有改的人自己知道。V2 要求对每个主要页面的
 * 编译 / 加载 / 绑定 / 主题切换 / 缩放 / 空数据状态逐项走查，而<b>走查结论必须能被人复核</b>——
 * 截图就是那份可复核的证据：它记录的是渲染后的像素，而不是"我认为它渲染了"。
 *
 * <h2>怎么用</h2>
 * <pre>
 *   BILLING_SNAPSHOT_DIR=target/ui-snapshots mvn test -Dtest=UiSnapshotTool
 * </pre>
 * 不设置环境变量时本类整体跳过（{@code Assumptions}），因此 <b>不影响日常构建</b>：
 * 它需要真实图形环境，产物（PNG）也不该出现在每次构建里。
 *
 * <p>用环境变量而不是系统属性，是因为它要穿过 surefire 的 fork 边界——
 * 环境变量一定会被子进程继承，系统属性不保证。
 *
 * <h2>不引入新依赖</h2>
 * 写 PNG 走的是 JDK 自带的 {@code ImageIO} + 手工搬运像素，而不是 {@code javafx-swing} 的
 * {@code SwingFXUtils}：后者是一个额外的 JavaFX 模块，为了"截图"这一件事给整个项目加一个
 * 构建期依赖（还要多下一个 jar）并不值得。
 */
class UiSnapshotTool {

    /** 截图输出目录；未设置时本用例跳过。 */
    private static final String OUTPUT_DIR_ENV = "BILLING_SNAPSHOT_DIR";

    /** 阶段三 E 第三批的精简截图入口，不重复渲染前两批页面。 */
    private static final String BATCH3_OUTPUT_DIR_ENV = "BILLING_BATCH3_SNAPSHOT_DIR";

    /** H5 最终报表视觉矩阵入口。 */
    private static final String PHASE5_REPORT_OUTPUT_DIR_ENV = "BILLING_PHASE5_REPORT_SNAPSHOT_DIR";

    /** 阶段三 E 第四批真实 JavaFX Stage 截图入口。 */
    private static final String BATCH4_OUTPUT_DIR_ENV = "BILLING_BATCH4_SNAPSHOT_DIR";
    private static final String BATCH5_OUTPUT_DIR_ENV = "BILLING_BATCH5_SNAPSHOT_DIR";

    /**
     * 可选：对着一个**已存在的数据目录**渲染（不设置时用临时账本 + 自带演示数据）。
     *
     * <p>用途：想看看"我的真实账本"或"演示数据"在各页面上的样子时用。
     * 只读，不会写入账单。
     */
    private static final String HOME_ENV = "BILLING_SNAPSHOT_HOME";

    /** 可选：把临时演示账本保留在指定目录，供真实窗口启动与截图验收。 */
    private static final String FIXTURE_HOME_ENV = "BILLING_SNAPSHOT_FIXTURE_HOME";

    /** 截图尺寸：默认窗口尺寸与"用户把窗口拉大"两种情况都要看到。 */
    private static final int[][] SIZES = {{1280, 800}, {1600, 1000}};

    /** 高 DPI / 大字号走查用的字号倍数（设置页最大档是 130%，这里取更极端的一档）。 */
    private static final double FONT_SCALE_150 = 1.5;

    private static final List<String> FAILURES = new ArrayList<>();

    private static boolean toolkitAvailable;

    static {
        // 必须在 AWT 第一次被使用之前设置。系统缩放 150% 时，AWT 默认把屏幕尺寸报成"逻辑尺寸"
        // （2560×1600 的屏报成 1707×1067），于是 Robot 抓到的"整屏"其实是被操作系统缩过的画面，
        // 既不是物理像素，也对应不上窗口在屏幕上的真实位置。钉成 1 后，抓屏拿到的是 2560×1600
        // 的原始像素；被测程序仍按 1.5 倍渲染（用户平时看到的样子），两者的差值由状态文件里的
        // ui.scale 在后处理时换算。
        System.setProperty("sun.java2d.uiScale", "1");
    }

    @org.junit.jupiter.api.BeforeAll
    static void startToolkit() {
        // 关掉动效再截图。这不是"为了好写测试"，而是**证据必须可信**：
        // 页面切换有 160ms 淡入，截图如果落在动画中间，整块内容会以 0.7~0.9 的不透明度被渲染，
        // 于是深色主题看起来"整个内容区都是黑的"、浅色主题的颜色也比真实值浅一档。
        // 这个坑真的发生过：一份独立的视觉评审据此报了"深色主题不可读"和"同一张饼图两套颜色"，
        // 而两者都是截图方式造成的假象。
        System.setProperty("billing.animations.disabled", "true");
        try {
            Platform.startup(() -> { });
            toolkitAvailable = true;
        } catch (IllegalStateException alreadyStarted) {
            toolkitAvailable = true;
        } catch (Throwable noDisplay) {
            toolkitAvailable = false;
        }
    }

    @org.junit.jupiter.api.Test
    @org.junit.jupiter.api.DisplayName("渲染全部页面并输出 PNG（视觉走查证据）")
    void renderAllPages() throws Exception {
        Path outputDir = outputDirOrSkip();
        org.junit.jupiter.api.Assumptions.assumeTrue(toolkitAvailable,
                "当前环境无法启动 JavaFX 工具包，跳过截图");
        // 本轮会依次显示并关闭多扇真实 Stage；关闭第一扇时不能让 JavaFX 工具包随之退出，
        // 否则后续空账本和多尺寸窗口永远等不到下一次脉冲。
        Platform.setImplicitExit(false);

        // 指定了现有数据目录时，直接对着**那份真实账本**渲染（不造临时数据）。
        // 用途：给"演示数据"或用户自己的账本出一套截图，确认真实数据在各页面上的样子。
        String existingHome = System.getenv(HOME_ENV);
        if (existingHome != null && !existingHome.isBlank()) {
            renderExistingLedger(outputDir, Path.of(existingHome).toAbsolutePath());
            return;
        }

        String fixtureHome = System.getenv(FIXTURE_HOME_ENV);
        boolean keepFixture = fixtureHome != null && !fixtureHome.isBlank();
        Path temp = keepFixture ? Path.of(fixtureHome).toAbsolutePath()
                : Files.createTempDirectory("billing-snapshot-");
        Files.createDirectories(temp);
        try {
            // ---------- 有数据的账本：最常被看到的状态，必须好看且信息完整 ----------
            Path richDir = temp.resolve("rich");
            Database rich = TempDb.freshDatabase(richDir);
            AppContext.install(temporaryContext(TempDb.paths(richDir), rich));
            seedRichData(AppContext.current().services());

            renderLoginStage(outputDir, "login-member-choice-820x580", false);
            renderLoginStage(outputDir, "login-pin-entry-820x580", true);

            renderShell(outputDir, "01-shell-dashboard-light", ThemeManager.THEME_LIGHT, 0);
            renderShell(outputDir, "02-shell-dashboard-dark", ThemeManager.THEME_DARK, 0);
            renderShell(outputDir, "03-shell-dashboard-large", ThemeManager.THEME_LIGHT, 1);
            // 150% 字号（设置里最大档是 130%，这里取更极端的一档）：字号缩放是否正确只能看图——
            // "数字变大了但行高没变"这类问题在代码里看不出来
            renderShell(outputDir, "04-shell-dashboard-150pct-light", ThemeManager.THEME_LIGHT, 0,
                    FONT_SCALE_150);
            renderShellAt(outputDir, "05-shell-dashboard-light-1440x900",
                    ThemeManager.THEME_LIGHT, 1440, 900, 1.0);
            renderShellAt(outputDir, "06-shell-dashboard-light-1586x992",
                    ThemeManager.THEME_LIGHT, 1586, 992, 1.0);
            renderShellAt(outputDir, "07-shell-dashboard-dark-1586x992",
                    ThemeManager.THEME_DARK, 1586, 992, 1.0);
            renderShellAt(outputDir, "08-shell-dashboard-dark-1280x960",
                    ThemeManager.THEME_DARK, 1280, 960, 1.0);
            renderShellAt(outputDir, "09-shell-dashboard-150pct-1280x960",
                    ThemeManager.THEME_LIGHT, 1280, 960, FONT_SCALE_150);

            for (NavItem item : implementedPages()) {
                renderPage(outputDir, "page-" + item.name().toLowerCase(), item,
                        ThemeManager.THEME_LIGHT, 0);
            }
            renderPage(outputDir, "page-txn-dark", NavItem.TXN, ThemeManager.THEME_DARK, 0);
            renderPage(outputDir, "page-accounts-dark", NavItem.ACCOUNT, ThemeManager.THEME_DARK, 0);
            renderPage(outputDir, "page-reports-large", NavItem.REPORT, ThemeManager.THEME_LIGHT, 1);
            // 阶段三 E 第一批：四个高频业务页必须留下同尺寸浅色、深色与 150% 大字号证据。
            for (NavItem item : List.of(NavItem.TXN, NavItem.NEW_TXN,
                    NavItem.ACCOUNT, NavItem.CATEGORY)) {
                String prefix = "batch1-" + item.name().toLowerCase();
                renderPageAt(outputDir, prefix + "-light-1586x992", item,
                        ThemeManager.THEME_LIGHT, 1586, 992, 1.0);
                renderPageAt(outputDir, prefix + "-light-1440x900", item,
                        ThemeManager.THEME_LIGHT, 1440, 900, 1.0);
                renderPageAt(outputDir, prefix + "-light-1280x800", item,
                        ThemeManager.THEME_LIGHT, 1280, 800, 1.0);
                renderPageAt(outputDir, prefix + "-dark-1586x992", item,
                        ThemeManager.THEME_DARK, 1586, 992, 1.0);
                renderPageAt(outputDir, prefix + "-large-1280x960", item,
                        ThemeManager.THEME_LIGHT, 1280, 960, FONT_SCALE_150);
            }
            renderBatch1Dialogs(outputDir);

            // 阶段三 E 第二批：家庭协作页、成员页、个人中心及两个权限页签。
            for (NavItem item : List.of(NavItem.FAMILY, NavItem.MEMBER, NavItem.PROFILE)) {
                String prefix = "batch2-" + item.name().toLowerCase();
                renderPageAt(outputDir, prefix + "-light-1586x992", item,
                        ThemeManager.THEME_LIGHT, 1586, 992, 1.0);
                renderPageAt(outputDir, prefix + "-light-1440x900", item,
                        ThemeManager.THEME_LIGHT, 1440, 900, 1.0);
                renderPageAt(outputDir, prefix + "-light-1280x800", item,
                        ThemeManager.THEME_LIGHT, 1280, 800, 1.0);
                renderPageAt(outputDir, prefix + "-dark-1586x992", item,
                        ThemeManager.THEME_DARK, 1586, 992, 1.0);
                renderPageAt(outputDir, prefix + "-large-1280x960", item,
                        ThemeManager.THEME_LIGHT, 1280, 960, FONT_SCALE_150);
            }
            renderFamilyTabAt(outputDir, "batch2-account-visibility-light-1586x992", 1,
                    ThemeManager.THEME_LIGHT, 1586, 992, 1.0);
            renderFamilyTabAt(outputDir, "batch2-privacy-grants-light-1586x992", 2,
                    ThemeManager.THEME_LIGHT, 1586, 992, 1.0);
            renderFamilyTabAt(outputDir, "batch2-privacy-grants-light-1440x900", 2,
                    ThemeManager.THEME_LIGHT, 1440, 900, 1.0);
            renderFamilyTabAt(outputDir, "batch2-privacy-grants-light-1280x800", 2,
                    ThemeManager.THEME_LIGHT, 1280, 800, 1.0);
            renderFamilyTabAt(outputDir, "batch2-privacy-grants-dark-1586x992", 2,
                    ThemeManager.THEME_DARK, 1586, 992, 1.0);
            renderFamilyTabAt(outputDir, "batch2-privacy-grants-large-1280x960", 2,
                    ThemeManager.THEME_LIGHT, 1280, 960, FONT_SCALE_150);

            // 访客权限状态：沿用真实身份与会话服务，不伪造控件禁用状态。
            var richServices = AppContext.current().services();
            var guestIdentity = richServices.authenticationService().identities().stream()
                    .filter(identity -> identity.role() == com.billing.domain.FamilyRole.GUEST)
                    .findFirst().orElseThrow();
            richServices.securitySession().switchTo(richServices.authenticationService()
                    .authenticate(guestIdentity.id(), "246802".toCharArray()));
            renderPageAt(outputDir, "batch2-family-guest-no-permission-1280x800", NavItem.FAMILY,
                    ThemeManager.THEME_LIGHT, 1280, 800, 1.0);
            renderPageAt(outputDir, "batch2-profile-guest-1280x800", NavItem.PROFILE,
                    ThemeManager.THEME_LIGHT, 1280, 800, 1.0);
            var adminIdentity = richServices.authenticationService().identities().stream()
                    .filter(identity -> identity.role() == com.billing.domain.FamilyRole.ADMIN)
                    .findFirst().orElseThrow();
            richServices.securitySession().switchTo(richServices.authenticationService()
                    .authenticate(adminIdentity.id(), "482913".toCharArray()));
            renderBatch2Dialogs(outputDir);
            rich.close();

            // ---------- 空账本：空状态是"用户第一次打开软件"看到的画面，不能是白板 ----------
            Path emptyDir = temp.resolve("empty");
            Database empty = TempDb.freshDatabase(emptyDir);
            AppContext.install(temporaryContext(TempDb.paths(emptyDir), empty));
            renderShell(outputDir, "10-shell-empty-light", ThemeManager.THEME_LIGHT, 0);
            renderShellAt(outputDir, "11-shell-empty-light-1586x992",
                    ThemeManager.THEME_LIGHT, 1586, 992, 1.0);
            for (NavItem item : List.of(NavItem.DASHBOARD, NavItem.TXN, NavItem.NEW_TXN,
                    NavItem.ACCOUNT, NavItem.CATEGORY, NavItem.BUDGET, NavItem.RECURRING)) {
                renderPage(outputDir, "empty-" + item.name().toLowerCase(), item,
                        ThemeManager.THEME_LIGHT, 0);
            }
            for (NavItem item : List.of(NavItem.FAMILY, NavItem.MEMBER, NavItem.PROFILE)) {
                renderPageAt(outputDir, "batch2-empty-" + item.name().toLowerCase(), item,
                        ThemeManager.THEME_LIGHT, 1280, 800, 1.0);
            }
            empty.close();

            Files.write(outputDir.resolve("_failures.txt"),
                    FAILURES.isEmpty() ? List.of("（无渲染异常）") : FAILURES,
                    StandardCharsets.UTF_8);
            org.junit.jupiter.api.Assertions.assertTrue(FAILURES.isEmpty(),
                    "以下页面渲染失败：" + FAILURES);
        } finally {
            if (!keepFixture) {
                bestEffortDelete(temp);
            }
        }
    }

    @org.junit.jupiter.api.Test
    @org.junit.jupiter.api.DisplayName("H5：7 个报表页签 × 3 尺寸 × 2 主题 × 2 缩放的真实截图矩阵")
    void renderPhase5ReportMatrix() throws Exception {
        String raw = System.getenv(PHASE5_REPORT_OUTPUT_DIR_ENV);
        org.junit.jupiter.api.Assumptions.assumeTrue(raw != null && !raw.isBlank(),
                "未设置 " + PHASE5_REPORT_OUTPUT_DIR_ENV + "，跳过 H5 报表截图");
        org.junit.jupiter.api.Assumptions.assumeTrue(toolkitAvailable,
                "当前环境无法启动 JavaFX 工具包，跳过截图");
        Platform.setImplicitExit(false);
        FAILURES.clear();
        Path outputDir = Path.of("docs", "screenshots", "phase5-final-hardening")
                .toAbsolutePath().normalize();
        Files.createDirectories(outputDir);
        Path temp = Files.createTempDirectory("billing-phase5-report-snapshots-");
        try {
            Path richDir = temp.resolve("rich");
            Database rich = TempDb.freshDatabase(richDir);
            AppContext.install(temporaryContext(TempDb.paths(richDir), rich));
            seedRichData(AppContext.current().services());
            confirmPhase5Recurring(AppContext.current().services());
            addPhase5FixedData(AppContext.current().services());
            addPhase5LongNameData(AppContext.current().services());

            int[][] sizes = {{1280, 800}, {1440, 900}, {1600, 1000}};
            String[] themes = {ThemeManager.THEME_LIGHT, ThemeManager.THEME_DARK};
            double[] scales = {1.0, FONT_SCALE_150};
            for (int[] size : sizes) {
                for (String theme : themes) {
                    for (double scale : scales) {
                        for (int tab = 0; tab < 7; tab++) {
                            String scaleLabel = scale == 1.0 ? "100" : "150";
                            String name = String.format("phase5-report-%dx%d-%s-%s-tab%d",
                                    size[0], size[1],
                                    theme.equals(ThemeManager.THEME_DARK) ? "dark" : "light",
                                    scaleLabel, tab);
                            renderReportTabAt(outputDir, name, tab, theme,
                                    size[0], size[1], scale);
                        }
                    }
                }
            }

            // 访客与未登录是真实权限状态；不使用伪造的禁用样式。
            var richServices = AppContext.current().services();
            var guestIdentity = richServices.authenticationService().identities().stream()
                    .filter(identity -> identity.role() == com.billing.domain.FamilyRole.GUEST)
                    .findFirst().orElseThrow();
            richServices.securitySession().switchTo(richServices.authenticationService()
                    .authenticate(guestIdentity.id(), "246802".toCharArray()));
            renderReportTabAt(outputDir, "phase5-report-guest-light-1280x800-tab0", 0,
                    ThemeManager.THEME_LIGHT, 1280, 800, 1.0);
            renderReportTabAt(outputDir, "phase5-report-guest-light-1280x800-tab2", 2,
                    ThemeManager.THEME_LIGHT, 1280, 800, 1.0);
            richServices.securitySession().logout();
            renderReportTabAt(outputDir, "phase5-report-logged-out-light-1280x800-tab0", 0,
                    ThemeManager.THEME_LIGHT, 1280, 800, 1.0);

            Path emptyDir = temp.resolve("empty");
            Database empty = TempDb.freshDatabase(emptyDir);
            AppContext.install(temporaryContext(TempDb.paths(emptyDir), empty));
            renderReportTabAt(outputDir, "phase5-report-empty-light-1280x800-tab0", 0,
                    ThemeManager.THEME_LIGHT, 1280, 800, 1.0);
            renderReportTabAt(outputDir, "phase5-report-empty-light-1280x800-tab3", 3,
                    ThemeManager.THEME_LIGHT, 1280, 800, 1.0);
            empty.close();

            Files.write(outputDir.resolve("_failures.txt"),
                    FAILURES.isEmpty() ? List.of("（无渲染异常）") : FAILURES,
                    StandardCharsets.UTF_8);
            org.junit.jupiter.api.Assertions.assertTrue(FAILURES.isEmpty(),
                    "以下 H5 报表截图渲染失败：" + FAILURES);
            System.out.println("H5 报表截图输出：" + outputDir);
        } finally {
            bestEffortDelete(temp);
        }
    }

    private static void confirmPhase5Recurring(AppServices services) {
        var actor = services.securitySession().currentOrNull();
        var finance = services.familyFinanceService();
        var pending = finance.pendingRecurringRows(actor).stream()
                .filter(row -> row.rule().txnType() == TxnType.EXPENSE)
                .toList();
        if (pending.isEmpty()) {
            return;
        }
        LocalDate today = LocalDate.now();
        var row = pending.stream()
                .filter(item -> item.occurrence().dueDate().getMonth() == today.getMonth()
                        && item.occurrence().dueDate().getYear() == today.getYear())
                .findFirst().orElse(pending.getFirst());
        finance.confirmRecurring(actor, row.occurrence().id(), new TransactionCommand(
                TxnType.EXPENSE, row.occurrence().amount(), row.rule().accountId(), null,
                row.rule().categoryId(), row.rule().memberId(),
                row.occurrence().dueDate().atTime(9, 0), "H5 固定支出确认", null, true));
    }

    private static void addPhase5FixedData(AppServices services) {
        var actor = services.securitySession().currentOrNull();
        var finance = services.familyFinanceService();
        LocalDate today = LocalDate.now();
        long bank = services.accounts().findByName("工资卡").orElseThrow().id();
        long rent = services.categoryService().resolveByName("房租", CategoryType.EXPENSE)
                .orElseThrow().id();
        long ruleId = finance.createRecurringRule(actor, "视觉验收固定支出", TxnType.EXPENSE,
                Money.parse("2000.00"), bank, rent, RecurrenceFrequency.MONTHLY, 1,
                today.withDayOfMonth(1), null, "H5 固定支出展示",
                com.billing.domain.DataVisibility.FAMILY);
        finance.generateDueRecurring(actor, today);
        var pending = finance.pendingRecurringRows(actor).stream()
                .filter(row -> row.rule().id() == ruleId)
                .findFirst().orElseThrow();
        finance.confirmRecurring(actor, pending.occurrence().id(), new TransactionCommand(
                TxnType.EXPENSE, pending.occurrence().amount(), bank, null, rent,
                pending.rule().memberId(), today.withDayOfMonth(1).atTime(8, 30),
                "H5 固定支出", null, true));
    }

    private static void addPhase5LongNameData(AppServices services) {
        var actor = services.securitySession().currentOrNull();
        var finance = services.familyFinanceService();
        long account = finance.createAccount(actor, new com.billing.service.AccountService.CreateCommand(
                "超长名称视觉验收账户一二三四五六七八九十", AccountType.CASH,
                Money.parse("888888.88"), "用于检查表格省略号与长文本换行"),
                com.billing.domain.DataVisibility.FAMILY);
        long food = services.categoryService().resolveByName("买菜", CategoryType.EXPENSE)
                .orElseThrow().id();
        finance.createTransaction(actor, TransactionCommand.expense(
                        Money.parse("123456.78"), account, food,
                        LocalDate.now().withDayOfMonth(1).atTime(18, 45))
                .withRemark("长文本备注：这是一笔用于视觉验收的大金额支出，检查金额列对齐、超长文本省略与表格行高。")
                .confirmedByUser(), com.billing.domain.DataVisibility.FAMILY);
    }

    @org.junit.jupiter.api.Test
    @org.junit.jupiter.api.DisplayName("渲染阶段三 E 第三批页面（手动启用）")
    void renderBatch3Pages() throws Exception {
        String raw = System.getenv(BATCH3_OUTPUT_DIR_ENV);
        org.junit.jupiter.api.Assumptions.assumeTrue(raw != null && !raw.isBlank(),
                "未设置 " + BATCH3_OUTPUT_DIR_ENV + "，跳过第三批截图");
        org.junit.jupiter.api.Assumptions.assumeTrue(toolkitAvailable,
                "当前环境无法启动 JavaFX 工具包，跳过截图");
        Platform.setImplicitExit(false);
        FAILURES.clear();
        Path outputDir = Path.of(raw).toAbsolutePath().normalize();
        Files.createDirectories(outputDir);
        Path temp = Files.createTempDirectory("billing-batch3-snapshot-");
        try {
            Path richDir = temp.resolve("rich");
            Database rich = TempDb.freshDatabase(richDir);
            AppContext.install(temporaryContext(TempDb.paths(richDir), rich));
            seedRichData(AppContext.current().services());

            for (NavItem item : List.of(NavItem.BUDGET, NavItem.RECURRING)) {
                String prefix = "batch3-" + item.name().toLowerCase();
                renderPageAt(outputDir, prefix + "-light-1280x800", item,
                        ThemeManager.THEME_LIGHT, 1280, 800, 1.0);
                renderPageAt(outputDir, prefix + "-light-1440x900", item,
                        ThemeManager.THEME_LIGHT, 1440, 900, 1.0);
                renderPageAt(outputDir, prefix + "-light-1586x992", item,
                        ThemeManager.THEME_LIGHT, 1586, 992, 1.0);
                renderPageAt(outputDir, prefix + "-dark-1586x992", item,
                        ThemeManager.THEME_DARK, 1586, 992, 1.0);
                renderPageAt(outputDir, prefix + "-large-1280x960", item,
                        ThemeManager.THEME_LIGHT, 1280, 960, FONT_SCALE_150);
            }
            renderFamilyTabAt(outputDir, "batch3-savings-light-1280x800", 3,
                    ThemeManager.THEME_LIGHT, 1280, 800, 1.0);
            renderFamilyTabAt(outputDir, "batch3-savings-light-1440x900", 3,
                    ThemeManager.THEME_LIGHT, 1440, 900, 1.0);
            renderFamilyTabAt(outputDir, "batch3-savings-light-1586x992", 3,
                    ThemeManager.THEME_LIGHT, 1586, 992, 1.0);
            renderFamilyTabAt(outputDir, "batch3-savings-dark-1586x992", 3,
                    ThemeManager.THEME_DARK, 1586, 992, 1.0);
            renderFamilyTabAt(outputDir, "batch3-savings-large-1280x960", 3,
                    ThemeManager.THEME_LIGHT, 1280, 960, FONT_SCALE_150);
            renderRecurringTabAt(outputDir, "batch3-recurring-pending-light-1440x900", 1,
                    ThemeManager.THEME_LIGHT, 1440, 900, 1.0);
            renderBatch3Dialogs(outputDir);

            // 访客状态必须来自真实身份切换：验证页面不会把管理员可见的规划数据留在界面上。
            var richServices = AppContext.current().services();
            var guestIdentity = richServices.authenticationService().identities().stream()
                    .filter(identity -> identity.role() == com.billing.domain.FamilyRole.GUEST)
                    .findFirst().orElseThrow();
            richServices.securitySession().switchTo(richServices.authenticationService()
                    .authenticate(guestIdentity.id(), "246802".toCharArray()));
            renderPageAt(outputDir, "batch3-budget-guest-read-only-1280x800", NavItem.BUDGET,
                    ThemeManager.THEME_LIGHT, 1280, 800, 1.0);
            renderFamilyTabAt(outputDir, "batch3-savings-guest-read-only-1280x800", 3,
                    ThemeManager.THEME_LIGHT, 1280, 800, 1.0);
            rich.close();

            Path singleDir = temp.resolve("single");
            Database single = TempDb.freshDatabase(singleDir);
            AppContext.install(temporaryContext(TempDb.paths(singleDir), single));
            seedPlanningSingleData(AppContext.current().services());
            renderPageAt(outputDir, "batch3-budget-single-1586x992", NavItem.BUDGET,
                    ThemeManager.THEME_LIGHT, 1586, 992, 1.0);
            renderPageAt(outputDir, "batch3-recurring-single-1586x992", NavItem.RECURRING,
                    ThemeManager.THEME_LIGHT, 1586, 992, 1.0);
            renderFamilyTabAt(outputDir, "batch3-savings-single-1586x992", 3,
                    ThemeManager.THEME_LIGHT, 1586, 992, 1.0);
            single.close();

            Path multiDir = temp.resolve("multi");
            Database multi = TempDb.freshDatabase(multiDir);
            AppContext.install(temporaryContext(TempDb.paths(multiDir), multi));
            seedRichData(AppContext.current().services());
            seedAdditionalPlanningData(AppContext.current().services());
            renderPageAt(outputDir, "batch3-budget-multi-1586x992", NavItem.BUDGET,
                    ThemeManager.THEME_LIGHT, 1586, 992, 1.0);
            renderPageAt(outputDir, "batch3-recurring-multi-1586x992", NavItem.RECURRING,
                    ThemeManager.THEME_LIGHT, 1586, 992, 1.0);
            renderFamilyTabAt(outputDir, "batch3-savings-multi-1586x992", 3,
                    ThemeManager.THEME_LIGHT, 1586, 992, 1.0);
            multi.close();

            Path emptyDir = temp.resolve("empty");
            Database empty = TempDb.freshDatabase(emptyDir);
            AppContext.install(temporaryContext(TempDb.paths(emptyDir), empty));
            renderPageAt(outputDir, "batch3-budget-empty-1280x800", NavItem.BUDGET,
                    ThemeManager.THEME_LIGHT, 1280, 800, 1.0);
            renderPageAt(outputDir, "batch3-recurring-empty-1280x800", NavItem.RECURRING,
                    ThemeManager.THEME_LIGHT, 1280, 800, 1.0);
            renderFamilyTabAt(outputDir, "batch3-savings-empty-1280x800", 3,
                    ThemeManager.THEME_LIGHT, 1280, 800, 1.0);
            empty.close();

            Files.write(outputDir.resolve("_failures.txt"),
                    FAILURES.isEmpty() ? List.of("（无渲染异常）") : FAILURES,
                    StandardCharsets.UTF_8);
            org.junit.jupiter.api.Assertions.assertTrue(FAILURES.isEmpty(),
                    "以下第三批页面渲染失败：" + FAILURES);
        } finally {
            bestEffortDelete(temp);
        }
    }

    @org.junit.jupiter.api.Test
    @org.junit.jupiter.api.DisplayName("渲染阶段三 E 第四批页面（手动启用）")
    void renderBatch4Pages() throws Exception {
        String raw = System.getenv(BATCH4_OUTPUT_DIR_ENV);
        org.junit.jupiter.api.Assumptions.assumeTrue(raw != null && !raw.isBlank(),
                "未设置 " + BATCH4_OUTPUT_DIR_ENV + "，跳过第四批截图");
        org.junit.jupiter.api.Assumptions.assumeTrue(toolkitAvailable,
                "当前环境无法启动 JavaFX 工具包，跳过截图");
        Platform.setImplicitExit(false);
        FAILURES.clear();
        Path outputDir = Path.of(raw).toAbsolutePath().normalize();
        Files.createDirectories(outputDir);
        Path temp = Files.createTempDirectory("billing-batch4-snapshot-");
        try {
            Path richDir = temp.resolve("rich");
            Database rich = TempDb.freshDatabase(richDir);
            AppContext.install(temporaryContext(TempDb.paths(richDir), rich));
            seedRichData(AppContext.current().services());
            AppContext.current().services().backupService().backup(AppContext.current().services().securitySession().requireCurrent(),
                    com.billing.domain.BackupType.MANUAL, "MANUAL", "验收用临时备份");

            for (NavItem item : List.of(NavItem.REPORT, NavItem.IMPORT,
                    NavItem.SECURITY, NavItem.SETTINGS)) {
                String prefix = "batch4-" + item.name().toLowerCase();
                renderPageAt(outputDir, prefix + "-light-1280x800", item,
                        ThemeManager.THEME_LIGHT, 1280, 800, 1.0);
                renderPageAt(outputDir, prefix + "-light-1440x900", item,
                        ThemeManager.THEME_LIGHT, 1440, 900, 1.0);
                renderPageAt(outputDir, prefix + "-light-1586x992", item,
                        ThemeManager.THEME_LIGHT, 1586, 992, 1.0);
                renderPageAt(outputDir, prefix + "-dark-1586x992", item,
                        ThemeManager.THEME_DARK, 1586, 992, 1.0);
                renderPageAt(outputDir, prefix + "-large-1280x960", item,
                        ThemeManager.THEME_LIGHT, 1280, 960, FONT_SCALE_150);
            }
            renderPageTabAt(outputDir, "batch4-report-category-light-1586x992",
                    NavItem.REPORT, 1, ThemeManager.THEME_LIGHT, 1586, 992, 1.0);
            renderPageTabAt(outputDir, "batch4-report-trend-light-1586x992",
                    NavItem.REPORT, 2, ThemeManager.THEME_LIGHT, 1586, 992, 1.0);
            renderPageTabAt(outputDir, "batch4-report-year-light-1586x992",
                    NavItem.REPORT, 3, ThemeManager.THEME_LIGHT, 1586, 992, 1.0);
            renderPageTabAt(outputDir, "batch4-import-profile-light-1586x992",
                    NavItem.IMPORT, 1, ThemeManager.THEME_LIGHT, 1586, 992, 1.0);
            renderPageTabAt(outputDir, "batch4-import-export-light-1586x992",
                    NavItem.IMPORT, 2, ThemeManager.THEME_LIGHT, 1586, 992, 1.0);
            renderPageTabAt(outputDir, "batch4-security-restore-light-1586x992",
                    NavItem.SECURITY, 1, ThemeManager.THEME_LIGHT, 1586, 992, 1.0);
            renderPageTabAt(outputDir, "batch4-settings-data-light-1586x992",
                    NavItem.SETTINGS, 1, ThemeManager.THEME_LIGHT, 1586, 992, 1.0);
            renderPageTabAt(outputDir, "batch4-settings-logs-light-1586x992",
                    NavItem.SETTINGS, 2, ThemeManager.THEME_LIGHT, 1586, 992, 1.0);

            var wizardServices = AppContext.current().services();
            var wizardModel = new com.billing.ui.viewmodel.ImportExportViewModel(
                    wizardServices.importService(), wizardServices.exportService(),
                    wizardServices.accountService(), wizardServices.categoryService());
            renderDialog(outputDir.resolve("batch4-import-wizard-select-file.png"), () ->
                    new com.billing.ui.importer.ImportWizardDialog(null, wizardModel));
            renderDangerousConfirmation(outputDir.resolve("batch4-security-cleanup-confirm.png"),
                    "清理旧备份", "按保留策略清理过期的自动备份？",
                    "手工备份与升级前备份永远不在清理范围内；路径不在备份目录内的文件也不会被删。",
                    "开始清理");

            var services = AppContext.current().services();
            var guestIdentity = services.authenticationService().identities().stream()
                    .filter(identity -> identity.role() == com.billing.domain.FamilyRole.GUEST)
                    .findFirst().orElseThrow();
            services.securitySession().switchTo(services.authenticationService()
                    .authenticate(guestIdentity.id(), "246802".toCharArray()));
            renderPageAt(outputDir, "batch4-report-guest-1280x800", NavItem.REPORT,
                    ThemeManager.THEME_LIGHT, 1280, 800, 1.0);
            renderPageAt(outputDir, "batch4-import-guest-1280x800", NavItem.IMPORT,
                    ThemeManager.THEME_LIGHT, 1280, 800, 1.0);
            renderPageAt(outputDir, "batch4-security-guest-1280x800", NavItem.SECURITY,
                    ThemeManager.THEME_LIGHT, 1280, 800, 1.0);
            renderPageTabAt(outputDir, "batch4-settings-logs-guest-1280x800",
                    NavItem.SETTINGS, 2, ThemeManager.THEME_LIGHT, 1280, 800, 1.0);
            rich.close();

            Path emptyDir = temp.resolve("empty");
            Database empty = TempDb.freshDatabase(emptyDir);
            AppContext.install(temporaryContext(TempDb.paths(emptyDir), empty));
            for (NavItem item : List.of(NavItem.REPORT, NavItem.IMPORT,
                    NavItem.SECURITY, NavItem.SETTINGS)) {
                renderPageAt(outputDir, "batch4-" + item.name().toLowerCase() + "-empty-1280x800",
                        item, ThemeManager.THEME_LIGHT, 1280, 800, 1.0);
            }
            empty.close();

            Files.write(outputDir.resolve("_failures.txt"),
                    FAILURES.isEmpty() ? List.of("（无渲染异常）") : FAILURES,
                    StandardCharsets.UTF_8);
            org.junit.jupiter.api.Assertions.assertTrue(FAILURES.isEmpty(),
                    "以下第四批页面渲染失败：" + FAILURES);
        } finally {
            bestEffortDelete(temp);
        }
    }

    /** 真实窗口验收要跑的窗口尺寸，逗号分隔，例如 {@code 1440x900,1586x992}。 */
    private static final String LIVE_SIZES_ENV = "BILLING_LIVE_SIZES";

    /** 默认只跑产品默认窗口尺寸。 */
    private static final String LIVE_SIZE_DEFAULT = "1440x900";

    /**
     * 可选的真实窗口验收：以隔离的演示账本启动真实程序，走首次登录、错误提示和重新登录，
     * 再从交互桌面抓取**窗口原始像素**；与上面的未显示节点快照严格区分。
     *
     * <p>仅在同时指定 {@code BILLING_LIVE_CAPTURE_DIR} 与 {@code BILLING_LIVE_HOME} 时运行。
     * 可用 {@code BILLING_LIVE_SIZES} 指定多个窗口尺寸，每个尺寸重新启动一次程序。
     *
     * <h2>与上一版的三处差别（都是为了让截图本身可信）</h2>
     * <ol>
     *   <li><b>坐标系。</b>两侧都关闭 DPI 虚拟化，测试进程的 {@code Robot} 坐标与窗口坐标
     *       落在同一套 1:1 物理像素上，因此子进程报出的窗口矩形可以直接当作抓屏矩形。
     *       系统缩放 150% 时若不这么做，"1440×900 的窗口"在抓屏里既不是 1440×900 个像素，
     *       也不对应窗口的真实内容。</li>
     *   <li><b>遮挡。</b>由被测程序把自己的窗口置顶（见 {@code CaptureLauncher}），
     *       而不是指望抓屏时恰好没有别的窗口在前面。</li>
     *   <li><b>日志编码。</b>子进程 stdout 钉成 UTF-8，读取侧再用容错解码器兜底：
     *       中文日志按错误编码解会抛 {@code MalformedInputException}，
     *       那会让"截图其实已经成功"的验收在最后一步假失败。</li>
     * </ol>
     */
    @org.junit.jupiter.api.Test
    @org.junit.jupiter.api.DisplayName("真实窗口登录与屏幕截图（手动启用）")
    void captureLiveLoginAndDashboard() throws Exception {
        String captureDir = System.getenv("BILLING_LIVE_CAPTURE_DIR");
        String fixtureHome = System.getenv("BILLING_LIVE_HOME");
        org.junit.jupiter.api.Assumptions.assumeTrue(captureDir != null && !captureDir.isBlank()
                && fixtureHome != null && !fixtureHome.isBlank(), "未请求真实窗口验收");
        org.junit.jupiter.api.Assertions.assertTrue(toolkitAvailable, "JavaFX 图形环境不可用");
        Path home = Path.of(fixtureHome).toAbsolutePath();
        org.junit.jupiter.api.Assertions.assertTrue(
                Files.isRegularFile(home.resolve("data").resolve("billing.db")),
                "只能在显式指定的临时演示账本上执行登录验收");
        Path out = Path.of(captureDir).toAbsolutePath();
        Files.createDirectories(out);

        java.awt.Dimension screen = java.awt.Toolkit.getDefaultToolkit().getScreenSize();
        System.out.printf("截图进程看到的桌面：%d x %d%n", screen.width, screen.height);
        org.junit.jupiter.api.Assertions.assertTrue(screen.width >= 1600,
                "截图进程必须运行在 1:1 物理像素下（-Dsun.java2d.uiScale=1），"
                        + "否则抓到的窗口像素被系统缩放虚拟化：实际 "
                        + screen.width + "x" + screen.height);

        for (int[] size : liveSizes()) {
            captureAtSize(out, home, size, screen);
        }
    }

    /** 按一个窗口尺寸完整跑一遍：启动 → 首次登录 → 错误提示 → 重新登录 → 首页抓图。 */
    private void captureAtSize(Path out, Path home, int[] size, java.awt.Dimension screen)
            throws Exception {
        String tag = size[0] + "x" + size[1];
        // 同一个尺寸可能对着"有数据"和"空账本"各跑一遍，文件名必须带账本身份才不会被覆盖
        String ledger = home.getParent() == null
                ? "ledger" : home.getParent().getFileName().toString();
        String prefix = ledger + "-" + tag;
        Path runLog = home.resolve("logs").resolve("live-capture-" + prefix + ".log");
        Path stateFile = home.resolve("logs").resolve("live-capture-state-" + prefix + ".properties");
        Path stopFile = stateFile.resolveSibling(stateFile.getFileName() + ".stop");
        Files.deleteIfExists(stateFile);
        Files.deleteIfExists(stopFile);

        String javaExecutable = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        ProcessBuilder builder = new ProcessBuilder(javaExecutable,
                // 刻意不给 JavaFX 关 HiDPI：用户平时看到的就是 1.5 倍渲染，
                // 关掉它会得到"字和控件都小三分之一"的画面，那是截图方式造成的失真，不是界面真相。
                "-Dsun.java2d.uiScale=1",
                // 子进程 stdout 在 Windows 上默认按控制台代码页写出；钉成 UTF-8 后中文日志才能被解出来
                "-Dstdout.encoding=UTF-8",
                "-Dstderr.encoding=UTF-8",
                "-Dfile.encoding=UTF-8",
                "-Duser.dir=" + home.toAbsolutePath(),
                "-Dbilling.capture.state=" + stateFile.toAbsolutePath(),
                "-Dbilling.capture.width=" + size[0],
                "-Dbilling.capture.height=" + size[1],
                "-cp", System.getProperty("java.class.path"),
                CaptureLauncher.class.getName());
        builder.redirectErrorStream(true);
        builder.redirectOutput(runLog.toFile());

        Process process = builder.start();
        java.awt.Robot robot = new java.awt.Robot();
        robot.setAutoDelay(90);
        try {
            // 只按一次 ALT：操作系统会因此解除"禁止后台进程抢占前台"的限制，
            // 之后 CaptureLauncher 的置顶与前置才能真正生效（否则按键可能落到别的程序上）
            tap(robot, java.awt.event.KeyEvent.VK_ALT);

            // ① 成员选择：等它真的拿到焦点再抓，避免抓到"还没画完"的一帧
            awaitFocusedWindow(stateFile, "家庭成员登录", 40);
            settle();
            snapshot(robot, screen, stateFile, out, "00-member-choice-" + prefix);
            activateControl(robot, stateFile, "Button", 6);

            // ② PIN 对话框：JavaFX 默认把焦点给按钮栏，必须先 TAB 到输入框，
            //    否则输进去的数字根本没进输入框，而画面看起来跟"输错了"一模一样
            awaitFocusedWindow(stateFile, "家庭成员登录", 40);
            settle();
            snapshot(robot, screen, stateFile, out, "01-pin-dialog-" + prefix);

            // ③ 故意输错一次，验收"凭据错误"这条路径
            focusControl(robot, stateFile, "PasswordField", 6);
            typeDigits(robot, "000000");
            settle();
            snapshot(robot, screen, stateFile, out, "01b-pin-typed-" + prefix);
            activateControl(robot, stateFile, "Button", 4);
            awaitFocusedWindow(stateFile, "操作失败", 40);
            settle();
            snapshot(robot, screen, stateFile, out, "02-invalid-pin-" + prefix);

            // ④ 关掉错误提示，等 PIN 对话框重新出现，再用正确 PIN 登录
            dismissErrorAlert(robot, stateFile, 40);
            awaitFocusedWindow(stateFile, "家庭成员登录", 40);
            settle();
            focusControl(robot, stateFile, "PasswordField", 6);
            typeDigits(robot, "482913");
            settle();
            snapshot(robot, screen, stateFile, out, "02b-retry-typed-" + prefix);
            activateControl(robot, stateFile, "Button", 4);

            awaitMainWindow(stateFile, 60);
            // 首页出现后可能先弹一条模态提示（例如"已完成启动自动备份"）。
            // 不关掉它，抓到的"首页截图"里最显眼的会是提示框而不是首页。
            dismissStartupNotices(robot, stateFile);
            // 首页要在拿到登录态之后加载真实授权数据（图表、储蓄目标），给它一点时间收敛
            Thread.sleep(3500);
            snapshot(robot, screen, stateFile, out, "03-dashboard-" + prefix);

            String console = readLeniently(runLog);
            org.junit.jupiter.api.Assertions.assertTrue(console.contains("主窗口已显示"),
                    "登录后未正常显示真实主窗口；参见子进程日志：" + runLog);
            org.junit.jupiter.api.Assertions.assertFalse(console.contains("NullPointerException"),
                    "首次登录仍出现空指针；参见子进程日志：" + runLog);
            org.junit.jupiter.api.Assertions.assertFalse(console.contains("MalformedInputException"),
                    "子进程仍有编码异常；参见子进程日志：" + runLog);
            System.out.printf("真实窗口验收完成：%s，日志 %s%n", prefix, runLog);
        } finally {
            Files.deleteIfExists(stopFile);
            Files.createFile(stopFile);
            if (!process.waitFor(20, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                process.waitFor(10, TimeUnit.SECONDS);
            }
            Files.deleteIfExists(stopFile);
        }
    }

    /** 解析 {@code BILLING_LIVE_SIZES}；未设置时用产品默认窗口尺寸。 */
    private static List<int[]> liveSizes() {
        String raw = System.getenv(LIVE_SIZES_ENV);
        if (raw == null || raw.isBlank()) {
            raw = LIVE_SIZE_DEFAULT;
        }
        List<int[]> sizes = new ArrayList<>();
        for (String token : raw.split(",")) {
            String[] parts = token.strip().toLowerCase(java.util.Locale.ROOT).split("x");
            if (parts.length != 2) {
                throw new IllegalArgumentException(LIVE_SIZES_ENV + " 格式应为 宽x高,宽x高：" + raw);
            }
            sizes.add(new int[] {Integer.parseInt(parts[0].strip()),
                    Integer.parseInt(parts[1].strip())});
        }
        return sizes;
    }

    /** 等子进程报出"主窗口已出现"——它是登录通过并 show() 之后才会有的唯一信号。 */
    private static void awaitMainWindow(Path stateFile, int seconds) throws InterruptedException {
        long deadline = System.currentTimeMillis() + seconds * 1000L;
        while (System.currentTimeMillis() < deadline) {
            java.util.Properties state = readState(stateFile);
            if (Boolean.parseBoolean(state.getProperty("main.present", "false"))) {
                return;
            }
            Thread.sleep(250);
        }
        throw new AssertionError("登录后 " + seconds + " 秒内没有出现主窗口；状态文件：" + stateFile);
    }

    /** 读子进程写的状态文件（UTF-8，由 CaptureLauncher 原子重写）。 */
    private static java.util.Properties readState(Path stateFile) {
        java.util.Properties state = new java.util.Properties();
        try (var reader = Files.newBufferedReader(stateFile, StandardCharsets.UTF_8)) {
            state.load(reader);
        } catch (Exception notYet) {
            // 第一个轮询周期之前文件还不存在，属于正常情况
        }
        return state;
    }

    /**
     * 按 UTF-8 读文本，遇到坏字节替换而不是抛异常。
     *
     * <p>这里的取舍是刻意的：日志解码失败说明"日志读得不够全"，不等于"截图没成功"。
     * 让解码异常把一次已经拿到证据的验收判成失败，比少读几行日志危险得多。
     */
    private static String readLeniently(Path file) throws Exception {
        byte[] bytes = Files.readAllBytes(file);
        var decoder = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(java.nio.charset.CodingErrorAction.REPLACE)
                .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPLACE);
        return decoder.decode(java.nio.ByteBuffer.wrap(bytes)).toString();
    }

    /**
     * 等某个窗口标题拿到焦点。
     *
     * <p>流程用"当前哪个窗口有焦点"驱动，而不是用固定 {@code sleep} 驱动：
     * 登录要跑 PBKDF2，耗时随机器负载浮动，写死等待时间要么不够（偶发失败），
     * 要么白等（每次都慢）。标题来自被测程序自报的状态文件，因此这里等的确实是界面状态。
     */
    private static void awaitFocusedWindow(Path stateFile, String expectedTitle, int seconds)
            throws InterruptedException {
        long deadline = System.currentTimeMillis() + seconds * 1000L;
        while (System.currentTimeMillis() < deadline) {
            java.util.Properties state = readState(stateFile);
            if (expectedTitle.equals(state.getProperty("focused.title"))) {
                return;
            }
            Thread.sleep(200);
        }
        throw new AssertionError("等待窗口「" + expectedTitle + "」获得焦点超时（" + seconds + " 秒）；"
                + "当前持有焦点的窗口："
                + readState(stateFile).getProperty("focused.title", "（无）"));
    }

    /**
     * 关掉 {@code UiErrors} 的错误提示。
     *
     * <p><b>为什么不能用回车</b>：这个提示框的内容是一个只读 {@code TextArea}，
     * 而 {@code TextArea} 会把回车当作换行自己吃掉，默认按钮因此永远收不到它。
     * 提示框上有 {@code CANCEL_CLOSE} 的「关闭」按钮，所以 ESC 才是正解；
     * 万一某个版本改了按钮配置，再退到"TAB 把焦点移到按钮栏 + 空格激活"。
     */
    private static void dismissErrorAlert(java.awt.Robot robot, Path stateFile, int seconds)
            throws Exception {
        long deadline = System.currentTimeMillis() + seconds * 1000L;
        int attempt = 0;
        while (System.currentTimeMillis() < deadline) {
            String title = readState(stateFile).getProperty("focused.title", "");
            if (!title.isBlank() && !"操作失败".equals(title)) {
                return;
            }
            // 标题读不到（窗口正在交接）时只等，不乱按键：此时按下的键会落到下一个窗口上
            if ("操作失败".equals(title)) {
                if (attempt < 3) {
                    tap(robot, java.awt.event.KeyEvent.VK_ESCAPE);
                } else {
                    tap(robot, java.awt.event.KeyEvent.VK_TAB);
                    tap(robot, java.awt.event.KeyEvent.VK_SPACE);
                }
                attempt++;
            }
            Thread.sleep(600);
        }
        throw new AssertionError("错误提示没有在 " + seconds + " 秒内关闭");
    }

    /** 等一帧界面稳定：焦点落到输入框、布局收敛都需要一点时间，抢在中间按键会丢字。 */
    private static void settle() throws InterruptedException {
        Thread.sleep(700);
    }

    /**
     * 关掉首页出现后的启动提示（自动备份结果、时间异常、恢复残留等）。
     *
     * <p>判据是"焦点是否回到了主窗口"：没有提示时该方法什么都不做，
     * 而不是"假定一定有提示"——否则一次没有提示的正常启动会被当成失败。
     * 最多尝试若干次后直接返回：提示没关掉时首页仍然会被抓下来，
     * 那只是一张"带提示框的首页"，不该让整轮验收失败。
     *
     * <p>用回车而不是空格：这类提示的按钮栏里可能有"打开数据目录"这类会真的执行动作的按钮，
     * 空格会激活"当前焦点按钮"，万一是它就会弹出资源管理器。回车只会走默认按钮（确定/关闭）。
     */
    private static void dismissStartupNotices(java.awt.Robot robot, Path stateFile)
            throws InterruptedException {
        String mainTitle = com.billing.infra.Messages.App.WINDOW_TITLE;
        Thread.sleep(2000);
        for (int i = 0; i < 5; i++) {
            String title = readState(stateFile).getProperty("focused.title", "");
            if (mainTitle.equals(title)) {
                return;
            }
            tap(robot, java.awt.event.KeyEvent.VK_ENTER);
            Thread.sleep(900);
        }
    }

    /**
     * 把焦点移到指定类型的控件上，再用空格激活它。
     *
     * <p>为什么不用"回车提交"：JavaFX 里回车会不会走到默认按钮，取决于当前焦点控件是否把它吃掉
     * （{@code TextArea} 就会，这也是上一版验收卡在错误提示上的原因）。TAB 找控件是确定的。
     *
     * <p>为什么从输入框往后遇到的第一个按钮就是确认按钮：TAB 按场景图顺序遍历，
     * 内容区排在按钮栏之前，而按钮栏里第一个就是确认按钮。所以"先 TAB 到输入框、输入完再 TAB 到
     * 按钮"不会误触到旁边的取消。
     */
    private static void activateControl(java.awt.Robot robot, Path stateFile, String nodeType,
                                       int tries) throws Exception {
        focusControl(robot, stateFile, nodeType, tries);
        tap(robot, java.awt.event.KeyEvent.VK_SPACE);
    }

    /** TAB 直到焦点落在指定类型的控件上；停不下来就报错并带上当前焦点，不静默继续。 */
    private static void focusControl(java.awt.Robot robot, Path stateFile, String nodeType,
                                     int tries) throws Exception {
        for (int i = 0; i <= tries; i++) {
            if (nodeType.equals(focusOwnerType(stateFile))) {
                return;
            }
            tap(robot, java.awt.event.KeyEvent.VK_TAB);
            Thread.sleep(400);
        }
        throw new AssertionError("按 TAB " + tries + " 次仍未把焦点移到 " + nodeType
                + "；当前焦点是 " + readState(stateFile).getProperty("focused.node", "（未知）"));
    }

    private static String focusOwnerType(Path stateFile) {
        String node = readState(stateFile).getProperty("focused.node", "");
        int hash = node.indexOf('#');
        return hash < 0 ? node : node.substring(0, hash);
    }

    /**
     * 抓一张整屏，并把"这一刻的窗口几何"一起存下来。
     *
     * <p>为什么抓整屏再裁，而不是直接抓窗口矩形：窗口矩形要在<b>测试进程</b>里用，
     * 而它来自<b>子进程</b>的 JavaFX 逻辑坐标（1.5 倍缩放下的 1440×900）。
     * 两个进程交替读写的这一刻，窗口可能正在交接，直接抓矩形很容易抓到"上一扇窗的位置"。
     * 抓整屏 + 同一时刻的状态快照，把裁剪推迟到证据已经落盘之后，就不存在这个竞态。
     *
     * <p>对话框与主窗口都是置顶的（见 {@code CaptureLauncher}），因此整屏里的应用窗口
     * 不会被别的程序遮挡，裁剪出来就是窗口自身的内容。
     */
    private static void snapshot(java.awt.Robot robot, java.awt.Dimension screen, Path stateFile,
                                 Path out, String name) throws Exception {
        javax.imageio.ImageIO.write(robot.createScreenCapture(new java.awt.Rectangle(screen)),
                "png", out.resolve(name + ".png").toFile());
        Files.copy(stateFile, out.resolve(name + ".properties"),
                java.nio.file.StandardCopyOption.REPLACE_EXISTING);
    }

    private static void tap(java.awt.Robot robot, int key) {
        robot.keyPress(key);
        robot.keyRelease(key);
    }

    private static void typeDigits(java.awt.Robot robot, String digits) {
        for (int i = 0; i < digits.length(); i++) {
            tap(robot, java.awt.event.KeyEvent.VK_0 + digits.charAt(i) - '0');
        }
    }

    private static void captureDesktop(java.awt.Robot robot, java.awt.Rectangle bounds, Path target)
            throws java.io.IOException {
        javax.imageio.ImageIO.write(robot.createScreenCapture(bounds), "png", target.toFile());
    }

    // ==================================================================
    // 渲染
    // ==================================================================

    /**
     * 对着一个**已存在的数据目录**渲染全部页面。
     *
     * <p>只读：{@code Database.open} 会跑一次迁移检查（已是最新则什么都不做），
     * 渲染过程不写入任何账单。数据目录由调用方指定，工具不会去猜。
     */
    private void renderExistingLedger(Path outputDir, Path home) throws Exception {
        AppPaths paths = AppPaths.resolve(home, home.resolve("_fallback"));
        Database database = Database.open(paths, AppVersion.SCHEMA_VERSION, AppVersion.VERSION);
        AppContext.install(readOnlyContext(paths, database));
        try {
            System.out.printf("对着现有账本渲染：%s（账单 %d 笔）%n",
                    paths.databaseFile(),
                    com.billing.db.DbStatistics.transactionCount(database.connections()));

            renderShell(outputDir, "01-shell-dashboard-light", ThemeManager.THEME_LIGHT, 0);
            renderShell(outputDir, "02-shell-dashboard-dark", ThemeManager.THEME_DARK, 0);
            for (NavItem item : implementedPages()) {
                renderPage(outputDir, "page-" + item.name().toLowerCase(), item,
                        ThemeManager.THEME_LIGHT, 0);
            }
            Files.write(outputDir.resolve("_failures.txt"),
                    FAILURES.isEmpty() ? List.of("（无渲染异常）") : FAILURES,
                    StandardCharsets.UTF_8);
            org.junit.jupiter.api.Assertions.assertTrue(FAILURES.isEmpty(),
                    "以下页面渲染失败：" + FAILURES);
        } finally {
            database.close();
        }
    }

    /** 渲染整个外壳（侧边栏 + 顶栏 + 总览页）。 */
    private void renderShell(Path outputDir, String name, String themeId, int sizeIndex)
            throws Exception {
        render(outputDir.resolve(name + ".png"), themeId, sizeIndex, 1.0,
                () -> load("/fxml/shell.fxml"));
    }

    /** 按指定字号倍数渲染外壳（用于高 DPI / 大字号走查）。 */
    private void renderShell(Path outputDir, String name, String themeId, int sizeIndex, double fontScale)
            throws Exception {
        render(outputDir.resolve(name + ".png"), themeId, sizeIndex, fontScale,
                () -> load("/fxml/shell.fxml"));
    }

    /** 以验收指定的逻辑窗口尺寸显示真实 Stage 后截图。 */
    private void renderShellAt(Path outputDir, String name, String themeId,
                               int width, int height, double fontScale) throws Exception {
        renderAt(outputDir.resolve(name + ".png"), themeId, width, height, fontScale,
                () -> load("/fxml/shell.fxml"));
    }

    /** 渲染单个页面（独立于外壳，便于逐页走查）。 */
    private void renderPage(Path outputDir, String name, NavItem item, String themeId, int sizeIndex)
            throws Exception {
        render(outputDir.resolve(name + ".png"), themeId, sizeIndex, 1.0, () -> {
            Parent page = load(item.fxmlPath());
            Object controller = page.getProperties().get("snapshot.controller");
            if (controller instanceof PageController pc) {
                // 必须真的刷新一次：不然截出来的是"有控件但表格空的"中间态
                pc.onShow();
            }
            return page;
        });
    }

    /** 按验收指定尺寸与字号渲染单个真实页面。 */
    private void renderPageAt(Path outputDir, String name, NavItem item, String themeId,
                              int width, int height, double fontScale) throws Exception {
        renderAt(outputDir.resolve(name + ".png"), themeId, width, height, fontScale, () -> {
            Parent page = load(item.fxmlPath());
            Object controller = page.getProperties().get("snapshot.controller");
            if (controller instanceof PageController pc) {
                pc.onShow();
            }
            return page;
        });
    }

    private void renderFamilyTabAt(Path outputDir, String name, int tabIndex, String themeId,
                                   int width, int height, double fontScale) throws Exception {
        renderAt(outputDir.resolve(name + ".png"), themeId, width, height, fontScale, () -> {
            Parent page = load(NavItem.FAMILY.fxmlPath());
            Object controller = page.getProperties().get("snapshot.controller");
            if (controller instanceof PageController pc) pc.onShow();
            var tabs = findTabPane(page);
            if (tabs != null) tabs.getSelectionModel().select(tabIndex);
            return page;
        });
    }

    private void renderRecurringTabAt(Path outputDir, String name, int tabIndex, String themeId,
                                      int width, int height, double fontScale) throws Exception {
        renderAt(outputDir.resolve(name + ".png"), themeId, width, height, fontScale, () -> {
            Parent page = load(NavItem.RECURRING.fxmlPath());
            Object controller = page.getProperties().get("snapshot.controller");
            if (controller instanceof PageController pc) pc.onShow();
            if (page.lookup("#tabPane") instanceof javafx.scene.control.TabPane tabs) {
                tabs.getSelectionModel().select(tabIndex);
            }
            return page;
        });
    }

    private void renderPageTabAt(Path outputDir, String name, NavItem item, int tabIndex,
                                 String themeId, int width, int height, double fontScale)
            throws Exception {
        renderAt(outputDir.resolve(name + ".png"), themeId, width, height, fontScale, () -> {
            Parent page = load(item.fxmlPath());
            Object controller = page.getProperties().get("snapshot.controller");
            if (controller instanceof PageController pc) pc.onShow();
            if (page.lookup("#tabPane") instanceof javafx.scene.control.TabPane tabs) {
                tabs.getSelectionModel().select(tabIndex);
            }
            return page;
        });
    }

    /**
     * 报表页签截图：页签数据是异步按需装载的，必须比普通页面多等若干脉冲，
     * 否则会把“loading/空表”当成最终视觉证据。这里只等待脉冲，不伪造数据。
     */
    private void renderReportTabAt(Path outputDir, String name, int tabIndex, String themeId,
                                   int width, int height, double fontScale) throws Exception {
        renderAt(outputDir.resolve(name + ".png"), themeId, width, height, fontScale, () -> {
            Parent page = load(NavItem.REPORT.fxmlPath());
            Object controller = page.getProperties().get("snapshot.controller");
            if (controller instanceof PageController pc) pc.onShow();
            if (tabIndex > 0
                    && page.lookup("#tabPane") instanceof javafx.scene.control.TabPane tabs) {
                tabs.getSelectionModel().select(tabIndex);
            }
            return page;
        }, 160, stage -> { });
    }

    private static javafx.scene.control.TabPane findTabPane(javafx.scene.Node node) {
        if (node instanceof javafx.scene.control.TabPane tabs
                && "collaborationTabs".equals(tabs.getId())) return tabs;
        if (node instanceof javafx.scene.control.ScrollPane scroll && scroll.getContent() != null) {
            javafx.scene.control.TabPane found = findTabPane(scroll.getContent());
            if (found != null) return found;
        }
        if (node instanceof Parent parent) {
            for (javafx.scene.Node child : parent.getChildrenUnmodifiable()) {
                javafx.scene.control.TabPane found = findTabPane(child);
                if (found != null) return found;
            }
        }
        return null;
    }

    /** 第一批四个页面的真实操作对话框，使用隔离演示账本且不提交任何操作。 */
    private void renderBatch1Dialogs(Path outputDir) throws Exception {
        renderDialog(outputDir.resolve("batch1-txn-void-dialog.png"), () -> {
            Alert alert = new Alert(Alert.AlertType.CONFIRMATION);
            alert.setTitle("作废账单");
            alert.setHeaderText("是否作废这笔 ¥128.00 的账单？");
            alert.setContentText("作废后不计入统计，可在账单列表中恢复。此截图不会执行操作。");
            ButtonType danger = new ButtonType("作废", ButtonBar.ButtonData.OK_DONE);
            ButtonType cancel = new ButtonType("取消", ButtonBar.ButtonData.CANCEL_CLOSE);
            alert.getButtonTypes().setAll(danger, cancel);
            alert.getDialogPane().lookupButton(danger).getStyleClass().add("danger-button");
            return alert;
        });
        renderDialog(outputDir.resolve("batch1-new-txn-confirm-dialog.png"), () ->
                new SaveConfirmDialog(null, List.of(SaveOutcome.Warning.of(
                        SaveOutcome.Warning.Kind.ABNORMAL_AMOUNT,
                        "金额明显高于近期同类账单，请确认金额和账户是否正确。"))));
        renderDialog(outputDir.resolve("batch1-account-create-dialog.png"), () ->
                new AccountEditDialog(null, null));
        renderDialog(outputDir.resolve("batch1-category-create-dialog.png"), () -> {
            Alert alert = new Alert(Alert.AlertType.CONFIRMATION);
            alert.setTitle("新增分类");
            alert.setHeaderText("填写新的支出分类名称");
            alert.getDialogPane().setContent(new TextField());
            alert.getDialogPane().setMinWidth(440);
            alert.getButtonTypes().setAll(
                    new ButtonType("创建", ButtonBar.ButtonData.OK_DONE),
                    new ButtonType("取消", ButtonBar.ButtonData.CANCEL_CLOSE));
            return alert;
        });
    }

    private void renderBatch2Dialogs(Path outputDir) throws Exception {
        renderDialog(outputDir.resolve("batch2-member-deactivate-dialog.png"), () -> {
            Alert alert = new Alert(Alert.AlertType.CONFIRMATION);
            alert.setTitle("停用成员登录");
            alert.setHeaderText("是否停用成员“小林”的本地登录？");
            alert.setContentText("已有账单与归属会保留；该成员的现有会话将失效。此截图不会执行操作。");
            ButtonType danger = new ButtonType("停用登录", ButtonBar.ButtonData.OK_DONE);
            alert.getButtonTypes().setAll(danger,
                    new ButtonType("取消", ButtonBar.ButtonData.CANCEL_CLOSE));
            alert.getDialogPane().lookupButton(danger).getStyleClass().add("danger-button");
            return alert;
        });
        renderDialog(outputDir.resolve("batch2-privacy-grant-dialog.png"), () -> {
            Alert alert = new Alert(Alert.AlertType.CONFIRMATION);
            alert.setTitle("确认隐私授权");
            alert.setHeaderText("允许“小林”查看所选私人账户？");
            alert.setContentText("授权后，对方可在列表、统计与报表中看到该资源；你可以随时撤销。保存前仍需验证当前凭据。");
            alert.getButtonTypes().setAll(
                    new ButtonType("继续验证", ButtonBar.ButtonData.OK_DONE),
                    new ButtonType("取消", ButtonBar.ButtonData.CANCEL_CLOSE));
            return alert;
        });
        renderDialog(outputDir.resolve("batch2-privacy-revoke-dialog.png"), () -> {
            Alert alert = new Alert(Alert.AlertType.CONFIRMATION);
            alert.setTitle("撤销隐私授权");
            alert.setHeaderText("撤销“小林”对“账户 · 支付宝”的查看权限？");
            javafx.scene.control.Label detail = new javafx.scene.control.Label(
                    "撤销并验证身份后，对方将立即无法在列表、统计和报表中查看该资源。");
            detail.setWrapText(true);
            detail.setMaxWidth(500);
            alert.getDialogPane().setContent(detail);
            alert.getDialogPane().setMinWidth(540);
            ButtonType danger = new ButtonType("撤销授权", ButtonBar.ButtonData.OK_DONE);
            alert.getButtonTypes().setAll(danger,
                    new ButtonType("取消", ButtonBar.ButtonData.CANCEL_CLOSE));
            alert.getDialogPane().lookupButton(danger).getStyleClass().add("danger-button");
            return alert;
        });
        renderDialog(outputDir.resolve("batch2-credential-change-dialog.png"), () -> {
            Alert alert = new Alert(Alert.AlertType.CONFIRMATION);
            alert.setTitle("修改本地登录凭据");
            alert.setHeaderText("验证当前 PIN 或密码");
            javafx.scene.control.PasswordField field = new javafx.scene.control.PasswordField();
            field.setPromptText("当前 PIN 或密码");
            alert.getDialogPane().setContent(field);
            alert.getDialogPane().setMinWidth(460);
            alert.getButtonTypes().setAll(
                    new ButtonType("下一步", ButtonBar.ButtonData.OK_DONE),
                    new ButtonType("取消", ButtonBar.ButtonData.CANCEL_CLOSE));
            return alert;
        });
    }

    private void renderBatch3Dialogs(Path outputDir) throws Exception {
        var services = AppContext.current().services();
        BudgetViewModel budget = new BudgetViewModel(services.budgetService(),
                services.categoryService(), services.familyFinanceService(), services.securitySession());
        budget.reload();
        renderDialog(outputDir.resolve("batch3-budget-create-dialog.png"), () ->
                new BudgetEditDialog(null, budget, null));

        RecurringViewModel recurring = new RecurringViewModel(services.recurringService(),
                services.accountService(), services.categoryService(), services.memberService(),
                services.familyFinanceService(), services.securitySession());
        recurring.reload();
        renderDialog(outputDir.resolve("batch3-recurring-create-dialog.png"), () ->
                new RecurringEditDialog(null, recurring, null));
        renderDialog(outputDir.resolve("batch3-recurring-confirm-dialog.png"), () ->
                new OccurrenceConfirmDialog(null, "2026-10-18 · 水电费 · ¥168.00",
                        Money.parse("168.00"), LocalDate.now()));
        renderDialog(outputDir.resolve("batch3-savings-create-dialog.png"), () -> {
            Alert alert = new Alert(Alert.AlertType.CONFIRMATION);
            alert.setTitle("新增储蓄目标");
            alert.setHeaderText("创建一个新的目标记录");
            javafx.scene.layout.VBox content = new javafx.scene.layout.VBox(8,
                    new javafx.scene.control.Label("目标名称：全家旅行"),
                    new javafx.scene.control.Label("目标金额：¥30,000.00"),
                    new javafx.scene.control.Label("这只是目标记录，不会自动转账或冻结资金。"));
            alert.getDialogPane().setContent(content);
            alert.getButtonTypes().setAll(new ButtonType("创建", ButtonBar.ButtonData.OK_DONE),
                    new ButtonType("取消", ButtonBar.ButtonData.CANCEL_CLOSE));
            return alert;
        });
    }

    private void renderDialog(Path target, java.util.function.Supplier<Dialog<?>> supplier)
            throws Exception {
        CountDownLatch done = new CountDownLatch(1);
        Platform.runLater(() -> {
            Dialog<?> dialog = null;
            try {
                dialog = supplier.get();
                dialog.show();
                Dialog<?> shown = dialog;
                Scene scene = shown.getDialogPane().getScene();
                scene.getStylesheets().addAll(
                        resource(ThemeManager.stylesheetOf(ThemeManager.THEME_LIGHT)).toExternalForm(),
                        resource("/css/base.css").toExternalForm());
                afterPulses(scene, 4, () -> {
                    try {
                        shown.getDialogPane().applyCss();
                        shown.getDialogPane().layout();
                        WritableImage image = shown.getDialogPane().snapshot(null, null);
                        writePng(image, target);
                    } catch (Throwable t) {
                        FAILURES.add(target.getFileName() + " -> " + t);
                    } finally {
                        shown.close();
                        done.countDown();
                    }
                });
            } catch (Throwable t) {
                FAILURES.add(target.getFileName() + " -> " + t);
                if (dialog != null) {
                    dialog.close();
                }
                done.countDown();
            }
        });
        if (!done.await(30, TimeUnit.SECONDS)) {
            throw new AssertionError("对话框渲染超时：" + target.getFileName());
        }
    }

    /** 截取应用真实的危险操作对话框，并通过关闭窗口取消，绝不执行操作。 */
    private void renderDangerousConfirmation(Path target, String title, String question,
            String consequence, String action) throws Exception {
        CountDownLatch done = new CountDownLatch(1);
        Platform.runLater(() -> {
            Platform.runLater(() -> {
                javafx.stage.Stage dialogStage = javafx.stage.Window.getWindows().stream()
                        .filter(javafx.stage.Window::isShowing)
                        .filter(javafx.stage.Stage.class::isInstance)
                        .map(javafx.stage.Stage.class::cast)
                        .filter(stage -> title.equals(stage.getTitle()))
                        .findFirst().orElse(null);
                if (dialogStage == null) {
                    FAILURES.add(target.getFileName() + " -> 未找到实际确认弹窗");
                    done.countDown();
                    return;
                }
                Scene scene = dialogStage.getScene();
                scene.getStylesheets().addAll(
                        resource(ThemeManager.stylesheetOf(ThemeManager.THEME_LIGHT)).toExternalForm(),
                        resource("/css/base.css").toExternalForm());
                afterPulses(scene, 4, () -> {
                    try {
                        scene.getRoot().applyCss();
                        scene.getRoot().layout();
                        writePng(scene.getRoot().snapshot(null, null), target);
                    } catch (Throwable t) {
                        FAILURES.add(target.getFileName() + " -> " + t);
                    } finally {
                        dialogStage.close();
                        done.countDown();
                    }
                });
            });
            com.billing.ui.confirm.ConfirmDialogs.confirmDangerous(null, title, question,
                    consequence, action);
        });
        if (!done.await(30, TimeUnit.SECONDS)) {
            throw new AssertionError("确认弹窗渲染超时：" + target.getFileName());
        }
    }

    /**
     * 渲染一张图：建场景 → 等若干次脉冲 → 截图写盘。
     *
     * <h2>为什么要"等脉冲"而不是直接 layout</h2>
     * JavaFX 的布局是<b>按脉冲推进</b>的。在一帧里调一次 {@code layout()}，嵌套容器
     * （外壳里的页面、图表、表格视口）常常还没算出高度，截出来会得到"只有第一行、下面大片空白"的
     * 假象——那是截图方式的假象，不是界面的问题。每多一次 {@code Platform.runLater} 就让 FX 线程
     * 回到事件循环一次，从而真正推进一步；几次之后布局就收敛了。
     *
     * <p>这样既拿到了稳定结果，也不需要弹出真实窗口（避免截图时满屏闪窗）。
     */
    private void render(Path target, String themeId, int sizeIndex, double fontScale,
                        RootSupplier rootSupplier) throws Exception {
        int[] size = SIZES[sizeIndex];
        renderAt(target, themeId, size[0], size[1], fontScale, rootSupplier);
    }

    /**
     * 显示真实 JavaFX Stage，等待布局与控制器数据收敛，再抓取窗口内容。
     * 这不是 Scene Builder/FXML 静态预览：控制器、授权会话、服务与临时 SQLite 都已实际运行。
     */
    private void renderAt(Path target, String themeId, int width, int height, double fontScale,
                          RootSupplier rootSupplier) throws Exception {
        renderAt(target, themeId, width, height, fontScale, rootSupplier, 5, stage -> { });
    }

    private void renderAt(Path target, String themeId, int width, int height, double fontScale,
                          RootSupplier rootSupplier, java.util.function.Consumer<Stage> stageSetup)
            throws Exception {
        renderAt(target, themeId, width, height, fontScale, rootSupplier, 5, stageSetup);
    }

    private void renderAt(Path target, String themeId, int width, int height, double fontScale,
                          RootSupplier rootSupplier, int pulses,
                          java.util.function.Consumer<Stage> stageSetup) throws Exception {
        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Platform.runLater(() -> {
            javafx.stage.Stage stage = null;
            try {
                Parent root = rootSupplier.get();
                if (fontScale != 1.0) {
                    // 与 ThemeManager.applyFontScale 同一条路径：改根节点上的基准字号，
                    // base.css 里所有字号都是 em，因此整界面等比缩放
                    root.setStyle(String.format(java.util.Locale.ROOT, "-fx-font-size: %.1fpx;",
                            ThemeManager.BASE_FONT_SIZE * fontScale));
                }
                ThemeManager.updateFontScaleStyleClass(root, fontScale);
                Scene scene = new Scene(root, width, height);
                scene.getStylesheets().addAll(
                        resource(ThemeManager.stylesheetOf(themeId)).toExternalForm(),
                        resource("/css/base.css").toExternalForm());
                stage = new javafx.stage.Stage();
                stage.setScene(scene);
                stage.show();
                stageSetup.accept(stage);
                // Stage 的宽高包含 Windows 标题栏与边框，而验收尺寸指内容视口。
                // 先 show() 才能知道装饰尺寸，再反推外窗大小，保证 Scene 精确等于目标像素。
                stage.setWidth(width + (stage.getWidth() - scene.getWidth()));
                stage.setHeight(height + (stage.getHeight() - scene.getHeight()));
                final javafx.stage.Stage shownStage = stage;
                afterPulses(scene, pulses, () -> {
                    try {
                        root.applyCss();
                        root.layout();
                        javafx.scene.image.WritableImage viewport = new javafx.scene.image.WritableImage(
                                (int) Math.round(scene.getWidth()), (int) Math.round(scene.getHeight()));
                        writePng(scene.snapshot(viewport), target);
                    } catch (Throwable t) {
                        FAILURES.add(target.getFileName() + " -> " + t);
                    } finally {
                        shownStage.close();
                        done.countDown();
                    }
                });
            } catch (Throwable t) {
                FAILURES.add(target.getFileName() + " -> " + t);
                if (stage != null) {
                    stage.close();
                }
                done.countDown();
            }
        });
        if (!done.await(90, TimeUnit.SECONDS)) {
            throw new AssertionError("界面渲染超时：" + target.getFileName());
        }
        if (failure.get() != null) {
            throw new AssertionError("界面渲染失败：" + failure.get(), failure.get());
        }
    }

    private void renderLoginStage(Path outputDir, String name, boolean pinStep) throws Exception {
        AtomicReference<com.billing.ui.security.LoginController> controller = new AtomicReference<>();
        renderAt(outputDir.resolve(name + ".png"), ThemeManager.THEME_LIGHT,
                820, 580, 1.0, () -> {
                    FXMLLoader loader = new FXMLLoader(resource("/fxml/login.fxml"));
                    Parent root = loader.load();
                    controller.set(loader.getController());
                    return root;
                }, stage -> {
                    try {
                        var configure = com.billing.ui.security.LoginController.class
                                .getDeclaredMethod("configure", Stage.class);
                        configure.setAccessible(true);
                        configure.invoke(controller.get(), stage);
                        if (pinStep) {
                            ((javafx.scene.control.Button) stage.getScene().getRoot()
                                    .lookup("#btnContinue")).fire();
                        }
                    } catch (ReflectiveOperationException failure) {
                        throw new IllegalStateException("登录窗口初始化失败", failure);
                    }
                });
    }

    /**
     * 等 {@code pulses} 次界面脉冲后执行 {@code action}。
     *
     * <p>{@code scene} 只是用来把场景留在作用域内（否则可能在截到图之前被回收）。
     */
    private void afterPulses(Scene scene, int pulses, Runnable action) {
        if (pulses <= 0) {
            action.run();
            return;
        }
        Platform.runLater(() -> {
            // 触碰一下场景，明确"这张图属于它"，同时避免编译器把它优化掉
            scene.getWindow();
            afterPulses(scene, pulses - 1, action);
        });
    }

    /**
     * 把 {@code WritableImage} 写成 PNG。
     *
     * <p>先把像素整块搬进 {@code BufferedImage}（一次 {@code setRGB} 比逐像素快得多），
     * 再交给 {@code ImageIO}——这样就不需要 javafx-swing 模块。
     */
    private static void writePng(WritableImage image, Path target) throws Exception {
        int width = (int) image.getWidth();
        int height = (int) image.getHeight();
        int[] pixels = new int[width * height];
        image.getPixelReader().getPixels(0, 0, width, height,
                PixelFormat.getIntArgbInstance(), pixels, 0, width);

        BufferedImage buffered = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        buffered.setRGB(0, 0, width, height, pixels, 0, width);
        javax.imageio.ImageIO.write(buffered, "png", target.toFile());
    }

    private Parent load(String fxmlPath) throws Exception {
        FXMLLoader loader = new FXMLLoader(UiSnapshotTool.class.getResource(fxmlPath));
        Parent root = loader.load();
        root.getProperties().put("snapshot.controller", loader.getController());
        return root;
    }

    private java.net.URL resource(String path) {
        java.net.URL url = UiSnapshotTool.class.getResource(path);
        if (url == null) {
            throw new IllegalStateException("缺少资源：" + path);
        }
        return url;
    }

    // ==================================================================
    // 环境与数据
    // ==================================================================

    private AppContext temporaryContext(AppPaths paths, Database database) {
        AppServices services = AppServices.create(database, paths, AppVersion.VERSION);
        long identityId = services.authenticationService().identities().get(0).id();
        services.authenticationService().initializeCredential(identityId, "PIN", "482913".toCharArray());
        services.securitySession().switchTo(services.authenticationService()
                .authenticate(identityId, "482913".toCharArray()));
        return AppContext.normal(paths, AppConfig.empty(), (SingleInstanceLock) null, database,
                services);
    }

    /** 现有账本严格只读走查：不知道用户凭据，因此不创建、不修改任何身份信息。 */
    private AppContext readOnlyContext(AppPaths paths, Database database) {
        AppServices services = AppServices.create(database, paths, AppVersion.VERSION);
        return AppContext.normal(paths, AppConfig.empty(), (SingleInstanceLock) null, database,
                services);
    }

    private static List<NavItem> implementedPages() {
        List<NavItem> pages = new ArrayList<>();
        for (NavItem item : NavItem.values()) {
            if (item.fxmlPath() != null && item != NavItem.DASHBOARD) {
                pages.add(item);
            }
        }
        return pages;
    }

    /**
     * 造一份"像真的用了半年"的数据。
     *
     * <p>刻意让各页面都有内容：账单要有收支两个方向与跨月数据（趋势图才有形状）、
     * 预算要接近超支阈值（进度条才有颜色）、固定账单要有待确认草稿（状态栏那行才不是"无"）、
     * 账户要有正负两种余额。全部走 Service，不碰 Repository——
     * 截图工具不该成为绕过业务规则的后门。
     */
    private static void seedRichData(AppServices services) {
        long cash = services.accounts().findByName("现金").orElseThrow().id();
        var actor = services.securitySession().currentOrNull();
        var finance = services.familyFinanceService();
        services.accessControlService().assign(actor, com.billing.domain.SecuredResourceType.ACCOUNT,
                cash, actor.memberId(), com.billing.domain.DataVisibility.FAMILY);
        long bank = finance.createAccount(actor,
                new com.billing.service.AccountService.CreateCommand("工资卡", AccountType.BANK_CARD,
                        Money.parse("18650.00"), null),
                com.billing.domain.DataVisibility.FAMILY);
        long wechat = finance.createAccount(actor,
                new com.billing.service.AccountService.CreateCommand("微信零钱", AccountType.WECHAT,
                        Money.parse("386.50"), null),
                com.billing.domain.DataVisibility.FAMILY);
        long alipay = finance.createAccount(actor,
                new com.billing.service.AccountService.CreateCommand("支付宝", AccountType.ALIPAY,
                        Money.parse("1240.00"), null),
                com.billing.domain.DataVisibility.PRIVATE);

        long food = services.categoryService().resolveByName("买菜", CategoryType.EXPENSE)
                .orElseThrow().id();
        long meal = services.categoryService().resolveByName("外卖", CategoryType.EXPENSE)
                .orElseThrow().id();
        long rent = services.categoryService().resolveByName("房租", CategoryType.EXPENSE)
                .orElseThrow().id();
        long salary = services.categoryService().resolveByName("工资", CategoryType.INCOME)
                .orElseThrow().id();
        long bonus = services.categoryService().resolveByName("奖金", CategoryType.INCOME)
                .orElseThrow().id();

        LocalDate today = LocalDate.now();
        int[] dayOffsets = {0, -1, -2, -4, -6, -9, -13, -17, -21, -26, -33, -40, -51, -63};
        String[] amounts = {"68.50", "125.00", "43.20", "210.00", "86.30", "320.00", "55.00",
                "148.60", "92.40", "260.00", "77.50", "130.00", "61.80", "240.00"};
        for (int i = 0; i < dayOffsets.length; i++) {
            finance.createTransaction(actor, TransactionCommand
                    .expense(Money.parse(amounts[i]), i % 3 == 0 ? wechat : cash,
                            i % 4 == 0 ? meal : food, today.plusDays(dayOffsets[i]).atTime(12, 30))
                    .withRemark(i % 3 == 0 ? "午餐" : "超市买菜")
                    .confirmedByUser(), com.billing.domain.DataVisibility.FAMILY);
        }
        for (int monthsAgo = 0; monthsAgo < 4; monthsAgo++) {
            finance.createTransaction(actor, TransactionCommand
                    .income(Money.parse("16800.00"), bank, salary,
                            today.minusMonths(monthsAgo).withDayOfMonth(10).atTime(9, 0))
                    .withRemark("月薪").confirmedByUser(), com.billing.domain.DataVisibility.FAMILY);
            finance.createTransaction(actor, TransactionCommand
                    .expense(Money.parse("4800.00"), bank, rent,
                            today.minusMonths(monthsAgo).withDayOfMonth(5).atTime(10, 0))
                    .withRemark("房租").confirmedByUser(), com.billing.domain.DataVisibility.FAMILY);
        }
        finance.createTransaction(actor, TransactionCommand
                .income(Money.parse("5000.00"), alipay, bonus, today.minusDays(8).atTime(15, 40))
                .withRemark("季度奖金").confirmedByUser(), com.billing.domain.DataVisibility.PRIVATE);
        // 转账：账户页与账单页都要能看到"转账"这个方向（它既不是收入也不是支出）
        finance.createTransaction(actor, TransactionCommand
                .transfer(Money.parse("3000.00"), bank, wechat, today.minusDays(3).atTime(20, 10))
                .withRemark("转生活费").confirmedByUser(), com.billing.domain.DataVisibility.FAMILY);

        finance.saveBudget(actor, BudgetPeriod.MONTH, BudgetPeriod.MONTH.keyOf(today), null,
                Money.parse("12000.00"), 80, 100, 120, "家庭月预算",
                com.billing.domain.DataVisibility.FAMILY);
        finance.createSavingsGoal(actor, "全家旅行", Money.parse("30000.00"),
                Money.parse("18600.00"), today.plusMonths(5),
                com.billing.domain.DataVisibility.FAMILY);
        finance.createSavingsGoal(actor, "孩子教育金", Money.parse("50000.00"),
                Money.parse("12500.00"), today.plusYears(2),
                com.billing.domain.DataVisibility.PERSONAL_SHARED);
        finance.createRecurringRule(actor, "房租", TxnType.EXPENSE, Money.parse("4800.00"),
                bank, rent, RecurrenceFrequency.MONTHLY, 1, today.minusMonths(1).withDayOfMonth(5),
                null, "每月房租", com.billing.domain.DataVisibility.FAMILY);
        finance.generateDueRecurring(actor, today);

        long memberIdentity = services.familyCollaborationService()
                .createMember(actor, "小林", com.billing.domain.FamilyRole.MEMBER);
        services.authenticationService().initializeCredential(memberIdentity, "PIN",
                "135790".toCharArray());
        long guestIdentity = services.familyCollaborationService()
                .createMember(actor, "访客", com.billing.domain.FamilyRole.GUEST);
        services.authenticationService().initializeCredential(guestIdentity, "PIN",
                "246802".toCharArray());
        services.familyCollaborationService().grant(actor, memberIdentity,
                com.billing.domain.SecuredResourceType.ACCOUNT, alipay);
    }

    private static void seedPlanningSingleData(AppServices services) {
        var actor = services.securitySession().requireCurrent();
        long cash = services.accounts().findByName("现金").orElseThrow().id();
        long food = services.categoryService().resolveByName("买菜", CategoryType.EXPENSE)
                .orElseThrow().id();
        LocalDate today = LocalDate.now();
        services.familyFinanceService().saveBudget(actor, BudgetPeriod.MONTH,
                BudgetPeriod.MONTH.keyOf(today), null, Money.parse("6000.00"),
                80, 100, 120, "本月家庭预算", com.billing.domain.DataVisibility.FAMILY);
        services.familyFinanceService().createSavingsGoal(actor, "周末短途旅行",
                Money.parse("8000.00"), Money.parse("3200.00"), today.plusMonths(3),
                com.billing.domain.DataVisibility.FAMILY);
        services.familyFinanceService().createRecurringRule(actor, "每月生活费", TxnType.EXPENSE,
                Money.parse("1200.00"), cash, food, RecurrenceFrequency.MONTHLY, 1,
                today.plusDays(3), null, "单条布局验收", com.billing.domain.DataVisibility.FAMILY);
    }

    private static void seedAdditionalPlanningData(AppServices services) {
        var actor = services.securitySession().requireCurrent();
        var finance = services.familyFinanceService();
        LocalDate today = LocalDate.now();
        String period = BudgetPeriod.MONTH.keyOf(today);
        long cash = services.accounts().findByName("现金").orElseThrow().id();
        long food = services.categoryService().resolveByName("买菜", CategoryType.EXPENSE)
                .orElseThrow().id();
        long meal = services.categoryService().resolveByName("外卖", CategoryType.EXPENSE)
                .orElseThrow().id();
        long rent = services.categoryService().resolveByName("房租", CategoryType.EXPENSE)
                .orElseThrow().id();
        finance.saveBudget(actor, BudgetPeriod.MONTH, period, food, Money.parse("1800.00"),
                75, 90, 110, "餐饮分类预算", com.billing.domain.DataVisibility.FAMILY);
        finance.saveBudget(actor, BudgetPeriod.MONTH, period, meal, Money.parse("900.00"),
                70, 90, 110, "外卖分类预算", com.billing.domain.DataVisibility.FAMILY);
        finance.saveBudget(actor, BudgetPeriod.MONTH, period, rent, Money.parse("5000.00"),
                80, 100, 120, "居住分类预算", com.billing.domain.DataVisibility.FAMILY);
        finance.createSavingsGoal(actor, "应急备用金", Money.parse("40000.00"),
                Money.parse("16500.00"), today.plusYears(1), com.billing.domain.DataVisibility.FAMILY);
        finance.createSavingsGoal(actor, "家电更新", Money.parse("12000.00"),
                Money.parse("4800.00"), today.plusMonths(7), com.billing.domain.DataVisibility.FAMILY);
        finance.createRecurringRule(actor, "日常买菜", TxnType.EXPENSE, Money.parse("600.00"),
                cash, food, RecurrenceFrequency.MONTHLY, 1, today.plusDays(6), null,
                "多条规则布局验收", com.billing.domain.DataVisibility.FAMILY);
        finance.createRecurringRule(actor, "周末外卖", TxnType.EXPENSE, Money.parse("180.00"),
                cash, meal, RecurrenceFrequency.MONTHLY, 1, today.plusDays(9), null,
                "多条规则布局验收", com.billing.domain.DataVisibility.FAMILY);
    }

    // ==================================================================

    private static Path outputDirOrSkip() throws Exception {
        String raw = System.getenv(OUTPUT_DIR_ENV);
        org.junit.jupiter.api.Assumptions.assumeTrue(raw != null && !raw.isBlank(),
                "未设置 " + OUTPUT_DIR_ENV + "，跳过界面截图（视觉走查工具，不是日常测试）");
        Path dir = Path.of(raw).toAbsolutePath();
        Files.createDirectories(dir);
        return dir;
    }

    /** 惰性构造页面根节点：截图时现场建，避免多次复用同一个节点（一个节点只能属于一个场景）。 */
    private interface RootSupplier {
        Parent get() throws Exception;
    }

    /** 尽力清理临时目录：截图工具不该因为清理失败而变红。 */
    private static void bestEffortDelete(Path root) {
        try (var walk = Files.walk(root)) {
            walk.sorted(Comparator.reverseOrder()).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (Exception ignored) {
                    // 留着即可
                }
            });
        } catch (Exception ignored) {
            // 留着即可
        }
    }
}
