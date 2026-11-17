package com.billing.formal.isolated;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Path;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.TabPane;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** V4.0 统一隔离入口：正式商贸 FXML + 财务分析 + 19 数据集浏览器在同一 Stage 内可用。 */
class UnifiedIsolatedStageTest {
    @TempDir Path temp;

    @BeforeAll
    static void startToolkit() throws Exception {
        var latch = new CountDownLatch(1);
        try {
            Platform.startup(latch::countDown);
        } catch (IllegalStateException alreadyStarted) {
            latch.countDown();
        }
        assertTrue(latch.await(20, TimeUnit.SECONDS));
        Platform.setImplicitExit(false);
    }

    private static <T> T fx(Callable<T> action) throws Exception {
        var task = new FutureTask<>(action);
        Platform.runLater(task);
        return task.get(60, TimeUnit.SECONDS);
    }

    @Test
    void unifiedAppRendersFormalPagesAndDatasetBrowser() throws Exception {
        var app = new UnifiedIsolatedApp();
        var root = fx(() -> app.build(temp));
        fx(() -> {
            var stage = new Stage(StageStyle.UNDECORATED);
            stage.setScene(new Scene(root, 1600, 960));
            stage.show();
            stage.toFront();
            var tabs = (TabPane) root.lookup("#formal-workspace-tabs");
            assertNotNull(tabs, "统一 TabPane 未渲染");
            assertEquals(4, tabs.getTabs().size(), "V4.7：商贸/财务/数据集/智能库存中心");
            assertNull(root.lookup("#unified-load-error"),
                    "正式 FXML 页面加载失败：" + (root.lookup("#unified-load-error") == null
                            ? "" : ((javafx.scene.control.Label) root.lookup("#unified-load-error")).getText()));
            tabs.getSelectionModel().select(2);
            assertEquals(25, app.datasetBrowser().datasetCount());
            app.datasetBrowser().selectDataset("party-summary");
            assertEquals(2, app.datasetBrowser().visibleRowCount());

            // 跨模块闭环：正式 Service 新增订单 → 同一 GUI 数据集刷新可见。
            app.datasetBrowser().selectDataset("sales-orders");
            assertEquals(1, app.datasetBrowser().visibleRowCount());
            app.createSaleOrder();
            app.datasetBrowser().refresh();
            assertEquals(2, app.datasetBrowser().visibleRowCount(),
                    "正式业务写入后数据集应刷新看到新订单");
            app.stop();
            return null;
        });
    }
}
