package com.billing.formal.isolated;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Path;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** V4.0 真实 JavaFX Stage：现代数据集工作台在隔离 SQLite 上浏览正式适配器数据。 */
class DatasetBrowserStageTest {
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
    void browserShowsFormalDatasetsAndExportPreviewOnRealStage() throws Exception {
        try (var ledger = IsolatedLedgerBootstrap.open(temp)) {
            var browser = fx(() -> {
                var view = new DatasetBrowser(ledger.adapter());
                var stage = new Stage(StageStyle.UNDECORATED);
                stage.setScene(new Scene(view, 1440, 900));
                stage.show();
                stage.toFront();
                return view;
            });
            assertEquals(25, browser.datasetCount());
            fx(() -> {
                for (var id : browser.datasetIds()) {
                    browser.selectDataset(id);
                    assertTrue(browser.columnCount() > 0, "数据集未渲染列：" + id);
                }
                browser.selectDataset("party-summary");
                assertEquals(2, browser.visibleRowCount());
                assertTrue(browser.totalsText().contains("500.00"), browser.totalsText());
                assertTrue(browser.totalsText().contains("300.00"), browser.totalsText());
                browser.exportNow();
                assertTrue(browser.noticeText().contains("导出预览生成：3 行"), browser.noticeText());
                browser.selectDataset("inventory-ledger");
                assertEquals(1, browser.visibleRowCount());
                return null;
            });
        }
    }
}
