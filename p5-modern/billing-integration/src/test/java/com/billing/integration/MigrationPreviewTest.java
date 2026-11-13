package com.billing.integration;

import static org.junit.jupiter.api.Assertions.*;

import com.billing.integration.migration.MigrationPreviewPane;
import com.billing.integration.migration.mdb.SyntheticMdbFixture;
import com.healthmarketscience.jackcess.ColumnBuilder;
import com.healthmarketscience.jackcess.DataType;
import com.healthmarketscience.jackcess.Database;
import com.healthmarketscience.jackcess.DatabaseBuilder;
import com.healthmarketscience.jackcess.TableBuilder;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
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
import org.junit.jupiter.api.io.TempDir;

/** R12-06 预演 GUI：合成校验、隔离记录、试迁、回滚、对账（真实 Stage）。 */
class MigrationPreviewTest {
    @TempDir Path temp;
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
                assertTrue(scene.getRoot().lookupAll(".label").stream()
                        .map(node -> ((Label) node).getText()).anyMatch(text -> text.contains("映射状态（结构）")));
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

    @Test void selectingFixtureLoadsItAndUnsupportedFormatIsRejected() throws Exception {
        var fixture = SyntheticMdbFixture.write(temp.resolve("case.mdb"));
        var unknown = temp.resolve("unknown.mdb");
        Files.writeString(unknown, "not a jet database", StandardCharsets.UTF_8);

        fx(() -> {
            var pane = new MigrationPreviewPane();
            assertTrue(pane.load(fixture));
            assertTrue(pane.sourceText().contains("case.mdb"));
            assertTrue(pane.summaryText().contains("隔离 8 条"));
            assertTrue(pane.statusText().contains("结构完整"));

            assertFalse(pane.load(unknown));
            assertTrue(pane.statusText().contains("仅支持 Jet MDB"));
            assertTrue(pane.sourceText().contains("格式不支持"));
            assertTrue(pane.summaryText().contains("隔离 8 条"), "拒绝未知格式后不得改写预演源");
            return null;
        });
    }

    @Test void realJetMdbLoadsReadOnlyWithCompatibilityWarning() throws Exception {
        var real = temp.resolve("generated.mdb");
        try (var database = new DatabaseBuilder(real).setFileFormat(Database.FileFormat.V2000).create()) {
            new TableBuilder("商品资料")
                    .addColumn(new ColumnBuilder("商品编码", DataType.TEXT))
                    .addColumn(new ColumnBuilder("商品名称", DataType.TEXT))
                    .addColumn(new ColumnBuilder("单位", DataType.TEXT))
                    .addColumn(new ColumnBuilder("成本价", DataType.MONEY))
                    .addColumn(new ColumnBuilder("售价", DataType.MONEY))
                    .toTable(database)
                    .addRow("S1", "折叠周转箱", "件", new BigDecimal("10.00"), new BigDecimal("15.00"));
        }
        var before = Files.readAllBytes(real);
        fx(() -> {
            var pane = new MigrationPreviewPane();
            assertTrue(pane.load(real));
            assertTrue(pane.sourceText().contains("真实 MDB 只读"));
            assertTrue(pane.statusText().contains("NOT_VERIFIED"));
            assertTrue(pane.summaryText().contains("SKU 1"));
            return null;
        });
        assertArrayEquals(before, Files.readAllBytes(real), "预演加载不得修改真实源文件");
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
