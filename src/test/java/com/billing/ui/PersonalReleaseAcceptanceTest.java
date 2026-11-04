package com.billing.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.app.AppConfig;
import com.billing.app.AppContext;
import com.billing.app.AppPaths;
import com.billing.app.AppServices;
import com.billing.app.AppVersion;
import com.billing.app.SingleInstanceLock;
import com.billing.backup.RestoreService;
import com.billing.db.Database;
import com.billing.domain.BackupRecord;
import com.billing.domain.BackupType;
import com.billing.domain.CategoryType;
import com.billing.domain.Money;
import com.billing.report.ComparisonMode;
import com.billing.report.ReportPeriod;
import com.billing.report.ReportRequest;
import com.billing.report.ReportResult;
import com.billing.report.ReportStatus;
import com.billing.report.ReportSummary;
import com.billing.report.ReportType;
import com.billing.security.LedgerIdentity;
import com.billing.security.windows.WindowsSecurity;
import com.billing.service.ExportService;
import com.billing.domain.TxnQuery;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import javafx.application.Platform;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.fxml.FXMLLoader;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * 个人使用版（Limited Personal Release）12 步真实环境验收。
 *
 * <p><b>默认运行在临时 LOCALAPPDATA 上</b>：真实路径解析、真实文件数据库、真实所有权标记、
 * 真实导出/备份/恢复落盘，但<b>绝不触碰当前 Windows 用户的真实账本</b>。程序目录（installDir）
 * 也指向临时目录，验证“程序位置不决定数据位置”。
 *
 * <p>需要验证真实用户根时，显式设置 {@code BILLING_ACCEPTANCE_REAL_USER=1}，并提供
 * {@code BILLING_ACCEPTANCE_PIN}。默认构建不读取真实 {@code %LOCALAPPDATA%\Billing}，
 * 避免测试因用户已设置不同 PIN、锁定状态或真实数据而产生非确定性失败。
 *
 * <h2>与 GUI 的关系（如实声明）</h2>
 * <ul>
 *   <li>「记一笔」收入/支出：加载<b>真实的 {@code txn_edit.fxml} 页面与真实控制器</b>，
 *       通过真实「保存」按钮提交——与用户点击的界面是同一份代码；</li>
 *   <li>登录：{@code AuthenticationService.initializeCredential + authenticate +
 *       SecuritySession.switchTo}——与 PIN 设置/登录对话框调用的同一服务路径；</li>
 *   <li>导出/备份/恢复：直接调用 GUI 按钮所调用的同一批 Service 方法。</li>
 * </ul>
 * 本测试刻意设计为<b>可重复运行</b>：所有断言基于相对增量（before/after），并在每笔
 * 测试账单上标注「个人版验收-可删除」，不依赖账本初始为空。
 */
class PersonalReleaseAcceptanceTest {

    private static final String DEFAULT_ISOLATED_PIN = "246810";
    private static final String REMARK = "个人版验收-可删除";

    private static boolean toolkitAvailable;

    @TempDir
    Path temp;

    private AppPaths paths;
    private Database database;
    private AppServices services;
    private String uuidBefore;

    @BeforeAll
    static void startToolkit() {
        try {
            Platform.startup(() -> { });
            Platform.runLater(() -> Platform.setImplicitExit(false));
            toolkitAvailable = true;
        } catch (IllegalStateException alreadyStarted) {
            toolkitAvailable = true;
        } catch (Throwable noDisplay) {
            toolkitAvailable = false;
        }
    }

    @BeforeEach
    void openPersonalLedger() {
        Assumptions.assumeTrue(toolkitAvailable, "当前环境无法启动 JavaFX 工具包，跳过个人版验收");
        boolean realUserMode = "1".equals(System.getenv("BILLING_ACCEPTANCE_REAL_USER"));
        Path localAppData;
        String pin;
        if (realUserMode) {
            Assumptions.assumeTrue(System.getenv("LOCALAPPDATA") != null,
                    "缺少 LOCALAPPDATA，无法在真实用户根上验收");
            pin = System.getenv("BILLING_ACCEPTANCE_PIN");
            Assumptions.assumeTrue(pin != null && !pin.isBlank(),
                    "真实用户根验收必须提供 BILLING_ACCEPTANCE_PIN");
            localAppData = Path.of(System.getenv("LOCALAPPDATA"));
        } else {
            // 默认隔离：仍然使用生产解析入口，但用户根落在 JUnit 临时目录。
            localAppData = temp.resolve("localappdata");
            pin = DEFAULT_ISOLATED_PIN;
        }
        // ① 首次启动/打开个人账本：生产路径解析（临时根或显式真实根）
        paths = AppPaths.resolveForUser(localAppData, temp.resolve("install"));
        database = Database.open(paths, AppVersion.SCHEMA_VERSION, AppVersion.VERSION);
        services = AppServices.create(database, paths, AppVersion.VERSION);
        AppContext.install(AppContext.normal(paths, AppConfig.empty(), (SingleInstanceLock) null,
                database, services));
        uuidBefore = database.identity().databaseUuid();

        // ②③ 创建/打开账本 + 登录（与 PIN 设置/登录对话框同一服务路径）
        long identityId = services.authenticationService().identities().get(0).id();
        try {
            services.securitySession().switchTo(services.authenticationService()
                    .authenticate(identityId, pin.toCharArray()));
        } catch (RuntimeException notSetUpYet) {
            services.authenticationService().initializeCredential(identityId, "PIN",
                    pin.toCharArray());
            services.securitySession().switchTo(services.authenticationService()
                    .authenticate(identityId, pin.toCharArray()));
        }
    }

    @AfterEach
    void closeLedger() {
        if (toolkitAvailable) {
            CountDownLatch dialogsClosed = new CountDownLatch(1);
            Platform.runLater(() -> {
                try {
                    closeDialogs();
                } finally {
                    dialogsClosed.countDown();
                }
            });
            try {
                dialogsClosed.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
        }
        if (database != null) {
            try {
                database.close();
            } catch (RuntimeException alreadyClosedByRestore) {
                // 恢复流程已关闭连接（预期路径），忽略
            }
        }
        AppContext.install(null);
    }

    @Test
    @DisplayName("个人版 12 步真实环境验收：启动→登录→GUI 记账→余额→报表→导出→备份→恢复→重启→完整性")
    void twelveStepPersonalAcceptance() throws Exception {
        var actor = services.securitySession().requireCurrent();
        long cashId = services.accounts().findByName("现金").orElseThrow().id();
        long countBefore = services.txns().count(TxnQuery.all());
        long balanceBefore = balanceMinor(cashId);

        // ④ 新增收入 +1000.00（真实 GUI 页面 + 真实保存按钮）
        guiSubmitTxn("1000.00", CategoryType.INCOME, "工资");
        assertEquals(countBefore + 1, awaitCount(countBefore + 1), "GUI 收入应恰好写入一笔");

        // ⑤ 新增支出 -250.00
        guiSubmitTxn("250.00", CategoryType.EXPENSE, "买菜");
        assertEquals(countBefore + 2, awaitCount(countBefore + 2), "GUI 支出应恰好写入一笔");

        // ⑥ 账户余额
        assertEquals(balanceBefore + 100_000L - 25_000L, awaitBalance(cashId,
                balanceBefore + 100_000L - 25_000L), "现金余额应为 初始+1000-250");

        // ⑦ 报表（GUI 报表页调用的同一 ReportQueryService）
        ReportResult<ReportSummary> summary = services.reportQueryService().summary(actor,
                new ReportRequest(ReportType.SUMMARY, ReportPeriod.THIS_MONTH, null,
                        ComparisonMode.PREVIOUS_PERIOD, null, 0));
        assertEquals(ReportStatus.READY, summary.status());
        assertNotNull(summary.data());
        assertTrue(summary.data().totals().income()
                        .compareTo(Money.parse("1000.00")) >= 0,
                "本月收入应含验收收入 1000：实际 " + summary.data().totals().income());
        assertTrue(summary.data().totals().expense()
                        .compareTo(Money.parse("250.00")) >= 0,
                "本月支出应含验收支出 250：实际 " + summary.data().totals().expense());

        // ⑧ 导出 CSV/XLSX（GUI 导出按钮调用的同一 ExportService，写入用户私有 export 目录）
        ExportService.ExportResult csv = services.exportService()
                .exportCsv(TxnQuery.all(), paths.exportDir());
        ExportService.ExportResult xlsx = services.exportService()
                .exportXlsx(TxnQuery.all(), paths.exportDir());
        assertTrue(csv.file().startsWith(paths.exportDir()) && Files.size(csv.file()) > 0,
                "CSV 应导出到用户私有 export 目录：" + csv.file());
        assertTrue(xlsx.file().startsWith(paths.exportDir()) && Files.size(xlsx.file()) > 0,
                "XLSX 应导出到用户私有 export 目录：" + xlsx.file());
        String csvText = Files.readString(csv.file());
        assertTrue(csvText.contains("1000.00") && csvText.contains("250.00"),
                "CSV 应包含验收金额；实际片段：" + csvText.substring(0, Math.min(400, csvText.length())));

        // ⑨ 备份（GUI 数据安全页同一 BackupService，落用户私有 backup 目录）
        BackupRecord backup = services.backupService().backup(actor, BackupType.MANUAL,
                "PERSONAL_ACCEPTANCE", "个人版验收备份");
        assertNotNull(backup.id());
        assertTrue(backup.integrityOk(), "验收备份必须通过完整性校验");
        assertTrue(Path.of(backup.filePath()).startsWith(paths.backupDir()),
                "备份必须位于用户私有 backup 目录：" + backup.filePath());

        // ⑩ 恢复：先 GUI 再记一笔 +40，然后恢复到备份点（余额应回退）
        guiSubmitTxn("40.00", CategoryType.INCOME, "工资");
        long balanceAfterThird = balanceBefore + 100_000L - 25_000L + 4_000L;
        assertEquals(balanceAfterThird, awaitBalance(cashId, balanceAfterThird),
                "恢复前余额应为 +40 后的值");
        services.restoreService().restore(actor, backup.id(), RestoreService.CONFIRM_WORD);

        // ⑪ 重启（恢复流程会关闭连接；与 GUI“恢复后请重启程序”一致）
        database = Database.open(paths, AppVersion.SCHEMA_VERSION, AppVersion.VERSION);
        services = AppServices.create(database, paths, AppVersion.VERSION);
        AppContext.install(AppContext.normal(paths, AppConfig.empty(), (SingleInstanceLock) null,
                database, services));

        // ⑫ 重启后金额与数据完整性 + 所有权标记不变
        assertEquals(countBefore + 2, services.txns().count(TxnQuery.all()),
                "恢复后应回到备份点：恰好 2 笔验收账单");
        assertEquals(balanceBefore + 100_000L - 25_000L, balanceMinor(cashId),
                "恢复后余额应回到备份点（+40 被回滚）");
        LedgerIdentity identity = database.identity();
        assertEquals(uuidBefore, identity.databaseUuid(), "账本 UUID 在恢复后必须保持不变");
        assertEquals(WindowsSecurity.system().currentUserSid(), identity.ownerSid(),
                "owner_sid 必须仍是当前 Windows 用户");
        assertTrue(paths.databaseFile().startsWith(paths.userRoot()),
                "账本必须仍在当前用户数据根内");
    }

    // ================= GUI「记一笔」真实页面 =================

    private record Page(Parent root, Button saveButton, Button resetButton,
                        TextField amountField, Label hintLabel,
                        javafx.scene.layout.Region loadingOverlay,
                        ComboBox<com.billing.domain.Category> categoryBox,
                        ComboBox<com.billing.domain.Account> accountBox,
                        javafx.scene.layout.HBox typeBox,
                        javafx.scene.control.TextArea remarkArea) {
    }

    /** 加载真实的「记一笔」页面（真实 FXML + 控制器 + CSS），与 TxnEditInteractionTest 同一方式。 */
    private Page loadTxnEdit() throws Exception {
        AtomicReference<Page> result = new AtomicReference<>();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        CountDownLatch done = new CountDownLatch(1);
        Platform.runLater(() -> {
            try {
                var loader = new FXMLLoader(
                        PersonalReleaseAcceptanceTest.class.getResource("/fxml/txn_edit.fxml"));
                Parent root = loader.load();
                if (loader.getController() instanceof com.billing.ui.PageController controller) {
                    controller.onShow();
                }
                Scene scene = new Scene(root, 1280, 800);
                scene.getStylesheets().addAll(
                        PersonalReleaseAcceptanceTest.class.getResource("/css/theme-light.css")
                                .toExternalForm(),
                        PersonalReleaseAcceptanceTest.class.getResource("/css/base.css")
                                .toExternalForm());
                afterPulses(4, () -> {
                    try {
                        root.applyCss();
                        root.layout();
                        result.set(new Page(root,
                                (Button) root.lookup("#btnSubmit"),
                                (Button) root.lookup("#btnReset"),
                                (TextField) root.lookup("#amountField"),
                                (Label) root.lookup("#hintLabel"),
                                (javafx.scene.layout.Region) root.lookup("#loadingOverlay"),
                                castCombo(root.lookup("#categoryBox")),
                                castCombo(root.lookup("#accountBox")),
                                (javafx.scene.layout.HBox) root.lookup("#typeBox"),
                                (javafx.scene.control.TextArea) root.lookup("#remarkArea")));
                    } catch (Throwable t) {
                        failure.set(t);
                    } finally {
                        done.countDown();
                    }
                });
            } catch (Throwable t) {
                failure.set(t);
                done.countDown();
            }
        });
        assertTrue(done.await(60, TimeUnit.SECONDS), "「记一笔」页面加载超时");
        if (failure.get() != null) {
            throw new AssertionError("「记一笔」页面加载失败", failure.get());
        }
        assertNotNull(result.get());
        return result.get();
    }

    /** 填金额/分类/账户并点真实「保存」按钮（等于用户的一次完整录入点击）。 */
    private void guiSubmitTxn(String amount, CategoryType type, String unusedName)
            throws Exception {
        Page page = loadTxnEdit();
        // 同一个 FX runnable 内完成：切类型开关（reloadCategories 同步重填）→ 填表。
        onFx(() -> {
            javafx.scene.control.ToggleButton found = null;
            for (var node : page.typeBox().getChildren()) {
                if (node instanceof javafx.scene.control.ToggleButton toggle
                        && String.valueOf(toggle.getUserData())
                                .equalsIgnoreCase(type.name())) {
                    found = toggle;
                    break;
                }
            }
            final javafx.scene.control.ToggleButton matchedToggle = found;
            if (matchedToggle == null) {
                throw new AssertionError("类型开关缺少 " + type + "；toggle userData="
                        + page.typeBox().getChildren().stream()
                                .filter(javafx.scene.control.ToggleButton.class::isInstance)
                                .map(t -> ((javafx.scene.control.ToggleButton) t).getUserData())
                                .toList());
            }
            if (!matchedToggle.isSelected()) {
                matchedToggle.fire();
            }
            page.amountField().setText(amount);
            var categories = page.categoryBox().getItems();
            var matched = categories.stream()
                    .filter(category -> category.type() == type)
                    .findFirst()
                    .orElseThrow(() -> new AssertionError("切换类型后分类下拉缺少 " + type
                            + " 项；items=" + categories.size()
                            + "，selectedToggle=" + matchedToggle.isSelected()));
            page.categoryBox().getSelectionModel().select(matched);
            if (page.accountBox().getValue() == null && !page.accountBox().getItems().isEmpty()) {
                page.accountBox().getSelectionModel().select(0);
            }
            if (page.remarkArea() != null) {
                page.remarkArea().setText(REMARK);
            }
        });
        onFx(page.saveButton()::fire);
        closeDialogsSoon();
    }

    // ================= 小工具 =================

    private long balanceMinor(long accountId) {
        return services.accounts().findById(accountId).orElseThrow()
                .balanceMinor().toMinor();
    }

    /** 轮询等待账单数达到目标值（兼容同步/异步写入），最多 5 秒。 */
    private long awaitCount(long expected) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 5_000;
        long current = services.txns().count(TxnQuery.all());
        while (current != expected && System.currentTimeMillis() < deadline) {
            Thread.sleep(50);
            current = services.txns().count(TxnQuery.all());
        }
        return current;
    }

    /** 轮询等待账户余额达到目标值，最多 5 秒。 */
    private long awaitBalance(long accountId, long expected) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 5_000;
        long current = balanceMinor(accountId);
        while (current != expected && System.currentTimeMillis() < deadline) {
            Thread.sleep(50);
            current = balanceMinor(accountId);
        }
        return current;
    }

    private void afterPulses(int pulses, Runnable action) {
        if (pulses <= 0) {
            action.run();
            return;
        }
        Platform.runLater(() -> afterPulses(pulses - 1, action));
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
        assertTrue(done.await(30, TimeUnit.SECONDS), "FX 线程操作超时");
        if (failure.get() != null) {
            throw new AssertionError("FX 线程操作失败", failure.get());
        }
    }

    private void closeDialogsSoon() {
        for (int i = 0; i < 3; i++) {
            Platform.runLater(PersonalReleaseAcceptanceTest::closeDialogs);
        }
    }

    private static void closeDialogs() {
        for (javafx.stage.Window window : List.copyOf(javafx.stage.Window.getWindows())) {
            if (window instanceof javafx.stage.Stage stage && stage.isShowing()
                    && stage.getScene() != null
                    && stage.getScene().getRoot() instanceof javafx.scene.control.DialogPane) {
                stage.close();
            }
        }
    }

    @SuppressWarnings("unchecked")
    private static <T> ComboBox<T> castCombo(Object node) {
        return (ComboBox<T>) node;
    }
}
