package com.billing.formal.isolated;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Path;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** V4.8 统一入口（隔离候选）：单壳导航承载正式商贸/报表/数据集/智能库存/数据安全；跨模块刷新。 */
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
        return task.get(90, TimeUnit.SECONDS);
    }

    @Test
    void unifiedShellCarriesFormalPagesAndDatasetBrowser() throws Exception {
        var app = new UnifiedIsolatedApp();
        var root = fx(() -> app.build(temp));
        fx(() -> {
            var stage = new Stage(StageStyle.UNDECORATED);
            try {
                stage.setScene(new Scene(root, 1600, 960));
                stage.show();
                stage.toFront();
                var shell = app.shell();
                assertNotNull(shell, "统一产品壳未构建");
                assertNotNull(root.lookup("#unified-product-shell"));
                assertNotNull(root.lookup("#shell-user"));
                assertTrue(((Label) root.lookup("#shell-user")).getText().startsWith("用户："));
                shell.navigate("trade");
                root.applyCss();
                root.layout();
                assertNotNull(root.lookup("#tabs"), "正式商贸工作台未加载");
                shell.navigate("datasets");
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
            } finally {
                stage.close();
            }
            return null;
        });
    }
}
