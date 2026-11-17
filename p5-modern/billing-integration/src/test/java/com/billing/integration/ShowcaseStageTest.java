package com.billing.integration;

import static org.junit.jupiter.api.Assertions.*;

import com.billing.integration.showcase.ShowcaseView;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** R11 集成演示壳真实 JavaFX Stage 验收：页面路由、四条闭环、权限负例、截图。 */
class ShowcaseStageTest {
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
        return task.get(60, TimeUnit.SECONDS);
    }

    @Test void showcaseNavigatesAllPagesAndRunsFourLoops() throws Exception {
        fx(() -> {
            var stage = new Stage(StageStyle.UNDECORATED);
            try {
                var view = new ShowcaseView();
                stage.setScene(new Scene(view, 1440, 900));
                stage.show();
                var scene = stage.getScene();
                click(scene, "nav-purchase");
                assertTrue(scene.getRoot().lookupAll(".page-title").stream()
                        .anyMatch(node -> ((Label) node).getText().contains("采购")));
                click(scene, "po-approve");
                click(scene, "po-receive");
                assertTrue(view.world().movements().stream().anyMatch(move -> move.type().equals("采购入库")));
                shot(scene, "integration/purchase");
                click(scene, "nav-sales");
                click(scene, "so-approve");
                click(scene, "so-ship");
                assertTrue(view.world().movements().stream().anyMatch(move -> move.type().equals("销售出库")));
                shot(scene, "integration/sales");
                click(scene, "nav-inventory");
                click(scene, "transfer-create");
                click(scene, "transfer-arrive");
                assertTrue(view.world().transfers().stream().anyMatch(transfer -> transfer.arrived() == 3));
                shot(scene, "integration/inventory");
                click(scene, "nav-funds");
                assertNotNull(scene.lookup(".kit-table"));
                shot(scene, "integration/funds");
                click(scene, "nav-reports");
                click(scene, "report-run");
                assertNotNull(scene.lookup(".kit-table"));
                shot(scene, "integration/reports");
                click(scene, "nav-decisions");
                assertTrue(scene.getRoot().lookupAll(".stat-value").stream()
                        .anyMatch(node -> ((Label) node).getText().contains("条")));
                shot(scene, "integration/decisions");
                click(scene, "nav-dashboard");
                click(scene, "run-all-loops");
                var result = (Label) scene.lookup("#flow-result");
                assertNotNull(result, "闭环结果标签缺失");
                assertTrue(result.getText().contains("采购") && result.getText().contains("销售")
                        && result.getText().contains("库存") && result.getText().contains("智能库存"));
                shot(scene, "integration/dashboard");
            } finally {
                stage.close();
            }
            return null;
        });
    }

    @Test void reportDesignerSupportsColumnsGroupingTotalsAndSchemes() throws Exception {
        fx(() -> {
            var stage = new Stage(StageStyle.UNDECORATED);
            try {
                var view = new ShowcaseView();
                stage.setScene(new Scene(view, 1440, 900));
                stage.show();
                var scene = stage.getScene();
                click(scene, "nav-reports");
                var dataset = (ComboBox<?>) scene.lookup("#report-select");
                assertEquals(25, dataset.getItems().size());
                click(scene, "report-run");
                var summary = (Label) scene.lookup("#report-summary");
                assertTrue(summary.getText().contains("共"), summary.getText());
                var total = (Label) scene.lookup("#report-total-value");
                var totalBefore = total.getText();
                assertTrue(totalBefore.contains("全表合计"), totalBefore);
                click(scene, "report-page-next");
                assertEquals(totalBefore, ((Label) scene.lookup("#report-total-value")).getText(),
                        "翻页不得改变全表合计");
                shot(scene, "integration/report-designer");
                ((javafx.scene.control.TextField) scene.lookup("#report-name")).setText("设计器方案");
                click(scene, "report-save");
                var restore = scene.getRoot().lookupAll("Button").stream()
                        .filter(item -> item.getId() != null && item.getId().startsWith("report-restore-"))
                        .findFirst().orElseThrow();
                assertNotNull(restore);
                shot(scene, "integration/report-schemes");
                click(scene, "nav-permissions");
                click(scene, "revoke-module");
                click(scene, "nav-reports");
                assertTrue(scene.getRoot().lookupAll(".state-title").stream()
                        .anyMatch(node -> ((Label) node).getText().contains("权限不足")));
                shot(scene, "integration/report-denied");
            } finally {
                stage.close();
            }
            return null;
        });
    }

    @Test void showcaseVisualMatrixCoversSizesThemesAndPages() throws Exception {
        fx(() -> {
            for (int[] dims : new int[][]{{1024, 640}, {1440, 900}, {1920, 1080}}) {
                var stage = new Stage(StageStyle.UNDECORATED);
                try {
                    var view = new ShowcaseView();
                    stage.setScene(new Scene(view, dims[0], dims[1]));
                    stage.show();
                    var scene = stage.getScene();
                    for (String nav : java.util.List.of("nav-dashboard", "nav-reports", "nav-decisions",
                            "nav-vouchers")) {
                        click(scene, nav);
                        assertFalse(scene.getRoot().lookupAll(".page-title").isEmpty(), nav);
                    }
                    if (dims[0] == 1440) {
                        click(scene, "nav-dashboard");
                        shot(scene, "r12/light-1440-dashboard");
                        click(scene, "nav-reports");
                        shot(scene, "r12/light-1440-reports");
                        click(scene, "showcase-theme");
                        assertTrue(view.getStyleClass().contains("kit-dark"));
                        shot(scene, "r12/dark-1440-reports");
                        var scale = (ComboBox<?>) scene.lookup("#showcase-scale");
                        scale.getSelectionModel().select(2);
                        scene.getRoot().applyCss();
                        scene.getRoot().layout();
                        assertTrue(view.getStyle().contains("19.5px"), view.getStyle());
                        shot(scene, "r12/dark-150-reports");
                    } else {
                        click(scene, "nav-reports");
                        var run = (Button) scene.lookup("#report-run");
                        assertNotNull(run);
                        assertTrue(run.isVisible() && !run.isDisabled());
                        var bounds = run.localToScene(run.getBoundsInLocal());
                        assertTrue(bounds.getWidth() > 0 && bounds.getHeight() > 0, "控件尺寸为 0");
                        assertTrue(bounds.getMinX() >= 0 && bounds.getMinY() >= 0
                                && bounds.getMaxX() <= scene.getWidth() && bounds.getMaxY() <= scene.getHeight(),
                                "关键控件越界：" + bounds);
                        click(scene, "nav-vouchers");
                        var export = (Button) scene.lookup("#voucher-export");
                        assertNotNull(export);
                        var exportBounds = export.localToScene(export.getBoundsInLocal());
                        assertTrue(exportBounds.getMaxX() <= scene.getWidth()
                                && exportBounds.getMaxY() <= scene.getHeight(), "导出按钮越界");
                        shot(scene, "r12/light-" + dims[0] + "-dashboard");
                    }
                    assertEquals(dims[0], scene.getWidth(), 1);
                    assertEquals(dims[1], scene.getHeight(), 1);
                } finally {
                    stage.close();
                }
            }
            return null;
        });
    }

    @Test void voucherPageMasksCostsAndRespectsExport() throws Exception {
        fx(() -> {
            var stage = new Stage(StageStyle.UNDECORATED);
            try {
                var view = new ShowcaseView();
                stage.setScene(new Scene(view, 1440, 900));
                stage.show();
                var scene = stage.getScene();
                click(scene, "nav-vouchers");
                assertNotNull(scene.lookup("#voucher-pager"));
                var values = scene.getRoot().lookupAll(".stat-value").stream()
                        .map(node -> ((Label) node).getText()).toList();
                assertTrue(values.contains("4 张"), values.toString());
                assertTrue(values.contains("可见"), values.toString());
                assertFalse(((Button) scene.lookup("#voucher-export")).isDisabled());
                shot(scene, "integration/vouchers");
                var identity = (ComboBox<String>) scene.lookup("#identity-select");
                identity.getSelectionModel().select("无成本权限");
                scene.getRoot().applyCss(); scene.getRoot().layout();
                click(scene, "nav-vouchers");
                var masked = scene.getRoot().lookupAll(".table-view").stream()
                        .flatMap(node -> ((javafx.scene.control.TableView<?>) node).getItems().stream())
                        .flatMap(row -> ((com.billing.uikit.Kit.Record) row).values().stream()).toList();
                assertTrue(masked.contains("—"), "无 COST 必须遮蔽金额");
                shot(scene, "integration/vouchers-masked");
                identity.getSelectionModel().select("无导出权限");
                scene.getRoot().applyCss(); scene.getRoot().layout();
                click(scene, "nav-vouchers");
                assertTrue(((Button) scene.lookup("#voucher-export")).isDisabled());
                shot(scene, "integration/vouchers-no-export");
            } finally {
                stage.close();
            }
            return null;
        });
    }

    @Test void permissionDemoDeniesAfterRevocation() throws Exception {
        fx(() -> {
            var stage = new Stage(StageStyle.UNDECORATED);
            try {
                var view = new ShowcaseView();
                stage.setScene(new Scene(view, 1280, 720));
                stage.show();
                var scene = stage.getScene();
                click(scene, "nav-permissions");
                click(scene, "permission-probe");
                var result = (Label) scene.lookup("#permission-result");
                assertTrue(result.getText().contains("成功"), result.getText());
                click(scene, "revoke-module");
                assertFalse(view.sessions().current().has(
                        com.billing.integration.contract.Contracts.Module.REPORTS));
                shot(scene, "integration/permissions");
                var identity = (ComboBox<String>) scene.lookup("#identity-select");
                identity.getSelectionModel().select("无成本权限");
                scene.getRoot().applyCss();
                scene.getRoot().layout();
                click(scene, "nav-decisions");
                var amounts = scene.getRoot().lookupAll(".kit-table").stream()
                        .map(node -> (javafx.scene.control.TableView<?>) node)
                        .flatMap(table -> table.getItems().stream())
                        .flatMap(row -> ((com.billing.uikit.Kit.Record) row).values().stream())
                        .toList();
                assertTrue(amounts.contains("—"), "无 COST 时金额应显示为 —");
                shot(scene, "integration/no-cost");
            } finally {
                stage.close();
            }
            return null;
        });
    }

    @Test void reportDesignerMultiSortConfigureSaveRestoreAndClear() throws Exception {
        fx(() -> {
            var stage = new Stage(StageStyle.UNDECORATED);
            try {
                var view = new ShowcaseView();
                stage.setScene(new Scene(view, 1440, 900));
                stage.show();
                var scene = stage.getScene();
                click(scene, "nav-reports");
                // 三级排序：金额降序 / 单号 / 仓库
                click(scene, "report-sort-add");
                click(scene, "report-sort-add");
                click(scene, "report-sort-add");
                var priorities = scene.getRoot().lookupAll("#report-sort-levels .field-caption")
                        .stream().map(node -> ((javafx.scene.control.Label) node).getText()).toList();
                assertTrue(priorities.contains("1｜") && priorities.contains("2｜")
                        && priorities.contains("3｜"), "必须可见排序优先级：" + priorities);
                ((ComboBox<String>) scene.lookup("#report-sort-field-0")).setValue("金额");
                ((ComboBox<String>) scene.lookup("#report-sort-dir-0")).setValue("降序");
                ((ComboBox<String>) scene.lookup("#report-sort-field-1")).setValue("单号");
                ((ComboBox<String>) scene.lookup("#report-sort-null-1")).setValue("空值在后");
                ((ComboBox<String>) scene.lookup("#report-sort-field-2")).setValue("仓库");
                // 调整优先级：单号上移到第一级
                click(scene, "report-sort-up-1");
                assertEquals("单号", ((ComboBox<String>) scene.lookup("#report-sort-field-0")).getValue(),
                        "上移必须改变优先级");
                assertEquals("降序", ((ComboBox<String>) scene.lookup("#report-sort-dir-1")).getValue(),
                        "方向配置必须跟随级别移动");
                assertEquals("空值在后", ((ComboBox<String>) scene.lookup("#report-sort-null-0")).getValue(),
                        "空值配置必须跟随级别移动");
                // 执行查询 + 翻页 + 汇总
                click(scene, "report-run");
                var summary = (Label) scene.lookup("#report-summary");
                assertTrue(summary.getText().contains("共"), summary.getText());
                var totalBefore = ((Label) scene.lookup("#report-total-value")).getText();
                click(scene, "report-page-next");
                assertEquals(totalBefore, ((Label) scene.lookup("#report-total-value")).getText(),
                        "翻页不得改变全表合计");
                shot(scene, "v46/report-multisort-designer");
                // 保存方案 → 恢复 → 排序配置完整还原
                ((javafx.scene.control.TextField) scene.lookup("#report-name")).setText("多字段排序方案");
                click(scene, "report-save");
                var restore = scene.getRoot().lookupAll("Button").stream()
                        .filter(item -> item.getId() != null && item.getId().startsWith("report-restore-"))
                        .findFirst().orElseThrow();
                ((Button) restore).fire();
                scene.getRoot().applyCss();
                scene.getRoot().layout();
                assertEquals("单号", ((ComboBox<String>) scene.lookup("#report-sort-field-0")).getValue(),
                        "恢复方案必须还原第一级排序");
                assertEquals("金额", ((ComboBox<String>) scene.lookup("#report-sort-field-1")).getValue(),
                        "恢复方案必须还原第二级排序");
                assertEquals("降序", ((ComboBox<String>) scene.lookup("#report-sort-dir-1")).getValue(),
                        "恢复方案必须还原方向");
                assertEquals("空值在后", ((ComboBox<String>) scene.lookup("#report-sort-null-0")).getValue(),
                        "恢复方案必须还原空值排序");
                shot(scene, "v46/report-multisort-restored");
                // 删除一级 + 恢复默认排序
                click(scene, "report-sort-remove-0");
                assertNull(scene.lookup("#report-sort-field-2"), "删除一级后编号必须前移");
                assertNotNull(scene.lookup("#report-sort-field-1"), "其余级仍保留");
                click(scene, "report-sort-clear");
                assertNull(scene.lookup("#report-sort-field-0"), "恢复默认后不得残留排序级");
                // 撤权后页面拒绝
                click(scene, "nav-permissions");
                click(scene, "revoke-module");
                click(scene, "nav-reports");
                assertTrue(scene.getRoot().lookupAll(".state-title").stream()
                        .anyMatch(node -> ((Label) node).getText().contains("权限不足")));
                shot(scene, "v46/report-multisort-denied");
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
