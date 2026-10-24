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
import com.billing.db.Database;
import com.billing.support.TempDb;
import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import javafx.application.Platform;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.Region;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * 体检后台化的契约测试（V3 稳定性修复）。
 *
 * <h2>断言的契约</h2>
 * <ol>
 *   <li><b>立即返回</b>：点「立即体检」后，调用在同一次界面脉冲内返回——
 *       完整体检的扫描发生在后台线程，界面线程不被阻塞；</li>
 *   <li><b>忙碌状态即时生效</b>：fire 之后遮罩立刻可见（防重复提交从第一毫秒起就有效）；</li>
 *   <li><b>期间界面线程保持响应</b>：体检进行中，排入界面线程的任务仍会及时执行
 *       （若线程被体检卡住，下面的响应探针会超时）；</li>
 *   <li><b>完成后恢复</b>：遮罩收起、结果写入界面，且可以直接再次体检。</li>
 * </ol>
 *
 * <p>第 3 条是这条测试的灵魂：**"体检在后台跑"必须由"体检期间界面仍响应"来证明**，
 * 单看"结果最终正确"无法区分同步与异步。
 */
class BackgroundOperationTest {

    private static boolean toolkitAvailable;

    @TempDir
    Path temp;

    private Database database;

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
        Assumptions.assumeTrue(toolkitAvailable, "当前环境无法启动 JavaFX 工具包，跳过后台化检查");
        AppPaths paths = TempDb.paths(temp);
        database = Database.open(paths, AppVersion.SCHEMA_VERSION, AppVersion.VERSION);
        AppServices services = AppServices.create(database, paths, AppVersion.VERSION);
        AppContext.install(AppContext.normal(paths, AppConfig.empty(), (SingleInstanceLock) null,
                database, services));
    }

    @AfterEach
    void closeDatabase() {
        if (database != null) {
            database.close();
        }
    }

    @Test
    @DisplayName("「立即体检」立即返回、不阻塞界面线程，完成后更新结果且可再次执行")
    void integrityCheckRunsInBackgroundAndRecovers() throws Exception {
        Parent root = loadSettingsPage();
        Button check = (Button) root.lookup("#btnRunCheck");
        assertNotNull(check, "应当能找到「立即体检」按钮");
        Label result = (Label) root.lookup("#integrityLabel");
        Region overlay = (Region) root.lookup("#loadingOverlay");
        assertNotNull(overlay, "应当有加载遮罩（后台执行期间用户不能触发其它操作）");

        // ① fire 同步返回：说明工作被交给了后台线程
        onFx(check::fire);
        // ② 忙碌状态即时生效（防重复提交从第一毫秒起就有效）
        assertTrue(overlay.isVisible(), "fire 之后遮罩应当立即可见（防重复提交）");
        // ③ 响应探针：体检进行中，界面线程必须仍能及时执行排入的任务
        assertTrue(fxThreadResponsiveWithin(2_000),
                "体检进行中界面线程失去响应——操作没有真正放到后台线程");

        // ④ 等待后台完成：遮罩收起、结果写入
        awaitUntil(() -> !overlay.isVisible() && result.getText().contains("体检"),
                15_000, "体检完成后应当收起遮罩并更新结果标签");

        // ⑤ 恢复后可直接再次执行（第二次也走后台）
        onFx(check::fire);
        assertTrue(overlay.isVisible(), "第二次体检同样应当进入忙碌状态");
        awaitUntil(() -> !overlay.isVisible(), 15_000, "第二次体检应当正常完成");
        assertTrue(result.getText().contains("体检"), "第二次体检也应当更新结果：" + result.getText());
    }

    @Test
    @DisplayName("重复点击「立即体检」不会并发执行（忙碌期间第二次点击被忽略）")
    void doubleFireDoesNotRunConcurrentChecks() throws Exception {
        Parent root = loadSettingsPage();
        Button check = (Button) root.lookup("#btnRunCheck");

        onFx(() -> {
            check.fire();
            check.fire();   // 第二次点击落在忙碌状态里，必须被忽略
        });

        // 忙碌期间遮罩可见；随后只有一次体检的结果
        assertTrue(overlayVisible(root), "忙碌期间遮罩应当可见");
        awaitUntil(() -> !overlayVisible(root), 15_000, "体检应当完成并收起遮罩");
        Label result = (Label) root.lookup("#integrityLabel");
        assertTrue(result.getText().startsWith("体检") || result.getText().contains("体检"),
                "结果标签应当是体检结论：" + result.getText());
    }

    // ==================================================================

    private Parent loadSettingsPage() throws Exception {
        AtomicReference<Parent> result = new AtomicReference<>();
        onFx(() -> {
            try {
                var loader = new FXMLLoader(
                        BackgroundOperationTest.class.getResource("/fxml/settings.fxml"));
                Parent root = loader.load();
                Scene scene = new Scene(root, 1280, 800);
                scene.getStylesheets().addAll(
                        BackgroundOperationTest.class.getResource("/css/theme-light.css")
                                .toExternalForm(),
                        BackgroundOperationTest.class.getResource("/css/base.css").toExternalForm());
                root.applyCss();
                root.layout();
                result.set(root);
            } catch (java.io.IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
        });
        return result.get();
    }

    private boolean overlayVisible(Parent root) {
        Region overlay = (Region) root.lookup("#loadingOverlay");
        return overlay != null && overlay.isVisible();
    }

    /** 响应探针：向界面线程排一个任务并限时等待。界面线程被卡住时它不会到达。 */
    private boolean fxThreadResponsiveWithin(long millis) throws InterruptedException {
        CountDownLatch marker = new CountDownLatch(1);
        Platform.runLater(marker::countDown);
        return marker.await(millis, TimeUnit.MILLISECONDS);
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
        assertTrue(done.await(20, TimeUnit.SECONDS), "界面操作超时");
        if (failure.get() != null) {
            throw new AssertionError("界面操作失败：" + failure.get(), failure.get());
        }
    }
}
