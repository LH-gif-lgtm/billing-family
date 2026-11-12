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
import javafx.scene.control.Label;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** R13-02 统一 Shell：默认拒绝、合成模式导航、撤权拒绝。 */
class IntegrationShellTest {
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
        var node = scene.lookup("#" + id);
        assertNotNull(node, id);
        ((Button) node).fire();
        scene.getRoot().applyCss();
        scene.getRoot().layout();
    }

    @Test void productionShellDeniesEveryPage() throws Exception {
        fx(() -> {
            var stage = new Stage(StageStyle.UNDECORATED);
            try {
                var shell = IntegrationShell.productionUnconfigured();
                stage.setScene(new Scene(shell, 1280, 720));
                stage.show();
                var scene = stage.getScene();
                for (String page : java.util.List.of("dashboard", "reports", "decisions", "vouchers", "funds")) {
                    click(scene, "shell-" + page);
                    assertTrue(scene.getRoot().lookupAll(".state-title").stream()
                            .anyMatch(node -> ((Label) node).getText().contains("权限不足")), page);
                }
            } finally {
                stage.close();
            }
            return null;
        });
    }

    @Test void syntheticShellNavigatesAndDeniesAfterRevocation() throws Exception {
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
                assertNotNull(scene.lookup(".kit-table"));
                click(scene, "shell-vouchers");
                var values = scene.getRoot().lookupAll(".table-view").stream()
                        .flatMap(node -> ((javafx.scene.control.TableView<?>) node).getItems().stream())
                        .flatMap(row -> ((com.billing.uikit.Kit.Record) row).values().stream()).toList();
                assertTrue(values.contains("VCH-2026-001"), values.toString());
                sessions.revokeModule(com.billing.integration.contract.Contracts.Module.SETTLEMENT);
                click(scene, "shell-vouchers");
                assertTrue(scene.getRoot().lookupAll(".state-title").stream()
                        .anyMatch(node -> ((Label) node).getText().contains("权限不足")));
                click(scene, "shell-dashboard");
                assertNotNull(scene.lookup(".stat-value"));
            } finally {
                stage.close();
            }
            return null;
        });
    }
}
