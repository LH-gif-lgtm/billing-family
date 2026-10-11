package com.billing.ui.shell;

import com.billing.app.AppPaths;
import com.billing.infra.Messages;
import com.billing.infra.OsIntegration;
import javafx.scene.control.Alert;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.stage.Window;

/**
 * 启动提示：数据目录回退（G-39）与环境风险（G-38）。
 *
 * <p><b>为什么必须是阻断式对话框而不是 Toast</b>：数据目录一旦回退，用户下次在自己以为的位置
 * 找不到账本文件，会认为"数据丢了"。这是必须让用户明确知晓的信息，不能一闪而过。
 *
 * <p>环境风险（云同步目录、磁盘空间不足）用同样的方式呈现一次，之后由状态栏长期显示数据位置兜底。
 */
final class StartupNotices {

    private static final ButtonType VIEW_LOCATION =
            new ButtonType(Messages.Action.OPEN_DATA_DIR, ButtonBar.ButtonData.LEFT);
    private static final ButtonType CHANGE_LOCATION =
            new ButtonType(Messages.Action.CHANGE_DATA_DIR, ButtonBar.ButtonData.LEFT);

    private StartupNotices() {
    }

    static void showIfNeeded(Window owner, AppPaths paths) {
        // 自动冒烟运行时把提示写进日志而不是弹出来：对话框会 showAndWait 等一次点击，
        // 而"无人值守启动"里没有人可点——那会让整个冒烟验证卡死在第一个提示上。
        // 提示内容一字不少地进日志，因此"提示逻辑有没有跑对"仍然可被核对。
        if (SmokeMode.enabled()) {
            logNotices(paths);
            return;
        }        if (paths.fallbackUsed()) {
            showFallbackNotice(owner, paths);
        }
        if (!paths.warnings().isEmpty()) {
            showEnvironmentWarnings(owner, paths);
        }
        showCollectedNotices(owner);
    }

    /** 冒烟模式下把本该弹出的提示逐条写日志（含未弹窗的回归提示与环境风险）。 */
    private static void logNotices(AppPaths paths) {
        org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(StartupNotices.class);
        if (paths.fallbackUsed()) {
            log.info("[启动提示·未弹窗] 数据目录已回退：{}", paths.dataDir().toAbsolutePath());
        }
        for (String warning : paths.warnings()) {
            log.info("[启动提示·未弹窗] 环境提示：{}", warning);
        }
        for (String message : com.billing.app.StartupMessages.drain()) {
            log.info("[启动提示·未弹窗] {}", message);
        }
    }

    /**
     * 展示启动阶段收集到的提示：一条一个对话框，不合并。
     *
     * <p>合并成一长条会让人只扫一眼；而这几种提示（备份结果 / 时间异常 / 恢复残留）
     * 的处置方式完全不同，各自独立才有人真的去读。
     */
    private static void showCollectedNotices(Window owner) {
        for (String message : com.billing.app.StartupMessages.drain()) {
            Alert alert = new Alert(Alert.AlertType.INFORMATION);
            initOwner(alert, owner);
            alert.setTitle("数据安全提示");
            alert.setHeaderText(null);
            javafx.scene.control.Label body = new javafx.scene.control.Label(message);
            body.setWrapText(true);
            body.setMaxWidth(560);
            alert.getDialogPane().setContent(body);
            alert.getDialogPane().setMinWidth(560);
            alert.showAndWait();
        }
    }

    private static void showFallbackNotice(Window owner, AppPaths paths) {
        Alert alert = new Alert(Alert.AlertType.WARNING);
        initOwner(alert, owner);
        alert.setTitle(Messages.FallbackNotice.TITLE);
        alert.setHeaderText(Messages.FallbackNotice.HEADER);
        alert.setContentText(String.format(Messages.FallbackNotice.BODY_TEMPLATE,
                paths.dataDir().toAbsolutePath()));
        alert.getButtonTypes().setAll(VIEW_LOCATION, CHANGE_LOCATION, new ButtonType(
                Messages.Action.OK, ButtonBar.ButtonData.CANCEL_CLOSE));

        alert.showAndWait().ifPresent(button -> {
            if (button == VIEW_LOCATION) {
                openOrReport(alert, paths.dataDir());
            } else if (button == CHANGE_LOCATION) {
                openOrReport(alert, paths.configDir());
            }
        });
    }

    private static void showEnvironmentWarnings(Window owner, AppPaths paths) {
        Alert alert = new Alert(Alert.AlertType.WARNING);
        initOwner(alert, owner);
        alert.setTitle(Messages.EnvironmentWarning.TITLE);
        alert.setHeaderText(null);
        alert.setContentText(String.join(System.lineSeparator() + System.lineSeparator(),
                paths.warnings()));
        alert.getButtonTypes().setAll(VIEW_LOCATION, new ButtonType(
                Messages.Action.OK, ButtonBar.ButtonData.CANCEL_CLOSE));
        alert.showAndWait().ifPresent(button -> {
            if (button == VIEW_LOCATION) {
                openOrReport(alert, paths.dataDir());
            }
        });
    }

    private static void initOwner(Alert alert, Window owner) {
        if (owner != null) {
            alert.initOwner(owner);
        }
        alert.setResizable(true);
        alert.getDialogPane().setMinWidth(520);
    }

    /** 打开目录；系统不支持时退化为把路径明确告知用户（不让用户找不到东西）。 */
    private static void openOrReport(Alert owner, java.nio.file.Path dir) {
        if (OsIntegration.openDirectory(dir)) {
            return;
        }
        Alert info = new Alert(Alert.AlertType.INFORMATION);
        initOwner(info, owner.getOwner());
        info.setTitle(Messages.EnvironmentWarning.TITLE);
        info.setHeaderText("请手动打开以下位置");
        info.setContentText(dir.toAbsolutePath().toString());
        info.showAndWait();
    }
}
