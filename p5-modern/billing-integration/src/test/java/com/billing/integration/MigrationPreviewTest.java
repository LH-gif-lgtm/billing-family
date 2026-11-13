package com.billing.integration;

import static org.junit.jupiter.api.Assertions.*;

import com.billing.integration.migration.MigrationPreviewPane;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** R12-06 预演 GUI：合成校验、隔离记录、试迁、回滚、对账（真实 Stage）。 */
class MigrationPreviewTest {
    @BeforeAll static void startToolkit() throws Exception {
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

    private static void click(Scene scene, String id) {
        var button = (Button) scene.lookup("#" + id);
        assertNotNull(button, id);
        button.fire();
        scene.getRoot().applyCss();
        scene.getRoot().layout();
    }

    private static String stat(Scene scene, String caption) {
        for (var node : scene.getRoot().lookupAll(".stat")) {
            var labels = node.lookupAll(".label").stream().map(item -> ((Label) item).getText()).toList();
            if (!labels.isEmpty() && labels.getFirst().equals(caption) && labels.size() > 1) return labels.get(1);
        }
        return "";
    }

    @Test void previewValidatesIsolatesAppliesRollsBackAndReconciles() throws Exception {
        fx(() -> {
            var stage = new Stage(StageStyle.UNDECORATED);
            try {
                var pane = new MigrationPreviewPane();
                stage.setScene(new Scene(pane, 1440, 900));
                stage.show();
                var scene = stage.getScene();
                assertTrue(scene.getRoot().lookupAll(".label").stream()
                        .map(node -> ((Label) node).getText()).anyMatch(text -> text.contains("隔离预演")));
                assertTrue(scene.getRoot().lookupAll(".muted").stream()
                        .map(node -> ((Label) node).getText()).anyMatch(text -> text.contains("隔离 8 条")),
                        "合成源应产生 8 类隔离记录");

                click(scene, "migration-apply");
                assertEquals("2 条", stat(scene, "SKU"));
                assertEquals("2 条", stat(scene, "库存"));
                assertEquals("1 条", stat(scene, "凭证"));
                shot(scene, "r12/migration-applied");

                click(scene, "migration-reconcile");
                assertTrue(scene.getRoot().lookupAll(".label").stream()
                        .map(node -> ((Label) node).getText())
                        .anyMatch(text -> text.contains("存在差异")), "源/目标数量不同必须报告差异");

                click(scene, "migration-reset");
                click(scene, "migration-rollback");
                assertEquals("0 条", stat(scene, "SKU"), "回滚后目标不得残留");
                assertTrue(scene.getRoot().lookupAll(".label").stream()
                        .map(node -> ((Label) node).getText())
                        .anyMatch(text -> text.contains("回滚")), "必须显示回滚结果");
                shot(scene, "r12/migration-rollback");
            } finally {
                stage.close();
            }
            return null;
        });
    }

    private static final String CAPTURES = System.getenv("P5_R11_CAPTURES");

    private static void shot(Scene scene, String name) throws Exception {
        scene.getRoot().applyCss();
        scene.getRoot().layout();
        if (CAPTURES == null || CAPTURES.isBlank()) return;
        var pixels = scene.snapshot(null);
        int width = (int) pixels.getWidth(), height = (int) pixels.getHeight();
        var image = new java.awt.image.BufferedImage(width, height, java.awt.image.BufferedImage.TYPE_INT_ARGB);
        int[] row = new int[width];
        for (int y = 0; y < height; y++) {
            pixels.getPixelReader().getPixels(0, y, width, 1,
                    javafx.scene.image.PixelFormat.getIntArgbInstance(), row, 0, width);
            image.setRGB(0, y, width, 1, row, 0, width);
        }
        var destination = java.nio.file.Path.of(CAPTURES).resolve(name + ".png");
        java.nio.file.Files.createDirectories(destination.getParent());
        javax.imageio.ImageIO.write(image, "png", destination.toFile());
    }
}
