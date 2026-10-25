package com.billing.support;

import com.billing.app.AppContext;
import com.billing.app.AppPaths;
import com.billing.app.AppServices;
import com.billing.app.AppVersion;
import com.billing.db.Database;
import com.billing.domain.CategoryType;
import com.billing.domain.DataVisibility;
import com.billing.domain.Money;
import com.billing.ui.PageController;
import com.billing.ui.shell.NavItem;
import com.billing.ui.shell.ThemeManager;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import javafx.application.Platform;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.image.WritableImage;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;

/**
 * 第四阶段 E 第五批：智能财务中心与首页洞察的真实 Stage 截图（手动启用）。
 *
 * <p>用法：{@code mvn test -Dtest=E5IntelligenceSnapshotTool}；输出固定写到
 * {@code target/ui-snapshots-e5}（目录不来自环境变量，避免不可信路径输入）。
 * 与 {@code UiSnapshotTool} 的既有批次同一约定：固定尺寸、真实主题样式表、150% 字号变体、
 * 合成演示数据（不触碰真实账本）。智能中心的数据装载在后台线程完成，因此截图前
 * 会等待忙碌遮罩收起且概览已渲染。
 */
class E5IntelligenceSnapshotTool {

    /** 截图输出目录：固定在构建目录下，不读取环境变量（避免不可信路径输入）。 */
    private static final Path OUTPUT_DIR = Path.of("target", "ui-snapshots-e5");
    private static final double FONT_SCALE_150 = 1.5;
    private static final List<String> FAILURES = new java.util.ArrayList<>();
    private static boolean toolkitAvailable;

    static void assertNoRenderFailures() {
        org.junit.jupiter.api.Assertions.assertTrue(FAILURES.isEmpty(), FAILURES.toString());
    }

    static {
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

    @org.junit.jupiter.api.Test
    @org.junit.jupiter.api.DisplayName("渲染第四阶段 E 智能财务中心（手动启用）")
    void renderBatch5IntelligenceCenter() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeTrue(toolkitAvailable,
                "当前环境无法启动 JavaFX 工具包，跳过截图");
        Platform.setImplicitExit(false);
        FAILURES.clear();
        Path outputDir = OUTPUT_DIR.toAbsolutePath().normalize();
        Files.createDirectories(outputDir);
        Path temp = Files.createTempDirectory("billing-batch5-snapshot-");
        try {
            // 富数据账本：完整月历史（预测可用）
            Path richDir = temp.resolve("rich");
            Database rich = openTemp(richDir);
            seedIntelligenceHistory(false);
            renderIntelligenceAt(outputDir.resolve("e5-overview-light-1280x800.png"),
                    ThemeManager.THEME_LIGHT, 1280, 800, 1.0, 0, null);
            renderIntelligenceAt(outputDir.resolve("e5-overview-light-1440x900.png"),
                    ThemeManager.THEME_LIGHT, 1440, 900, 1.0, 0, null);
            renderIntelligenceAt(outputDir.resolve("e5-overview-light-1586x992.png"),
                    ThemeManager.THEME_LIGHT, 1586, 992, 1.0, 0, null);
            renderIntelligenceAt(outputDir.resolve("e5-overview-dark-1586x992.png"),
                    ThemeManager.THEME_DARK, 1586, 992, 1.0, 0, null);
            renderIntelligenceAt(outputDir.resolve("e5-overview-large-1280x960.png"),
                    ThemeManager.THEME_LIGHT, 1280, 960, FONT_SCALE_150, 0, null);
            renderIntelligenceAt(outputDir.resolve("e5-advice-light-1440x900.png"),
                    ThemeManager.THEME_LIGHT, 1440, 900, 1.0, 2, null);
            renderIntelligenceAt(outputDir.resolve("e5-summary-light-1280x800.png"),
                    ThemeManager.THEME_LIGHT, 1280, 800, 1.0, 3, null);
            renderIntelligenceAt(outputDir.resolve("e5-summary-dark-1586x992.png"),
                    ThemeManager.THEME_DARK, 1586, 992, 1.0, 3, null);
            renderIntelligenceAt(outputDir.resolve("e5-summary-large-1280x960.png"),
                    ThemeManager.THEME_LIGHT, 1280, 960, FONT_SCALE_150, 3, null);
            renderIntelligenceAt(outputDir.resolve("e5-health-light-1280x800.png"),
                    ThemeManager.THEME_LIGHT, 1280, 800, 1.0, 4, null);
            renderIntelligenceAt(outputDir.resolve("e5-health-light-1586x992.png"),
                    ThemeManager.THEME_LIGHT, 1586, 992, 1.0, 4, null);
            renderIntelligenceAt(outputDir.resolve("e5-overview-family-light-1280x800.png"),
                    ThemeManager.THEME_LIGHT, 1280, 800, 1.0, 0, "family");
            renderIntelligenceExpandedAt(outputDir.resolve("e5-advice-expanded-light-1280x800.png"),
                    ThemeManager.THEME_LIGHT, 1280, 800, 1.0, 2);
            renderIntelligenceExpandedAt(outputDir.resolve("e5-health-expanded-light-1280x800.png"),
                    ThemeManager.THEME_LIGHT, 1280, 800, 1.0, 4);
            rich.close();

            // 有风险发现的账本：历史基线 + 离群大额 + 相邻重复
            Path riskDir = temp.resolve("risk");
            Database risk = openTemp(riskDir);
            seedIntelligenceHistory(true);
            renderIntelligenceAt(outputDir.resolve("e5-risks-light-1440x900.png"),
                    ThemeManager.THEME_LIGHT, 1440, 900, 1.0, 1, null);
            risk.close();

            // 无风险发现：规律账单、无离群值
            Path cleanDir = temp.resolve("clean");
            Database clean = openTemp(cleanDir);
            seedIntelligenceHistory(false);
            renderIntelligenceAt(outputDir.resolve("e5-risks-clean-light-1440x900.png"),
                    ThemeManager.THEME_LIGHT, 1440, 900, 1.0, 1, null);
            clean.close();

            // 空账本：概览与健康的「数据不足」状态
            Path emptyDir = temp.resolve("empty");
            Database empty = openTemp(emptyDir);
            renderIntelligenceAt(outputDir.resolve("e5-overview-empty-1280x800.png"),
                    ThemeManager.THEME_LIGHT, 1280, 800, 1.0, 0, null);
            renderIntelligenceAt(outputDir.resolve("e5-health-empty-1280x800.png"),
                    ThemeManager.THEME_LIGHT, 1280, 800, 1.0, 4, null);
            empty.close();

            // 首页智能洞察卡
            Path insightDir = temp.resolve("insight");
            Database insight = openTemp(insightDir);
            seedIntelligenceHistory(false);
            renderDashboardInsightAt(outputDir.resolve("e5-dashboard-insight-light-1280x800.png"),
                    ThemeManager.THEME_LIGHT, 1280, 800, 1.0);
            insight.close();

            Files.write(outputDir.resolve("_failures.txt"),
                    FAILURES.isEmpty() ? List.of("（无渲染异常）") : FAILURES,
                    StandardCharsets.UTF_8);
            org.junit.jupiter.api.Assertions.assertTrue(FAILURES.isEmpty(),
                    "以下第五批页面渲染失败：" + FAILURES);
        } finally {
            bestEffortDelete(temp);
        }
    }

    /** 打开一个带首次运行数据的临时账本并装进当前 AppContext。 */
    Database openTemp(Path dir) {
        AppPaths paths = TempDb.paths(dir);
        Database database = Database.open(paths, AppVersion.SCHEMA_VERSION, AppVersion.VERSION);
        AppServices services = AppServices.create(database, paths, AppVersion.VERSION,
                java.time.Clock.fixed(java.time.Instant.parse("2026-10-20T08:00:00Z"),
                        java.time.ZoneId.of("Asia/Shanghai")));
        AppContext.install(AppContext.normal(paths,
                com.billing.app.AppConfig.empty(), null, database, services));
        long identityId = services.authenticationService().identities().get(0).id();
        services.authenticationService().initializeCredential(identityId, "PIN", "482913".toCharArray());
        services.securitySession().switchTo(services.authenticationService()
                .authenticate(identityId, "482913".toCharArray()));
        return database;
    }

    /** 智能中心截图：加载页面 → 等后台分析完成 → 选标签 → 脉冲后截图。 */
    void renderIntelligenceAt(Path target, String themeId, int width, int height,
            double fontScale, int tabIndex, String scope) throws Exception {
        AtomicReference<Throwable> failure = new AtomicReference<>();
        CountDownLatch shown = new CountDownLatch(1);
        AtomicReference<Scene> sceneRef = new AtomicReference<>();
        AtomicReference<Stage> stageRef = new AtomicReference<>();
        Platform.runLater(() -> {
            try {
                Parent page = loadPage(NavItem.INTELLIGENCE.fxmlPath());
                Object controller = page.getProperties().get(PageLoaderKeys.CONTROLLER);
                if (controller instanceof PageController pageController) {
                    pageController.onShow();
                }
                if (fontScale != 1.0) {
                    page.setStyle(String.format(java.util.Locale.ROOT, "-fx-font-size: %.1fpx;",
                            ThemeManager.BASE_FONT_SIZE * fontScale));
                }
                ThemeManager.updateFontScaleStyleClass(page, fontScale);
                Scene scene = new Scene(page, width, height);
                scene.getStylesheets().addAll(
                        resource(ThemeManager.stylesheetOf(themeId)).toExternalForm(),
                        resource("/css/base.css").toExternalForm());
                Stage stage = new Stage();
                stage.setScene(scene);
                stage.show();
                stage.setWidth(width + (stage.getWidth() - scene.getWidth()));
                stage.setHeight(height + (stage.getHeight() - scene.getHeight()));
                sceneRef.set(scene);
                stageRef.set(stage);
            } catch (Throwable t) {
                failure.set(t);
            } finally {
                shown.countDown();
            }
        });
        if (!shown.await(60, TimeUnit.SECONDS)) {
            throw new AssertionError("智能中心页面加载超时：" + target.getFileName());
        }
        if (failure.get() != null) {
            throw new AssertionError("智能中心页面初始化失败：" + target.getFileName(), failure.get());
        }
        waitIntelligenceReady(sceneRef.get(), target.getFileName().toString(), 90_000);
        if (target.getFileName().toString().startsWith("e5-overview-light-1280")
                || target.getFileName().toString().startsWith("e5-summary-light-1280")) {
            CountDownLatch diag = new CountDownLatch(1);
            Platform.runLater(() -> {
                try {
                    Scene scene = sceneRef.get();
                    scene.getRoot().applyCss();
                    scene.getRoot().layout();
                    var tabs = (javafx.scene.control.TabPane) scene.lookup("#intelligenceTabs");
                    var content = scene.lookup("#overviewContent");
                    StringBuilder report = new StringBuilder("[E5DIAG] file=" + target.getFileName());
                    report.append(" tabsBounds=").append(tabs.getLayoutBounds());
                    report.append(" tabsVis=").append(tabs.isVisible());
                    report.append(" contentKids=").append(
                            content instanceof VBox box ? box.getChildren().size() : -1);
                    report.append(" contentBounds=").append(
                            content == null ? "null" : content.getLayoutBounds().toString());
                    report.append(" tabHeaderKids=").append(
                            tabs.lookupAll(".tab").size());
                    report.append(" sceneRoot=").append(scene.getRoot().getClass().getSimpleName());
                    report.append(" rootChildren=").append(
                            ((javafx.scene.Parent) scene.getRoot()).getChildrenUnmodifiable().size());
                    var overlay = scene.lookup("#loadingOverlay");
                    var banner = scene.lookup("#stateBanner");
                    report.append(" overlayVisible=").append(overlay == null ? "null"
                            : String.valueOf(overlay.isVisible()));
                    report.append(" bannerVisible=").append(banner == null ? "null"
                            : String.valueOf(banner.isVisible()));
                    // 对照：单拍 TabPane 节点本身 + 场景坐标
                    report.append(" tabsParent=").append(tabs.getBoundsInParent());
                    report.append(" contentParent=").append(
                            content == null ? "null" : content.getBoundsInParent().toString());
                    WritableImage tabsShot = tabs.snapshot(null, new WritableImage(
                            (int) tabs.getWidth(), (int) tabs.getHeight()));
                    writePng(tabsShot, Path.of("target",
                            "e5-tabs-" + target.getFileName().toString()));
                    // 双快照对照：立即 vs 1.5s 后，并对标签内容区采样非透明像素数
                    WritableImage shot1 = new WritableImage(
                            (int) scene.getWidth(), (int) scene.getHeight());
                    scene.snapshot(shot1);
                    Thread.sleep(1500);
                    sceneRef.get().getWindow().requestFocus();
                    WritableImage shot2 = new WritableImage(
                            (int) scene.getWidth(), (int) scene.getHeight());
                    scene.snapshot(shot2);
                    report.append(" pixelsShot1=").append(countOpaque(shot1));
                    report.append(" pixelsShot2=").append(countOpaque(shot2));
                    writePng(shot2, Path.of("target",
                            "e5-scene2-" + target.getFileName().toString()));
                    Files.writeString(Path.of("target", "e5-refine-diag.txt"),
                            report + System.lineSeparator(), StandardCharsets.UTF_8,
                            java.nio.file.StandardOpenOption.CREATE,
                            java.nio.file.StandardOpenOption.APPEND);
                } catch (Throwable t) {
                    try {
                        Files.writeString(Path.of("target", "e5-refine-diag.txt"),
                                "[E5DIAG] failed: " + t + System.lineSeparator(),
                                StandardCharsets.UTF_8,
                                java.nio.file.StandardOpenOption.CREATE,
                                java.nio.file.StandardOpenOption.APPEND);
                    } catch (Exception ignored) {
                        // 诊断写盘失败不影响截图
                    }
                } finally {
                    diag.countDown();
                }
            });
            diag.await(10, TimeUnit.SECONDS);
        }
        if ("family".equals(scope)) {
            // 口径切换要等页面挂进 Scene 之后才能触发（未挂载时 lookup 不可达），
            // 切换会引发一次新的后台分析，因此再等一次就绪
            CountDownLatch toggled = new CountDownLatch(1);
            Platform.runLater(() -> {
                try {
                    ((javafx.scene.control.ToggleButton) sceneRef.get().lookup("#btnFamilyScope")).fire();
                } finally {
                    toggled.countDown();
                }
            });
            if (!toggled.await(30, TimeUnit.SECONDS)) {
                throw new AssertionError("口径切换超时：" + target.getFileName());
            }
            waitIntelligenceReady(sceneRef.get(), target.getFileName().toString(), 90_000);
        }
        selectTabAndShoot(sceneRef.get(), stageRef.get(), tabIndex, target);
    }

    /** 展开态截图：选中标签页并触发全部「展开依据」后拍摄。 */
    void renderIntelligenceExpandedAt(Path target, String themeId, int width, int height,
            double fontScale, int tabIndex) throws Exception {
        AtomicReference<Throwable> failure = new AtomicReference<>();
        CountDownLatch shown = new CountDownLatch(1);
        AtomicReference<Scene> sceneRef = new AtomicReference<>();
        AtomicReference<Stage> stageRef = new AtomicReference<>();
        Platform.runLater(() -> {
            try {
                Parent page = loadPage(NavItem.INTELLIGENCE.fxmlPath());
                Object controller = page.getProperties().get(PageLoaderKeys.CONTROLLER);
                if (controller instanceof PageController pageController) {
                    pageController.onShow();
                }
                if (fontScale != 1.0) {
                    page.setStyle(String.format(java.util.Locale.ROOT, "-fx-font-size: %.1fpx;",
                            ThemeManager.BASE_FONT_SIZE * fontScale));
                }
                ThemeManager.updateFontScaleStyleClass(page, fontScale);
                Scene scene = new Scene(page, width, height);
                scene.getStylesheets().addAll(
                        resource(ThemeManager.stylesheetOf(themeId)).toExternalForm(),
                        resource("/css/base.css").toExternalForm());
                Stage stage = new Stage();
                stage.setScene(scene);
                stage.show();
                stage.setWidth(width + (stage.getWidth() - scene.getWidth()));
                stage.setHeight(height + (stage.getHeight() - scene.getHeight()));
                sceneRef.set(scene);
                stageRef.set(stage);
            } catch (Throwable t) {
                failure.set(t);
            } finally {
                shown.countDown();
            }
        });
        if (!shown.await(60, TimeUnit.SECONDS)) {
            throw new AssertionError("智能中心页面加载超时：" + target.getFileName());
        }
        if (failure.get() != null) {
            throw new AssertionError("智能中心页面初始化失败：" + target.getFileName(), failure.get());
        }
        waitIntelligenceReady(sceneRef.get(), target.getFileName().toString(), 90_000);
        selectTabAndShoot(sceneRef.get(), stageRef.get(), tabIndex, target, true);
    }

    /** 驾驶舱截图：等智能洞察后台任务完成后截图。 */
    void renderDashboardInsightAt(Path target, String themeId, int width, int height,
            double fontScale) throws Exception {
        CountDownLatch shown = new CountDownLatch(1);
        AtomicReference<Throwable> failure = new AtomicReference<>();
        AtomicReference<Scene> sceneRef = new AtomicReference<>();
        AtomicReference<Stage> stageRef = new AtomicReference<>();
        Platform.runLater(() -> {
            try {
                Parent page = loadPage(NavItem.DASHBOARD.fxmlPath());
                Object controller = page.getProperties().get(PageLoaderKeys.CONTROLLER);
                if (controller instanceof PageController pageController) {
                    pageController.onShow();
                }
                if (fontScale != 1.0) {
                    page.setStyle(String.format(java.util.Locale.ROOT, "-fx-font-size: %.1fpx;",
                            ThemeManager.BASE_FONT_SIZE * fontScale));
                }
                ThemeManager.updateFontScaleStyleClass(page, fontScale);
                Scene scene = new Scene(page, width, height);
                scene.getStylesheets().addAll(
                        resource(ThemeManager.stylesheetOf(themeId)).toExternalForm(),
                        resource("/css/base.css").toExternalForm());
                Stage stage = new Stage();
                stage.setScene(scene);
                stage.show();
                stage.setWidth(width + (stage.getWidth() - scene.getWidth()));
                stage.setHeight(height + (stage.getHeight() - scene.getHeight()));
                sceneRef.set(scene);
                stageRef.set(stage);
            } catch (Throwable t) {
                failure.set(t);
            } finally {
                shown.countDown();
            }
        });
        if (!shown.await(60, TimeUnit.SECONDS)) {
            throw new AssertionError("驾驶舱页面加载超时：" + target.getFileName());
        }
        if (failure.get() != null) {
            throw new AssertionError("驾驶舱页面初始化失败：" + target.getFileName(), failure.get());
        }
        // 确认真实后台结果已写入卡片，不能以固定等待代替成功判定。
        CountDownLatch rendered = new CountDownLatch(1);
        Platform.runLater(() -> new javafx.animation.AnimationTimer() {
            @Override public void handle(long now) {
                var pane = (javafx.scene.layout.HBox) sceneRef.get().lookup("#insightPane");
                if (pane != null && pane.isVisible() && !pane.getChildren().isEmpty()) {
                    stop();
                    rendered.countDown();
                }
            }
        }.start());
        if (!rendered.await(60, TimeUnit.SECONDS)) {
            throw new AssertionError("首页智能洞察未完成：" + target.getFileName());
        }
        selectTabAndShoot(sceneRef.get(), stageRef.get(), -1, target);
    }

    /** 选中标签页并等待若干脉冲后截图。 */
    private void selectTabAndShoot(Scene scene, Stage stage, int tabIndex, Path target)
            throws InterruptedException {
        selectTabAndShoot(scene, stage, tabIndex, target, false);
    }

    /** {@code expandAll}=true 时先触发当前标签页全部「展开依据」按钮（拍摄展开态）。 */
    private void selectTabAndShoot(Scene scene, Stage stage, int tabIndex, Path target,
            boolean expandAll) throws InterruptedException {
        CountDownLatch shot = new CountDownLatch(1);
        Platform.runLater(() -> {
            try {
                if (tabIndex >= 0) {
                    var tabs = (javafx.scene.control.TabPane) scene.lookup("#intelligenceTabs");
                    // 只在目标标签未选中时直接选中：早期"邻位往返切换"的强制刷新会在
                    // 目标即初始标签（0→1→0 净空操作）时破坏该区域的绘制（场景像素为空），
                    // 而内容挂载问题已由标签页内嵌 ScrollPane 的结构解决，无需再强制切换
                    if (tabs.getSelectionModel().getSelectedIndex() != tabIndex) {
                        tabs.getSelectionModel().select(tabIndex);
                    }
                }
                if (expandAll) {
                    scene.getRoot().lookupAll(".expand-toggle").stream()
                            .filter(javafx.scene.control.Button.class::isInstance)
                            .map(javafx.scene.control.Button.class::cast)
                            .forEach(javafx.scene.control.Button::fire);
                }
                Parent root = scene.getRoot();
                root.applyCss();
                root.layout();
                if (target.getFileName().toString().contains("recommendation")) {
                    var tabs = (javafx.scene.control.TabPane) scene.lookup("#intelligenceTabs");
                    ((javafx.scene.control.ScrollPane) tabs.getSelectionModel().getSelectedItem()
                            .getContent()).setVvalue(1.0);
                }
                afterPulses(5, () -> {
                    try {
                        WritableImage viewport = new WritableImage(
                                (int) Math.round(scene.getWidth()),
                                (int) Math.round(scene.getHeight()));
                        writePng(scene.snapshot(viewport), target);
                    } catch (Throwable t) {
                        FAILURES.add(target.getFileName() + " -> " + t);
                    } finally {
                        stage.close();
                        shot.countDown();
                    }
                });
            } catch (Throwable t) {
                FAILURES.add(target.getFileName() + " -> " + t);
                stage.close();
                shot.countDown();
            }
        });
        if (!shot.await(120, TimeUnit.SECONDS)) {
            throw new AssertionError("截图超时：" + target.getFileName());
        }
    }

    /** 等待后台分析完成：忙碌遮罩收起且概览已有内容（空账本也会渲染状态卡）。 */
    private void waitIntelligenceReady(Scene scene, String name, long timeoutMillis)
            throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeoutMillis;
        while (System.currentTimeMillis() < deadline) {
            CountDownLatch probe = new CountDownLatch(1);
            java.util.concurrent.atomic.AtomicBoolean ready =
                    new java.util.concurrent.atomic.AtomicBoolean(false);
            Platform.runLater(() -> {
                try {
                    var overlay = scene.lookup("#loadingOverlay");
                    boolean hidden = overlay == null || !overlay.isVisible();
                    var content = scene.lookup("#overviewContent");
                    ready.set(hidden && content instanceof VBox box && !box.getChildren().isEmpty());
                } finally {
                    probe.countDown();
                }
            });
            if (!probe.await(10, TimeUnit.SECONDS)) {
                throw new AssertionError("智能中心探针超时（界面线程被阻塞？）：" + name);
            }
            if (ready.get()) {
                return;
            }
            Thread.sleep(150);
        }
        throw new AssertionError("智能中心后台分析未在限时内完成：" + name);
    }

    /** 智能中心演示数据：7 个完整月规律收支；{@code withRisk} 追加离群与重复扣款。 */
    static void seedIntelligenceHistory(boolean withRisk) {
        AppServices services = AppContext.current().services();
        var actor = services.securitySession().currentOrNull();
        var finance = services.familyFinanceService();
        long cash = services.accounts().findByName("现金").orElseThrow().id();
        long meal = services.categoryService().resolveByName("外卖", CategoryType.EXPENSE)
                .orElseThrow().id();
        long salary = services.categoryService().resolveByName("工资", CategoryType.INCOME)
                .orElseThrow().id();
        for (int back = 7; back >= 1; back--) {
            var month = java.time.YearMonth.of(2026, 10).minusMonths(back);
            for (int day : new int[] {6, 13, 20, 27}) {
                finance.createTransaction(actor,
                        com.billing.service.TransactionCommand.expense(Money.parse("10"), cash,
                                meal, month.atDay(day).atTime(12, 0))
                                .withRemark("午市套餐").confirmedByUser(), DataVisibility.PRIVATE);
            }
            finance.createTransaction(actor,
                    com.billing.service.TransactionCommand.income(Money.parse("8000"), cash,
                            salary, month.atDay(5).atTime(9, 0))
                            .withRemark("月度工资").confirmedByUser(), DataVisibility.PRIVATE);
        }
        // 本月也有一笔收入与两笔日常支出，让总结页有真实数字
        finance.createTransaction(actor,
                com.billing.service.TransactionCommand.income(Money.parse("8000"), cash,
                        salary, java.time.LocalDate.of(2026, 10, 5).atTime(9, 0))
                        .withRemark("月度工资").confirmedByUser(), DataVisibility.PRIVATE);
        for (int day : new int[] {2, 3}) {
            finance.createTransaction(actor,
                    com.billing.service.TransactionCommand.expense(Money.parse("10"), cash,
                            meal, java.time.LocalDate.of(2026, 10, day).atTime(12, 0))
                            .withRemark("午市套餐").confirmedByUser(), DataVisibility.PRIVATE);
        }
        if (withRisk) {
            services.settings().setInt("txn.amount.warn.minor", 10_000);
            finance.createTransaction(actor,
                    com.billing.service.TransactionCommand.expense(Money.parse("1280"), cash,
                            meal, java.time.LocalDate.of(2026, 10, 6).atTime(19, 30))
                            .withRemark("深夜自助餐").confirmedByUser(), DataVisibility.PRIVATE);
            finance.createTransaction(actor,
                    com.billing.service.TransactionCommand.expense(Money.parse("77"), cash,
                            meal, java.time.LocalDate.of(2026, 10, 8).atTime(9, 0))
                            .withRemark("会员自动续费").confirmedByUser(), DataVisibility.PRIVATE);
            finance.createTransaction(actor,
                    com.billing.service.TransactionCommand.expense(Money.parse("77"), cash,
                            meal, java.time.LocalDate.of(2026, 10, 8).atTime(9, 5))
                            .withRemark("会员自动续费").confirmedByUser(), DataVisibility.PRIVATE);
        }
    }

    private Parent loadPage(String fxmlPath) throws java.io.IOException {
        URL resource = getClass().getResource(fxmlPath);
        if (resource == null) {
            throw new IllegalStateException("缺少界面文件：" + fxmlPath);
        }
        FXMLLoader loader = new FXMLLoader(resource);
        Parent root = loader.load();
        root.getProperties().put(PageLoaderKeys.CONTROLLER, loader.getController());
        return root;
    }

    private URL resource(String path) {
        URL url = getClass().getResource(path);
        if (url == null) {
            throw new IllegalStateException("缺少资源：" + path);
        }
        return url;
    }

    /** 统计图片中非透明像素数（判断区域是否真的画了内容）。 */
    private static int countOpaque(WritableImage image) {
        int width = (int) image.getWidth();
        int height = (int) image.getHeight();
        var reader = image.getPixelReader();
        int count = 0;
        for (int y = 300; y < Math.min(700, height); y += 4) {
            for (int x = 60; x < width - 40; x += 8) {
                if (reader.getArgb(x, y) >>> 24 != 0) {
                    count++;
                }
            }
        }
        return count;
    }

    private static void afterPulses(int remaining, Runnable action) {
        if (remaining <= 0) {
            action.run();
            return;
        }
        Platform.runLater(() -> afterPulses(remaining - 1, action));
    }

    private static void writePng(WritableImage image, Path target) throws Exception {
        int width = (int) image.getWidth();
        int height = (int) image.getHeight();
        int[] pixels = new int[width * height];
        image.getPixelReader().getPixels(0, 0, width, height,
                javafx.scene.image.PixelFormat.getIntArgbInstance(), pixels, 0, width);
        var buffered = new java.awt.image.BufferedImage(width, height,
                java.awt.image.BufferedImage.TYPE_INT_ARGB);
        buffered.setRGB(0, 0, width, height, pixels, 0, width);
        javax.imageio.ImageIO.write(buffered, "png", target.toFile());
    }

    private static void bestEffortDelete(Path directory) {
        try (var paths = Files.walk(directory)) {
            paths.sorted(java.util.Comparator.reverseOrder()).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (java.io.IOException ignored) {
                    // 清理失败不影响截图结果
                }
            });
        } catch (java.io.IOException ignored) {
            // 同上
        }
    }

    /** 与 UiSnapshotTool 的控制器缓存键对齐（供截图工具读取控制器）。 */
    private static final class PageLoaderKeys {
        static final String CONTROLLER = "snapshot.controller";
    }
}
