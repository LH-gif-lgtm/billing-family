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
import com.billing.ui.PageController;
import com.billing.ui.shell.NavItem;
import com.billing.ui.shell.ThemeManager;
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

    /**
     * 可选：对着一个**已存在的数据目录**渲染（不设置时用临时账本 + 自带演示数据）。
     *
     * <p>用途：想看看"我的真实账本"或"演示数据"在各页面上的样子时用。
     * 只读，不会写入账单。
     */
    private static final String HOME_ENV = "BILLING_SNAPSHOT_HOME";

    /** 截图尺寸：默认窗口尺寸与"用户把窗口拉大"两种情况都要看到。 */
    private static final int[][] SIZES = {{1280, 800}, {1600, 1000}};

    /** 高 DPI / 大字号走查用的字号倍数（设置页最大档是 130%，这里取更极端的一档）。 */
    private static final double FONT_SCALE_150 = 1.5;

    private static final List<String> FAILURES = new ArrayList<>();

    private static boolean toolkitAvailable;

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

        // 指定了现有数据目录时，直接对着**那份真实账本**渲染（不造临时数据）。
        // 用途：给"演示数据"或用户自己的账本出一套截图，确认真实数据在各页面上的样子。
        String existingHome = System.getenv(HOME_ENV);
        if (existingHome != null && !existingHome.isBlank()) {
            renderExistingLedger(outputDir, Path.of(existingHome).toAbsolutePath());
            return;
        }

        Path temp = Files.createTempDirectory("billing-snapshot-");
        try {
            // ---------- 有数据的账本：最常被看到的状态，必须好看且信息完整 ----------
            Path richDir = temp.resolve("rich");
            Database rich = TempDb.freshDatabase(richDir);
            AppContext.install(context(TempDb.paths(richDir), rich));
            seedRichData(AppContext.current().services());

            renderShell(outputDir, "01-shell-dashboard-light", ThemeManager.THEME_LIGHT, 0);
            renderShell(outputDir, "02-shell-dashboard-dark", ThemeManager.THEME_DARK, 0);
            renderShell(outputDir, "03-shell-dashboard-large", ThemeManager.THEME_LIGHT, 1);
            // 150% 字号（设置里最大档是 130%，这里取更极端的一档）：字号缩放是否正确只能看图——
            // "数字变大了但行高没变"这类问题在代码里看不出来
            renderShell(outputDir, "04-shell-dashboard-150pct-light", ThemeManager.THEME_LIGHT, 0,
                    FONT_SCALE_150);

            for (NavItem item : implementedPages()) {
                renderPage(outputDir, "page-" + item.name().toLowerCase(), item,
                        ThemeManager.THEME_LIGHT, 0);
            }
            renderPage(outputDir, "page-txn-dark", NavItem.TXN, ThemeManager.THEME_DARK, 0);
            renderPage(outputDir, "page-accounts-dark", NavItem.ACCOUNT, ThemeManager.THEME_DARK, 0);
            renderPage(outputDir, "page-reports-large", NavItem.REPORT, ThemeManager.THEME_LIGHT, 1);
            rich.close();

            // ---------- 空账本：空状态是"用户第一次打开软件"看到的画面，不能是白板 ----------
            Path emptyDir = temp.resolve("empty");
            Database empty = TempDb.freshDatabase(emptyDir);
            AppContext.install(context(TempDb.paths(emptyDir), empty));
            renderShell(outputDir, "10-shell-empty-light", ThemeManager.THEME_LIGHT, 0);
            for (NavItem item : List.of(NavItem.DASHBOARD, NavItem.TXN, NavItem.ACCOUNT,
                    NavItem.BUDGET, NavItem.RECURRING)) {
                renderPage(outputDir, "empty-" + item.name().toLowerCase(), item,
                        ThemeManager.THEME_LIGHT, 0);
            }
            empty.close();

            Files.write(outputDir.resolve("_failures.txt"),
                    FAILURES.isEmpty() ? List.of("（无渲染异常）") : FAILURES,
                    StandardCharsets.UTF_8);
            org.junit.jupiter.api.Assertions.assertTrue(FAILURES.isEmpty(),
                    "以下页面渲染失败：" + FAILURES);
        } finally {
            bestEffortDelete(temp);
        }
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
        AppContext.install(context(paths, database));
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
        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Platform.runLater(() -> {
            try {
                Parent root = rootSupplier.get();
                if (fontScale != 1.0) {
                    // 与 ThemeManager.applyFontScale 同一条路径：改根节点上的基准字号，
                    // base.css 里所有字号都是 em，因此整界面等比缩放
                    root.setStyle(String.format(java.util.Locale.ROOT, "-fx-font-size: %.1fpx;",
                            ThemeManager.BASE_FONT_SIZE * fontScale));
                }
                Scene scene = new Scene(root, size[0], size[1]);
                scene.getStylesheets().addAll(
                        resource(ThemeManager.stylesheetOf(themeId)).toExternalForm(),
                        resource("/css/base.css").toExternalForm());
                afterPulses(scene, 5, () -> {
                    try {
                        root.applyCss();
                        root.layout();
                        writePng(root.snapshot(null, null), target);
                    } catch (Throwable t) {
                        FAILURES.add(target.getFileName() + " -> " + t);
                    } finally {
                        done.countDown();
                    }
                });
            } catch (Throwable t) {
                FAILURES.add(target.getFileName() + " -> " + t);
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

    private AppContext context(AppPaths paths, Database database) {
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
        long bank = services.accounts().insert(Account.create("工资卡", AccountType.BANK_CARD,
                Money.parse("18650.00")));
        long wechat = services.accounts().insert(Account.create("微信零钱", AccountType.WECHAT,
                Money.parse("386.50")));
        long alipay = services.accounts().insert(Account.create("支付宝", AccountType.ALIPAY,
                Money.parse("1240.00")));
        services.accounts().insert(Account.create("信用卡", AccountType.OTHER,
                Money.parse("2380.00")));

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
            services.transactionService().create(TransactionCommand
                    .expense(Money.parse(amounts[i]), i % 3 == 0 ? wechat : cash,
                            i % 4 == 0 ? meal : food, today.plusDays(dayOffsets[i]).atTime(12, 30))
                    .withRemark(i % 3 == 0 ? "午餐" : "超市买菜")
                    .confirmedByUser());
        }
        for (int monthsAgo = 0; monthsAgo < 4; monthsAgo++) {
            services.transactionService().create(TransactionCommand
                    .income(Money.parse("16800.00"), bank, salary,
                            today.minusMonths(monthsAgo).withDayOfMonth(10).atTime(9, 0))
                    .withRemark("月薪").confirmedByUser());
            services.transactionService().create(TransactionCommand
                    .expense(Money.parse("4800.00"), bank, rent,
                            today.minusMonths(monthsAgo).withDayOfMonth(5).atTime(10, 0))
                    .withRemark("房租").confirmedByUser());
        }
        services.transactionService().create(TransactionCommand
                .income(Money.parse("5000.00"), alipay, bonus, today.minusDays(8).atTime(15, 40))
                .withRemark("季度奖金").confirmedByUser());
        // 转账：账户页与账单页都要能看到"转账"这个方向（它既不是收入也不是支出）
        services.transactionService().create(TransactionCommand
                .transfer(Money.parse("3000.00"), bank, alipay, today.minusDays(3).atTime(20, 10))
                .withRemark("转生活费").confirmedByUser());

        services.budgetService().save(BudgetPeriod.MONTH, BudgetPeriod.MONTH.keyOf(today), null,
                Money.parse("6000.00"), 80, 100, 120, null);
        services.budgetService().save(BudgetPeriod.MONTH, BudgetPeriod.MONTH.keyOf(today), food,
                Money.parse("1500.00"), 80, 100, 120, null);
        services.budgetService().save(BudgetPeriod.YEAR, BudgetPeriod.YEAR.keyOf(today), null,
                Money.parse("80000.00"), 80, 100, 120, null);

        services.recurringService().createRule("房租", TxnType.EXPENSE, Money.parse("4800.00"),
                bank, rent, null, RecurrenceFrequency.MONTHLY, 5, today.minusMonths(2), null, null);
        services.recurringService().createRule("宽带续费", TxnType.EXPENSE, Money.parse("120.00"),
                alipay, food, null, RecurrenceFrequency.MONTHLY, 20, today.minusMonths(1), null, null);
        services.recurringService().generateDue(today);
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
