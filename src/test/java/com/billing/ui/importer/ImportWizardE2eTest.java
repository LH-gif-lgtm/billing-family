package com.billing.ui.importer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.app.AppConfig;
import com.billing.app.AppContext;
import com.billing.app.AppPaths;
import com.billing.app.AppServices;
import com.billing.app.AppVersion;
import com.billing.app.SingleInstanceLock;
import com.billing.db.Database;
import com.billing.domain.ColumnMapping;
import com.billing.domain.TxnQuery;
import com.billing.domain.TxnSource;
import com.billing.support.TempDb;
import com.billing.ui.viewmodel.ImportExportViewModel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DialogPane;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TableView;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * 导入向导的端到端验证（V3 稳定性修复 S4）。
 *
 * <p>已有 {@code ImportExportUiTest} 钉住了视图模型层的解析 / 预览 / 执行语义，
 * 但真正的五步对话框（{@link ImportWizardDialog}）此前没有任何测试驱动过：
 * 列下拉的「+1 = 不使用」偏移、预览表填充、有错误行时拦在第③步、确认后的
 * 管理员二次验证 → 后台写入 → 结果页，都只靠人手点过。
 *
 * <h2>这条测试怎么做到无头环境走完整链路</h2>
 * <ol>
 *   <li><b>文件选择框</b>：调用包内缝 {@code loadFile(Path)}（系统选择框拿到路径后
 *       本来就走这里），不碰原生对话框；</li>
 *   <li><b>管理员二次验证</b>：用真弹窗、真 PIN。确认导入后 {@code showAndWait}
 *       跑嵌套事件循环，测试线程趁此时找到弹窗、填入 PIN、点「登录」——
 *       验证逻辑、会话接管（adoptReverified）全部走生产代码；</li>
 *   <li><b>后台写入</b>：导入经 {@code FxBackgroundTasks} 真正落到独立线程，
 *       测试等待结果页出现后，在数据库里核对笔数、来源与余额。</li>
 * </ol>
 */
class ImportWizardE2eTest {

    private static final char[] PIN = "482913".toCharArray();

    private static boolean toolkitAvailable;

    @TempDir
    Path temp;

    private AppPaths paths;
    private Database database;
    private AppServices services;
    private ImportExportViewModel viewModel;
    private ImportWizardDialog wizard;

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
    void setUp() throws Exception {
        Assumptions.assumeTrue(toolkitAvailable, "当前环境无法启动 JavaFX 工具包，跳过导入向导端到端检查");
        paths = TempDb.paths(temp);
        database = Database.open(paths, AppVersion.SCHEMA_VERSION, AppVersion.VERSION);
        services = AppServices.create(database, paths, AppVersion.VERSION);
        AppContext.install(AppContext.normal(paths, AppConfig.empty(), (SingleInstanceLock) null,
                database, services));
        // 管理员身份 + PIN：第④步的二次验证用真弹窗、真 PIN 走完整链路
        long identityId = services.authenticationService().identities().get(0).id();
        services.authenticationService().initializeCredential(identityId, "PIN", PIN);
        services.securitySession().switchTo(
                services.authenticationService().authenticate(identityId, PIN));

        onFx(() -> {
            viewModel = new ImportExportViewModel(services.importService(), services.exportService(),
                    services.accountService(), services.categoryService(),
                    services.authorizedExportService(), services.privilegedOperations(),
                    services.familyFinanceService(), services.securitySession());
            wizard = new ImportWizardDialog(null, viewModel);
            // Dialog 构造时已自带内部 Scene（DialogPane 就是根），不能再包一层。
            // show() 为非模态显示；测试直接驱动控件，不需要 showAndWait 的阻塞语义。
            // 显示后把窗口移到屏幕外，避免干扰操作者。
            wizard.show();
            for (Window window : Window.getWindows()) {
                if (window.getScene() != null
                        && window.getScene().getRoot() == wizard.getDialogPane()) {
                    window.setX(-3000);
                    window.setY(-3000);
                }
            }
            assertNotNull(windowOfWizard(), "向导窗口应当已经显示");
            wizard.getDialogPane().applyCss();
            wizard.getDialogPane().layout();
        });
    }

    @AfterEach
    void tearDown() throws Exception {
        onFx(() -> {
            if (wizard != null) {
                wizard.hide();
            }
        });
        if (database != null) {
            database.close();
        }
    }

    @Test
    @DisplayName("五步全链路：自动映射→预览→确认（真二次验证）→后台导入→数据落库")
    void fiveStepsImportAndDataLands() throws Exception {
        int rowCount = 2000;
        Path csv = writeCsv(rowCount);
        long cashId = services.accounts().findByName("现金").orElseThrow().id();

        // ① 选文件（缝：系统文件选择框之后的真实载入路径）
        onFx(() -> wizard.loadFile(csv));
        assertEquals("① 选择文件", stepTitleText(), "载入后应停在第①步等用户点下一步");

        // ①→②：列下拉已按列名自动预选（+1 偏移约定在这里被真实 exercised）
        onFx(() -> {
            navButton("下一步").fire();
            assertEquals("② 对应关系", stepTitleText());
        });
        onFx(() -> {
            ComboBox<?> modeBox = comboBoxes().stream()
                    .filter(box -> !box.getItems().isEmpty()
                            && box.getItems().get(0) instanceof ColumnMapping.AmountMode)
                    .findFirst().orElseThrow();
            assertEquals(ColumnMapping.AmountMode.POSITIVE_MEANS_EXPENSE, modeBox.getValue(),
                    "单金额列应默认「正数为支出」——猜反方向整批收入会变支出");
            assertTrue(comboBoxes().stream().anyMatch(box -> "日期".equals(box.getValue())),
                    "日期列应自动预选「日期」");
            assertTrue(comboBoxes().stream().anyMatch(box -> "金额".equals(box.getValue())),
                    "金额列应自动预选「金额」");
            ComboBox<?> accountBox = comboBoxes().stream()
                    .filter(box -> !box.getItems().isEmpty()
                            && box.getItems().get(0) instanceof com.billing.domain.Account)
                    .findFirst().orElseThrow();
            assertEquals("现金", ((com.billing.domain.Account) accountBox.getValue()).name(),
                    "默认账户应是现金");
        });

        // ②→③：预览页展示解析结论，2000 行只列前 200 行（PREVIEW_LIMIT）
        onFx(() -> {
            navButton("下一步").fire();
            assertEquals("③ 预览", stepTitleText());
        });
        onFx(() -> {
            assertNotNull(labelContaining("可导入 2000 行"),
                    "预览摘要应说明解析结论：" + previewSummaryText());
            TableView<?> previewTable = wizard.getDialogPane().lookupAll(".table-view").stream()
                    .map(TableView.class::cast)
                    .findFirst().orElseThrow();
            assertEquals(200, previewTable.getItems().size(),
                    "预览表最多列 200 行，避免几千行卡住界面");
            assertNotNull(labelContaining("没有发现问题"),
                    "干净文件在预览页应显示「没有发现问题」");
        });

        // ③→④：确认页给出导入数量，按钮变为「确认导入」且可用
        onFx(() -> {
            navButton("下一步").fire();
            assertEquals("④ 确认导入", stepTitleText());
            Button confirm = navButton("确认导入");
            assertTrue(!confirm.isDisable(), "可导入时确认按钮应当可用");
            assertNotNull(labelContaining("将导入 2000 笔账单"),
                    "确认页应写明导入数量");
        });

        // 占住真实后台单线程：确认后导入必然仍在排队，不能靠机器快慢或最终结果
        // 代替“FX 线程可响应 + 关闭被拦截”的实际观察。
        CountDownLatch workerEntered = new CountDownLatch(1);
        CountDownLatch releaseWorker = new CountDownLatch(1);
        com.billing.ui.FxBackgroundTasks.submit(() -> {
            workerEntered.countDown();
            try {
                if (!releaseWorker.await(30, TimeUnit.SECONDS)) {
                    throw new AssertionError("测试没有及时释放导入后台闸门");
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new AssertionError(e);
            }
            return Boolean.TRUE;
        }, ignored -> { }, failure -> { });
        assertTrue(workerEntered.await(5, TimeUnit.SECONDS), "受控后台闸门应已占住执行线程");

        try {
        // ④→⑤：点确认 → 真二次验证弹窗（showAndWait 嵌套循环）→ 后台导入
        Platform.runLater(() -> navButton("确认导入").fire());
        PasswordField pinField = awaitReverifyDialog();
        onFx(() -> {
            pinField.setText("482913");
            DialogPane pane = (DialogPane) pinField.getScene().getRoot();
            ButtonType ok = pane.getButtonTypes().stream()
                    .filter(type -> type.getButtonData() == ButtonBar.ButtonData.OK_DONE)
                    .findFirst().orElseThrow();
            ((Button) pane.lookupButton(ok)).fire();
        });

        // 必须真正观察到拦截与进行中步骤同时存在；不再接受“已经到⑤结果”替代。
        java.util.concurrent.atomic.AtomicBoolean interceptSeen =
                new java.util.concurrent.atomic.AtomicBoolean(false);
        awaitUntil(() -> {
            java.util.concurrent.CountDownLatch probe = new java.util.concurrent.CountDownLatch(1);
            Platform.runLater(() -> {
                try {
                    if (wizard.getOnCloseRequest() != null
                            && "④ 确认导入".equals(stepTitleText())) {
                        interceptSeen.set(true);
                    }
                } finally {
                    probe.countDown();
                }
            });
            try {
                if (!probe.await(5, java.util.concurrent.TimeUnit.SECONDS)) {
                    return false;
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
            return interceptSeen.get();
        }, 15_000, "后台闸门关闭时，FX 必须响应并展示第④步的关闭拦截");
        assertTrue(interceptSeen.get(), "必须观察到进行中的关闭拦截，最终结果不能代替");
        onFx(() -> {
            assertEquals("④ 确认导入", stepTitleText(), "后台未释放前不能提前显示完成");
            assertNotNull(wizard.getOnCloseRequest());
            wizard.close();
            assertTrue(wizard.isShowing(), "导入排队期间的关闭请求必须被真实消费");
            assertEquals("④ 确认导入", stepTitleText());
        });
        assertEquals(0, services.txns().count(TxnQuery.builder().build()),
                "后台任务排队期间不能在 FX 线程偷偷完成导入");
        } finally {
            releaseWorker.countDown();
        }

        awaitUntil(() -> "⑤ 结果".equals(stepTitleText()), 30_000,
                "导入完成后应进入结果页；当前停在：" + stepTitleText());
        onFx(() -> {
            assertNull(wizard.getOnCloseRequest(), "导入完成后应移除关闭拦截");
            assertNotNull(labelContaining("已导入 2000 笔账单"),
                    "结果页应写明导入笔数");
            assertNotNull(labelContaining("批次编号"),
                    "结果页应给出批次编号，便于到「数据导入」页整批撤销");
        });

        // 数据真的落库：笔数、来源标记、余额，以及批次可撤销
        assertEquals(rowCount, services.txns().count(TxnQuery.builder().build()),
                "2000 行 CSV 应导入 2000 笔账单");
        var saved = services.txns().search(TxnQuery.builder().build()).items().get(0);
        assertEquals(TxnSource.IMPORT, saved.txn().source(), "导入账单的来源应是 IMPORT");
        assertNotNull(saved.txn().importBatchId(), "导入账单应带批次号");
        assertEquals(-2_000_000L, services.accounts().findById(cashId).orElseThrow()
                        .balanceMinor().toMinor(),
                "2000 笔 ¥10.00 支出应把现金余额打到 -¥20,000.00");
        onFx(() -> {
            assertEquals(1, viewModel.batches().size(), "导入后批次列表应有 1 条");
            assertTrue(viewModel.batches().get(0).canRevert(), "刚导入的批次应可整批撤销");
        });
    }

    @Test
    @DisplayName("有错误行的文件被拦在预览页：必须修正文件才能继续（BR-902）")
    void errorRowsBlockAdvancingPastPreview() throws Exception {
        Path csv = temp.resolve("wizard_bad.csv");
        Files.write(csv, """
                日期,金额,备注
                2026-09-15,68.00,买菜
                2026-09-16,12.3.4,写错了
                """.getBytes(StandardCharsets.UTF_8));

        onFx(() -> wizard.loadFile(csv));
        onFx(() -> {
            navButton("下一步").fire();
            assertEquals("② 对应关系", stepTitleText());
        });
        onFx(() -> {
            navButton("下一步").fire();
            assertEquals("③ 预览", stepTitleText());
        });

        onFx(() -> {
            assertNotNull(labelContaining("错误 1 条"), "预览页应提示错误行数");
            ListView<?> issueList = wizard.getDialogPane().lookupAll(".list-view").stream()
                    .map(ListView.class::cast)
                    .findFirst().orElse(null);
            assertTrue(issueList != null && issueList.getItems().stream()
                            .map(Object::toString)
                            .anyMatch(item -> item.contains("第 3 行") && item.contains("金额格式错误")),
                    "问题清单应指出第 3 行金额格式错误，实际："
                            + (issueList == null ? "无" : issueList.getItems()));
        });

        onFx(() -> {
            navButton("下一步").fire();
            assertEquals("③ 预览", stepTitleText(),
                    "有错误行时点下一步必须留在预览页，禁止「选文件即写库」的半截导入");
        });
    }

    // ================= 夹具 =================

    /** 向导的宿主窗口（Dialog.show() 创建的那个）。 */
    private Window windowOfWizard() {
        return Window.getWindows().stream()
                .filter(window -> window.getScene() != null
                        && window.getScene().getRoot() == wizard.getDialogPane())
                .findFirst().orElse(null);
    }

    /** 生成 n 行 ¥10.00 支出的 CSV（UTF-8，带表头）。 */
    private Path writeCsv(int rows) throws Exception {
        StringBuilder text = new StringBuilder("日期,金额,备注\n");
        for (int i = 0; i < rows; i++) {
            text.append(String.format("2026-09-%02d,10.00,批量第 %d 行%n", (i % 15) + 1, i + 1));
        }
        Path file = temp.resolve("wizard_e2e.csv");
        Files.write(file, text.toString().getBytes(StandardCharsets.UTF_8));
        return file;
    }

    private String stepTitleText() {
        javafx.scene.Node title = wizard.getDialogPane().lookup(".section-title");
        return title == null ? "" : ((Label) title).getText();
    }

    private Button navButton(String text) {
        return wizard.getDialogPane().lookupAll(".button").stream()
                .map(Button.class::cast)
                .filter(button -> text.equals(button.getText()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("找不到按钮：" + text));
    }

    @SuppressWarnings("unchecked")
    private java.util.List<ComboBox<Object>> comboBoxes() {
        return wizard.getDialogPane().lookupAll(".combo-box").stream()
                .map(node -> (ComboBox<Object>) node)
                .toList();
    }

    /** 按类型找标签（issueSummary 等会被 setAll 换掉 label 样式类，不能按 .label 查）。 */
    private Label labelContaining(String fragment) {
        return wizard.getDialogPane().lookupAll("*").stream()
                .filter(Label.class::isInstance)
                .map(Label.class::cast)
                .filter(label -> label.getText() != null && label.getText().contains(fragment))
                .findFirst()
                .orElse(null);
    }

    private String previewSummaryText() {
        return wizard.getDialogPane().lookupAll("*").stream()
                .filter(Label.class::isInstance)
                .map(Label.class::cast)
                .map(Label::getText)
                .filter(Objects::nonNull)
                .filter(text -> text.contains("可导入"))
                .findFirst().orElse("(无预览摘要)");
    }

    /** 等二次验证弹窗出现，返回其 PIN 输入框（showAndWait 阻塞界面线程期间也能被找到）。 */
    private PasswordField awaitReverifyDialog() throws Exception {
        long deadline = System.currentTimeMillis() + 15_000;
        AtomicReference<PasswordField> found = new AtomicReference<>();
        while (System.currentTimeMillis() < deadline) {
            onFx(() -> {
                PasswordField field = Window.getWindows().stream()
                        .filter(Window::isShowing)
                        .map(Window::getScene).filter(Objects::nonNull)
                        .map(Scene::getRoot)
                        .filter(DialogPane.class::isInstance)
                        .map(DialogPane.class::cast)
                        .filter(pane -> pane.lookup(".text-field") instanceof PasswordField)
                        .map(pane -> (PasswordField) pane.lookup(".text-field"))
                        .findFirst().orElse(null);
                found.set(field);
            });
            if (found.get() != null) {
                return found.get();
            }
            Thread.sleep(50);
        }
        throw new AssertionError("二次验证弹窗没有出现；当前步骤=" + stepTitleText()
                + "，界面线程是否被阻塞？");
    }

    private void awaitUntil(java.util.function.BooleanSupplier condition, long millis,
            String message) throws InterruptedException {
        long deadline = System.currentTimeMillis() + millis;
        while (System.currentTimeMillis() < deadline) {
            if (condition.getAsBoolean()) {
                return;
            }
            Thread.sleep(50);
        }
        throw new AssertionError(message + "（等待 " + millis + "ms 超时）");
    }

    private void onFx(Runnable action) throws Exception {
        java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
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
        assertTrue(done.await(20, TimeUnit.SECONDS), "界面操作超时");
        if (failure.get() != null) {
            throw new AssertionError("界面操作失败：" + failure.get(), failure.get());
        }
    }
}
