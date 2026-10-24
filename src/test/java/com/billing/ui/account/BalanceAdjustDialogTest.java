package com.billing.ui.account;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.app.AppConfig;
import com.billing.app.AppContext;
import com.billing.app.AppPaths;
import com.billing.app.AppServices;
import com.billing.app.AppVersion;
import com.billing.app.SingleInstanceLock;
import com.billing.db.Database;
import com.billing.support.TempDb;
import com.billing.ui.viewmodel.BalanceAdjustViewModel;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.Dialog;
import javafx.scene.control.DialogPane;
import javafx.scene.control.TextField;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * 余额调整对话框的提交行为（V3 稳定性修复）。
 *
 * <h2>修的问题</h2>
 * 提交失败时对话框立即关闭——用户刚输入的实际余额与备注全部丢失，必须重新打开重新填。
 * 修法是把提交挪进确认按钮的**事件过滤器**：失败时消费事件（对话框保持打开、输入保留、
 * 错误可见），成功时放行（对话框关闭并带回提示）。
 *
 * <p>测试用真实的确认按钮事件驱动（而不是直接调 ViewModel），
 * 因为要验证的正是"点确认按钮"这条用户路径。
 */
class BalanceAdjustDialogTest {

    private static boolean toolkitAvailable;

    @TempDir
    Path temp;

    private Database database;
    private AppServices services;
    private long cashId;
    private long cashBefore;
    private Stage hostStage;
    private Dialog<String> openDialog;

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
        Assumptions.assumeTrue(toolkitAvailable, "当前环境无法启动 JavaFX 工具包，跳过对话框检查");
        AppPaths paths = TempDb.paths(temp);
        database = Database.open(paths, AppVersion.SCHEMA_VERSION, AppVersion.VERSION);
        services = AppServices.create(database, paths, AppVersion.VERSION);
        AppContext.install(AppContext.normal(paths, AppConfig.empty(), (SingleInstanceLock) null,
                database, services));
        cashId = services.accounts().findByName("现金").orElseThrow().id();
        cashBefore = balanceOf(cashId);
    }

    @AfterEach
    void cleanup() throws Exception {
        onFx(() -> {
            // 关掉本用例留下的所有窗口（对话框与错误提示框），避免泄漏到下一个用例
            for (Window window : List.copyOf(javafx.stage.Window.getWindows())) {
                if (window instanceof Stage stage) {
                    stage.close();
                }
            }
        });
        if (database != null) {
            database.close();
        }
    }

    @Test
    @DisplayName("提交成功：对话框带回提示并关闭，余额调整账单真的写入了")
    void successfulSubmitWritesTheAdjustment() throws Exception {
        DialogSession session = openDialog();

        onFx(() -> {
            scheduleErrorDialogDismissal(session.dialog());
            session.actual().setText("3200.00");
            session.confirm().fire();
        });

        assertEquals("已生成余额调整账单 ¥3,200.00，账户余额现已为 ¥3,200.00",
                session.dialog().getResult(), "成功提交后应当通过结果带回提示文案");
        assertEquals(320_000L, balanceOf(cashId), "余额调整应当真实写入（¥3,200.00 = 320000 分）");
        assertFalse(session.dialog().isShowing(), "成功提交后对话框应当关闭");
    }

    @Test
    @DisplayName("提交失败：对话框保持打开、输入保留、余额不变（曾经直接关闭丢掉全部输入）")
    void failedSubmitKeepsTheDialogOpenWithInput() throws Exception {
        DialogSession session = openDialog();

        // Service 对"实际余额与当前余额相同"的调整会拒绝（delta 为零的调整毫无意义），
        // 这是一条真实的失败路径：输入格式合法、按钮可用、但 Service 拒绝。
        long sameAsNow = balanceOf(cashId);
        String sameAsNowText = com.billing.domain.Money.ofMinor(sameAsNow).format();

        onFx(() -> {
            session.actual().setText(sameAsNowText);
            scheduleErrorDialogDismissal(session.dialog());
            session.confirm().fire();
        });

        assertTrue(session.dialog().isShowing(), "失败后对话框应当仍然打开，等待用户修正");
        assertEquals(sameAsNowText, session.actual().getText(),
                "失败后用户输入的金额必须原样保留");
        assertEquals(cashBefore, balanceOf(cashId), "失败的提交不得写入任何账单");
    }

    @Test
    @DisplayName("成功后对话框关闭：关闭后不再有点击面，天然防重复提交")
    void dialogClosesAfterSuccessSoNoDoubleSubmit() throws Exception {
        DialogSession session = openDialog();

        onFx(() -> {
            session.actual().setText("3200.00");
            session.confirm().fire();
        });
        assertFalse(session.dialog().isShowing(), "成功提交后对话框应当关闭");
        long afterFirst = balanceOf(cashId);

        // 对话框已关闭，生产环境里用户不再有点击面；这里的程序化 fire 是在验证
        // "即使被误触发，重复的调整也会被 Service 拒绝（差额为零）"——
        // 那次拒绝会弹错误模态框，测试里调度关闭它后再断言余额不变。
        onFx(() -> {
            scheduleErrorDialogDismissal(session.dialog());
            session.confirm().fire();
        });
        assertEquals(afterFirst, balanceOf(cashId),
                "第二次点击不得再写入账单（差额为零的调整被 Service 拒绝）");
    }

    // ==================================================================

    /** 对话框与其关键控件（事件驱动测试的把手）。 */
    private record DialogSession(Dialog<String> dialog, TextField actual, Button confirm) {
    }

    private DialogSession openDialog() throws Exception {
        AtomicReference<DialogSession> result = new AtomicReference<>();
        onFx(() -> {
            BalanceAdjustViewModel viewModel = new BalanceAdjustViewModel(
                    services.accountService(), services.transactionService());
            // 与生产一致：先 load 账户（对话框显示的"当前余额"来自它）。
            // 不 load 的话 account() 为 null，confirm() 在组装提示文案时就会 NPE。
            viewModel.load(cashId);
            Dialog<String> dialog = new BalanceAdjustDialog(null, viewModel);
            // Dialog 构造时已自带内部 Scene（DialogPane 就是根），不能再包一层。
            // show() 为非模态显示；测试直接驱动控件，不需要 showAndWait 的阻塞语义。
            // 显示后把窗口移到屏幕外，避免干扰操作者。
            dialog.show();
            for (Window window : Window.getWindows()) {
                if (window.getScene() != null
                        && window.getScene().getRoot() == dialog.getDialogPane()) {
                    window.setX(-3000);
                    window.setY(-3000);
                }
            }
            TextField actual = (TextField) dialog.getDialogPane().lookup(".text-field");
            // 用 ButtonType 定位确认按钮（ButtonType 自带 ButtonData）
            javafx.scene.control.ButtonType okType = dialog.getDialogPane().getButtonTypes()
                    .stream()
                    .filter(type -> type.getButtonData() == ButtonBar.ButtonData.OK_DONE)
                    .findFirst().orElseThrow();
            Button confirm = (Button) dialog.getDialogPane().lookupButton(okType);
            result.set(new DialogSession(dialog, actual, confirm));
        });
        return result.get();
    }

    /**
     * 排入若干"关闭错误提示框"的任务。
     *
     * <p>{@code UiErrors.show} 用模态 {@code showAndWait} 弹错误框；测试里没有人手点「关闭」，
     * 不排任务的话界面线程会永远停在嵌套事件循环里（这就是超时的原因）。
     * 排多次是因为一次 fire 可能弹出不止一个提示框。
     *
     * <p>只关**不是被测对话框**的窗口：被测对话框保持原样。
     */
    private void scheduleErrorDialogDismissal(Dialog<String> keep) {
        for (int i = 0; i < 6; i++) {
            Platform.runLater(() -> {
                for (Window window : List.copyOf(javafx.stage.Window.getWindows())) {
                    if (!(window instanceof Stage stage) || !stage.isShowing()) {
                        continue;
                    }
                    if (stage.getScene() != null
                            && stage.getScene().getRoot() instanceof DialogPane pane
                            && pane != keep.getDialogPane()) {
                        stage.close();
                    }
                }
            });
        }
    }

    private long balanceOf(long accountId) {
        return services.accounts().findById(accountId).orElseThrow().balanceMinor().toMinor();
    }

    // ==================================================================
    // FX 线程辅助
    // ==================================================================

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
        if (!done.await(20, TimeUnit.SECONDS)) {
            StringBuilder stack = new StringBuilder();
            for (var entry : Thread.getAllStackTraces().entrySet()) {
                if (!entry.getKey().getName().contains("JavaFX")) {
                    continue;
                }
                for (int i = 0; i < Math.min(entry.getValue().length, 15); i++) {
                    stack.append("    at ").append(entry.getValue()[i]).append("\n");
                }
            }
            throw new AssertionError("界面操作超时（20s），界面线程当前调用栈：\n" + stack);
        }
        if (failure.get() != null) {
            throw new AssertionError("界面操作失败：" + failure.get(), failure.get());
        }
    }
}
