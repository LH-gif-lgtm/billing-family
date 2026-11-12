package com.billing.integration;

import static org.junit.jupiter.api.Assertions.*;

import com.billing.integration.showcase.IntegrationShell;
import com.billing.integration.synthetic.SyntheticAdapters;
import com.billing.integration.synthetic.SyntheticSessions;
import com.billing.integration.synthetic.SyntheticWorld;
import java.math.BigDecimal;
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

/** R13-03：在统一 Shell 中通过 Bridge/ReadPort 验证五条业务链路。 */
class R13ShellFlowsTest {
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

    private static void open(Scene scene, String page) {
        var button = (Button) scene.lookup("#shell-" + page);
        assertNotNull(button, page);
        button.fire();
        scene.getRoot().applyCss();
        scene.getRoot().layout();
    }

    private static String stat(Scene scene, String caption) {
        for (var node : scene.getRoot().lookupAll(".stat")) {
            var labels = node.lookupAll(".label").stream().map(item -> ((Label) item).getText()).toList();
            if (!labels.isEmpty() && labels.getFirst().equals(caption)) {
                return labels.size() > 1 ? labels.get(1) : "";
            }
        }
        return "";
    }

    private static int onHand(SyntheticWorld world) {
        return world.stock().stream().mapToInt(SyntheticWorld.Stock::onHand).sum();
    }

    private static BigDecimal openTotal(SyntheticWorld world, boolean receivable) {
        return world.openItems().stream().filter(item -> item.receivable() == receivable)
                .map(SyntheticWorld.OpenItem::remaining).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    @Test void fiveFlowsPropagateThroughShellData() throws Exception {
        fx(() -> {
            var stage = new Stage(StageStyle.UNDECORATED);
            try {
                var world = new SyntheticWorld();
                var sessions = new SyntheticSessions.Store();
                sessions.switchTo(SyntheticSessions.identities().getFirst());
                var adapters = new SyntheticAdapters(world, sessions);
                var shell = IntegrationShell.synthetic(sessions, adapters);
                stage.setScene(new Scene(shell, 1440, 900));
                stage.show();
                var scene = stage.getScene();
                open(scene, "dashboard");
                assertEquals(onHand(world) + " 件", stat(scene, "库存件数"));
                assertEquals(com.billing.uikit.Kit.money(openTotal(world, true)), stat(scene, "应收余额"));

                var purchase = world.orders().stream().filter(order -> order.purchase()
                        && order.status() == SyntheticWorld.Status.REVIEW).findFirst().orElseThrow();
                world.approve(purchase.id());
                world.receive(purchase.id(), 0, 8);
                open(scene, "dashboard");
                assertEquals(onHand(world) + " 件", stat(scene, "库存件数"), "采购入库应反映到 Shell 库存");

                var sales = world.orders().stream().filter(order -> !order.purchase()
                        && order.status() == SyntheticWorld.Status.REVIEW).findFirst().orElseThrow();
                world.approve(sales.id());
                world.ship(sales.id(), 0, 5);
                open(scene, "dashboard");
                assertEquals(com.billing.uikit.Kit.money(openTotal(world, true)), stat(scene, "应收余额"),
                        "销售出库应形成应收");
                open(scene, "vouchers");
                var voucherRows = scene.getRoot().lookupAll(".table-view").stream()
                        .flatMap(node -> ((javafx.scene.control.TableView<?>) node).getItems().stream())
                        .flatMap(row -> ((com.billing.uikit.Kit.Record) row).values().stream()).toList();
                assertTrue(voucherRows.contains("VCH-2026-002"));
                int debitIndex = voucherRows.indexOf("VCH-2026-002") + 4;
                assertEquals(voucherRows.get(debitIndex), voucherRows.get(debitIndex + 1), "凭证借贷必须平衡");

                int transitBefore = world.stock().stream().mapToInt(SyntheticWorld.Stock::inTransit).sum();
                int totalBeforeTransfer = onHand(world) + transitBefore;
                var transfer = world.transfer("SKU-01", 1, 2, 5);
                world.arrive(transfer.id(), 3);
                int transit = world.stock().stream().mapToInt(SyntheticWorld.Stock::inTransit).sum();
                assertEquals(totalBeforeTransfer, onHand(world) + transit, "调拨必须守恒（含在途）");
                open(scene, "dashboard");
                assertEquals(onHand(world) + " 件", stat(scene, "库存件数"), "在途不计入可用库存");
                open(scene, "decisions");
                assertTrue(scene.getRoot().lookupAll(".stat-value").stream()
                        .anyMatch(node -> ((Label) node).getText().contains("条")));

                var receivable = world.openItems().stream().filter(item -> item.receivable()
                        && item.remaining().compareTo(BigDecimal.valueOf(500)) >= 0).findFirst().orElseThrow();
                world.settle(receivable.id(), BigDecimal.valueOf(500));
                open(scene, "dashboard");
                assertEquals(com.billing.uikit.Kit.money(openTotal(world, true)), stat(scene, "应收余额"),
                        "核销后往来余额应同步");
                assertTrue(stat(scene, "应付余额").startsWith("¥"));
                shot(scene, "r13/shell-flows");

                sessions.revokeModule(com.billing.integration.contract.Contracts.Module.SETTLEMENT);
                open(scene, "vouchers");
                assertTrue(scene.getRoot().lookupAll(".state-title").stream()
                        .anyMatch(node -> ((Label) node).getText().contains("权限不足")), "撤权后必须立即拒绝");
                shot(scene, "r13/shell-revoked");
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
