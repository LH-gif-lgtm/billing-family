package com.billing.uikit;

import static org.junit.jupiter.api.Assertions.*;

import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** UI Kit 真实 JavaFX Stage 验收：主题、分页、抽屉、状态、缩放。 */
class KitShowcaseTest {
    private static final String CAPTURES = System.getenv("P5_R11_CAPTURES");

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
        return task.get(30, TimeUnit.SECONDS);
    }

    @Test void showcaseCoversThemesPagingDrawerAndStates() throws Exception {
        fx(() -> {
            var stage = new Stage(StageStyle.UNDECORATED);
            try {
                var view = new KitShowcase();
                stage.setScene(new Scene(view, 1280, 720));
                stage.show();
                var scene = stage.getScene();
                assertNotNull(scene.lookup("#theme-toggle"));
                click(scene, "nav-数据");
                var summary = (Label) scene.lookup("#page-summary");
                assertEquals("共 23 条 · 第 1/3 页", summary.getText());
                click(scene, "page-next");
                assertTrue(((Label) scene.lookup("#page-summary")).getText().contains("第 2/3 页"));
                shot(scene, "uikit/data");
                click(scene, "nav-交互");
                click(scene, "demo-drawer-open");
                assertTrue(view.drawer().isOpen());
                shot(scene, "uikit/drawer");
                click(scene, "close-drawer");
                assertFalse(view.drawer().isOpen());
                click(scene, "theme-toggle");
                assertTrue(view.getStyleClass().contains("kit-dark"));
                shot(scene, "uikit/dark");
                click(scene, "nav-状态");
                click(scene, "state-denied");
                assertTrue(scene.getRoot().lookupAll(".state-title").stream()
                        .anyMatch(node -> ((Label) node).getText().contains("权限不足")));
                shot(scene, "uikit/denied");
            } finally {
                stage.close();
            }
            return null;
        });
    }

    @Test void scaleAndSmallWindowRemainUsable() throws Exception {
        fx(() -> {
            var stage = new Stage(StageStyle.UNDECORATED);
            try {
                var view = new KitShowcase();
                stage.setScene(new Scene(view, 1024, 640));
                stage.show();
                var scene = stage.getScene();
                var scale = (javafx.scene.control.ComboBox<?>) scene.lookup("#scale-select");
                scale.getSelectionModel().select(2);
                assertTrue(view.getStyle().contains("font-size:19.5px"), view.getStyle());
                click(scene, "nav-业务");
                assertNotNull(scene.lookup(".kit-page"));
                shot(scene, "uikit/scale-150");
            } finally {
                stage.close();
            }
            return null;
        });
    }

    private static void click(Scene scene, String id) {
        var node = scene.lookup("#" + id);
        assertNotNull(node, id);
        ((Button) node).fire();
        scene.getRoot().applyCss();
        scene.getRoot().layout();
    }

    private static void shot(Scene scene, String name) throws Exception {
        scene.getRoot().applyCss();
        scene.getRoot().layout();
        if (CAPTURES == null || CAPTURES.isBlank()) return;
        var pixels = scene.snapshot(null);
        int width = (int) pixels.getWidth(), height = (int) pixels.getHeight();
        var image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        int[] row = new int[width];
        for (int y = 0; y < height; y++) {
            pixels.getPixelReader().getPixels(0, y, width, 1,
                    javafx.scene.image.PixelFormat.getIntArgbInstance(), row, 0, width);
            image.setRGB(0, y, width, 1, row, 0, width);
        }
        Path destination = Path.of(CAPTURES).resolve(name + ".png");
        Files.createDirectories(destination.getParent());
        javax.imageio.ImageIO.write(image, "png", destination.toFile());
    }
}
