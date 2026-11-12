package com.billing.integration;

import static org.junit.jupiter.api.Assertions.*;

import com.billing.integration.showcase.IntegrationShell;
import com.billing.integration.synthetic.SyntheticAdapters;
import com.billing.integration.synthetic.SyntheticSessions;
import com.billing.integration.synthetic.SyntheticWorld;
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

/** R14-02/03：Shell 报表经 Gateway，身份/撤权后清除旧数据。 */
class R14ShellReportTest {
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

    @Test void reportPageUsesGatewayAndClearsDataAfterIdentityOrRevocation() throws Exception {
        fx(() -> {
            var stage = new Stage(StageStyle.UNDECORATED);
            try {
                var sessions = new SyntheticSessions.Store();
                sessions.switchTo(SyntheticSessions.identities().getFirst());
                var adapters = new SyntheticAdapters(new SyntheticWorld(), sessions);
                var shell = IntegrationShell.synthetic(sessions, adapters);
                stage.setScene(new Scene(shell, 1440, 900));
                stage.show();
                var scene = stage.getScene();
                click(scene, "shell-reports");
                assertNotNull(scene.lookup(".table-view"), "合成模式应有报表数据");
                var dataset = (ComboBox<String>) scene.lookup("#shell-report-dataset");
                assertEquals(25, dataset.getItems().size());
                assertFalse(((Button) scene.lookup("#shell-report-export")).isDisabled());

                sessions.switchTo(SyntheticSessions.identities().stream()
                        .filter(identity -> identity.displayName().equals("无成本权限"))
                        .findFirst().orElseThrow());
                click(scene, "shell-reports");
                dataset = (ComboBox<String>) scene.lookup("#shell-report-dataset");
                dataset.setValue("abc");
                scene.getRoot().applyCss();
                scene.getRoot().layout();
                assertTrue(scene.getRoot().lookupAll(".state-title").stream()
                        .anyMatch(node -> ((Label) node).getText().contains("权限不足")), "无 COST 必须拒绝成本报表");
                assertEquals(0, scene.getRoot().lookupAll(".table-view").size(), "拒绝后不得残留旧表格");

                sessions.switchTo(SyntheticSessions.identities().stream()
                        .filter(identity -> identity.displayName().equals("无导出权限"))
                        .findFirst().orElseThrow());
                click(scene, "shell-reports");
                assertTrue(((Button) scene.lookup("#shell-report-export")).isDisabled(), "无 EXPORT 必须禁用导出");

                sessions.switchTo(SyntheticSessions.identities().getFirst());
                sessions.revokeModule(com.billing.integration.contract.Contracts.Module.REPORTS);
                click(scene, "shell-reports");
                assertTrue(scene.getRoot().lookupAll(".state-title").stream()
                        .anyMatch(node -> ((Label) node).getText().contains("权限不足")), "撤权后必须拒绝");
                assertEquals(0, scene.getRoot().lookupAll(".table-view").size(), "撤权后不得残留旧数据");
                click(scene, "shell-dashboard");
                assertNotNull(scene.lookup(".stat-value"));
            } finally {
                stage.close();
            }
            return null;
        });
    }

    @Test void singleWarehouseReportNeverShowsOtherWarehouseRows() throws Exception {
        fx(() -> {
            var stage = new Stage(StageStyle.UNDECORATED);
            try {
                var sessions = new SyntheticSessions.Store();
                sessions.switchTo(SyntheticSessions.identities().stream()
                        .filter(identity -> identity.displayName().equals("无成本权限"))
                        .findFirst().orElseThrow());
                sessions.revokeWarehouse(2);
                var adapters = new SyntheticAdapters(new SyntheticWorld(), sessions);
                var shell = IntegrationShell.synthetic(sessions, adapters);
                stage.setScene(new Scene(shell, 1440, 900));
                stage.show();
                var scene = stage.getScene();
                click(scene, "shell-reports");
                var values = scene.getRoot().lookupAll(".table-view").stream()
                        .flatMap(node -> ((javafx.scene.control.TableView<?>) node).getItems().stream())
                        .flatMap(row -> ((com.billing.uikit.Kit.Record) row).values().stream()).toList();
                assertFalse(values.isEmpty());
                assertTrue(values.stream().noneMatch(value -> value.contains("B · 云桥分仓")),
                        "单仓不得看到另一仓");
            } finally {
                stage.close();
            }
            return null;
        });
    }
}
