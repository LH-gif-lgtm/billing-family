package com.billing;

import com.billing.app.AppContext;
import com.billing.app.AppPaths;
import com.billing.app.AppVersion;
import com.billing.app.StartupState;
import com.billing.infra.Messages;
import com.billing.ui.shell.ShellController;
import java.io.IOException;
import java.net.URL;
import java.util.Objects;
import java.util.Optional;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.stage.Stage;
import org.slf4j.Logger;
import com.billing.ui.shell.ThemeManager;
import org.slf4j.LoggerFactory;

/**
 * JavaFX 应用：窗口装配与生命周期。
 *
 * <p>本类只做界面装配与环境提示，不含业务逻辑（docs/DESIGN.md §49）。
 */
public class BillingApplication extends Application {

    private static final String SHELL_FXML = "/fxml/shell.fxml";
    private static final String THEME_DEFAULT = "/css/theme-light.css";
    private static final String BASE_STYLE = "/css/base.css";

    private static final double WINDOW_WIDTH = 1440;
    private static final double WINDOW_HEIGHT = 900;
    private static final double WINDOW_MIN_WIDTH = 980;
    private static final double WINDOW_MIN_HEIGHT = 620;

    /**
     * 冒烟测试开关：{@code -Dbilling.smoke.exitAfterSeconds=N} 时，窗口显示 N 秒后自动正常退出。
     *
     * <p>用途是让"启动 → 显示主窗口 → 干净关闭（含释放单实例锁）"这条链路可以在每次阶段门
     * 被自动验证，而不是依赖人工关窗口。不设置该属性时行为完全不受影响。
     */
    private static final String SMOKE_EXIT_PROPERTY = com.billing.ui.shell.SmokeMode.EXIT_PROPERTY;

    /** 冒烟模式下的失败退出码：与 0（正常）和 143（被杀）区分开，便于自动判断失败原因。 */
    private static final int EXIT_STARTUP_FAILED = 3;
    private static final int EXIT_DATABASE_ERROR = 4;

    private Logger log;

    @Override
    public void init() {
        log = LoggerFactory.getLogger(BillingApplication.class);
    }

    @Override
    public void start(Stage stage) {
        AppContext context = AppContext.current();
        if (context.startupState() == StartupState.ALREADY_RUNNING) {
            showAlreadyRunning();
            return;
        }
        if (context.startupState() == StartupState.DATABASE_ERROR) {
            showDatabaseError(context.startupError());
            return;
        }
        try {
            if (!com.billing.ui.shell.SmokeMode.enabled()) {
                Optional<com.billing.security.AccessContext> login =
                        com.billing.ui.security.MemberLoginDialog.show(stage);
                if (login.isEmpty()) {
                    Platform.exit();
                    return;
                }
                context.services().securitySession().switchTo(login.get());
            }
            FXMLLoader loader = new FXMLLoader(Objects.requireNonNull(
                    getClass().getResource(SHELL_FXML), "缺少界面文件: " + SHELL_FXML));
            Parent root = loader.load();
            ShellController shell = loader.getController();

            Scene scene = new Scene(root, WINDOW_WIDTH, WINDOW_HEIGHT);
            scene.getStylesheets().addAll(
                    resource(THEME_DEFAULT),
                    resource(BASE_STYLE));
            installShortcuts(scene, shell);
            installThemeSwitching(scene);
            com.billing.ui.shell.ThemeManager.applyFromSettings();

            stage.setScene(scene);
            stage.setTitle(Messages.App.WINDOW_TITLE);
            stage.setMinWidth(WINDOW_MIN_WIDTH);
            stage.setMinHeight(WINDOW_MIN_HEIGHT);
            stage.show();
            if (com.billing.ui.shell.SmokeMode.enabled()) {
                // 无人值守冒烟运行只验证启动/关闭链路。若真实鼠标恰好点在窗口上，
                // 会打开需要点击的错误对话框并撞上 JavaFX 的退出竞态；冒烟窗口不接收输入。
                root.setMouseTransparent(true);
            }

            log.info("主窗口已显示（{} x {}）", (int) WINDOW_WIDTH, (int) WINDOW_HEIGHT);

            // 数据目录回退与环境风险必须在窗口出现后立即告知用户（G-38 / G-39）
            shell.showStartupNotices();

            // 验收钩子：冒烟模式下可指定打开某个导航页，用于对发行 ZIP 做真实页面加载验证。
            if (com.billing.ui.shell.SmokeMode.enabled()) {
                String smokeNav = System.getProperty("billing.smoke.nav");
                if (smokeNav != null && !smokeNav.isBlank()) {
                    try {
                        shell.selectForSmoke(smokeNav.strip());
                        log.info("冒烟导航已打开：{}", smokeNav.strip());
                    } catch (RuntimeException failure) {
                        log.warn("冒烟导航打开失败：{}", failure.toString());
                    }
                }
            }

            scheduleSmokeExitIfRequested();
        } catch (IOException | RuntimeException e) {
            log.error("加载主界面失败，程序将退出", e);
            showStartupFailure(e);
        }
    }

    /**
     * 安装快捷键（G-47，V2 扩充）。
     *
     * <p>V1 只装了 {@code Ctrl+N}：「记一笔」是记账软件里最高频的动作，键盘用户不该为了它去点鼠标。
     * V2 增加 {@code Ctrl+K} 命令面板——十二个菜单项之后，"去某个页面"同样不该靠眼睛找。
     *
     * <p><b>刻意不装 {@code Ctrl+F}</b>：那个组合在文本输入框里是"查找"的通用语义，
     * 抢走它会让用户在搜索框里按 Ctrl+F 时被弹到别处。谁按 Ctrl+F，谁就可以自己按，
     * 但不该由记账软件替他决定。其它键位同理——不抢系统与输入法的习惯。
     */
    private void installShortcuts(Scene scene, ShellController shell) {
        scene.getAccelerators().put(
                new javafx.scene.input.KeyCodeCombination(javafx.scene.input.KeyCode.N,
                        javafx.scene.input.KeyCombination.CONTROL_DOWN),
                shell::newTxnShortcut);
        scene.getAccelerators().put(
                new javafx.scene.input.KeyCodeCombination(javafx.scene.input.KeyCode.K,
                        javafx.scene.input.KeyCombination.CONTROL_DOWN),
                () -> com.billing.ui.shell.CommandPalette.show(scene.getWindow()));
        log.info("快捷键已装配：Ctrl+N 记一笔、Ctrl+K 命令面板");
    }

    /**
     * 装配主题与字号切换（P-21 设置页）。
     *
     * <p>实现方式很直接：换主题就是替换样式表列表里的第 0 个文件（base.css 始终在最后，
     * 它只含布局与语义色引用，与主题无关）；改字号就是在根节点上覆盖 {@code -fx-font-size}——
     * base.css 里所有字号都是 em，因此整界面等比缩放，不会出现"字大了但行高没变"的半吊子效果。
     */
    private void installThemeSwitching(Scene scene) {
        ThemeManager.install(
                themeId -> {
                    String stylesheet = resource(ThemeManager.stylesheetOf(themeId));
                    if (scene.getStylesheets().isEmpty()) {
                        scene.getStylesheets().addAll(resource(BASE_STYLE), stylesheet);
                    } else {
                        scene.getStylesheets().set(0, stylesheet);
                    }
                    log.info("主题已切换为：{}", ThemeManager.labelOf(themeId));
                },
                scale -> {
                    double size = ThemeManager.BASE_FONT_SIZE * scale;
                    scene.getRoot().setStyle(String.format("-fx-font-size: %.1fpx;", size));
                    ThemeManager.updateFontScaleStyleClass(scene.getRoot(), scale);
                    log.info("字号已调整为 {}（实际基准 {}px）", ThemeManager.scaleLabel(scale),
                            String.format(java.util.Locale.ROOT, "%.1f", size));
                });
    }

    /** 冒烟测试用：按系统属性在若干秒后触发一次正常退出（等同于用户关闭窗口）。 */
    private void scheduleSmokeExitIfRequested() {
        String raw = System.getProperty(SMOKE_EXIT_PROPERTY);
        if (raw == null || raw.isBlank()) {
            return;
        }
        try {
            int seconds = Integer.parseInt(raw.strip());
            if (seconds <= 0) {
                return;
            }
            log.info("冒烟测试模式：{} 秒后自动退出", seconds);
            javafx.animation.PauseTransition delay =
                    new javafx.animation.PauseTransition(javafx.util.Duration.seconds(seconds));
            delay.setOnFinished(e -> Platform.exit());
            delay.play();
        } catch (NumberFormatException e) {
            log.warn("{} 的值无法解析为秒数，已忽略：{}", SMOKE_EXIT_PROPERTY, raw);
        }
    }

    @Override
    public void stop() {
        AppContext context = AppContext.current();
        if (context.hasDatabase()) {
            context.database().close();
        }
        if (context.startupState() == StartupState.NORMAL && context.instanceLock() != null) {
            context.instanceLock().close();
        }
        if (log != null) {
            log.info("{} 已关闭", AppVersion.APP_NAME);
            log.info("==========================================");
        }
    }

    /**
     * 冒烟模式下遇到阻断式错误时直接退出，不弹对话框。
     *
     * <p>理由和 {@code StartupNotices} 里那条一样：无人值守运行时没有人能点"确定"，
     * {@code showAndWait} 会把验证变成一次超时，而超时的现象与"界面卡死"无法区分——
     * 排查方向会被带偏。退出码区分失败类型，日志里有完整堆栈。
     *
     * @return true 表示已按冒烟模式退出，调用方应当直接返回
     */
    private boolean exitImmediatelyInSmokeMode(int exitCode) {
        if (!com.billing.ui.shell.SmokeMode.enabled()) {
            return false;
        }
        log.error("冒烟模式：不弹提示框，直接以退出码 {} 结束（原因见上方日志）", exitCode);
        Platform.exit();
        Runtime.getRuntime().halt(exitCode);
        return true;
    }

    private String resource(String path) {
        URL url = getClass().getResource(path);
        if (url == null) {
            throw new IllegalStateException("缺少样式资源: " + path);
        }
        return url.toExternalForm();
    }

    private void showAlreadyRunning() {
        log.warn("已有实例在运行，本次启动退出");
        Alert alert = new Alert(Alert.AlertType.INFORMATION);
        alert.setTitle(Messages.Startup.ALREADY_RUNNING_TITLE);
        alert.setHeaderText(Messages.Startup.ALREADY_RUNNING_TITLE);
        alert.setContentText(Messages.Startup.ALREADY_RUNNING_BODY);
        com.billing.ui.shell.ThemeManager.applyDialogSize(alert.getDialogPane(), 680, 260);
        alert.setOnHidden(e -> {
            Platform.exit();
            // Platform.exit 只停止 FX 线程；启动器以隐藏窗口预启动的实例里，
            // 非守护线程会让 JVM 挂住——残留的无窗口进程会一直持有"让用户无法再启动"的
            // 单实例锁。显式退出确保进程一定结束（本路径未打开任何账本资源）。
            System.exit(0);
        });
        alert.showAndWait();
        Platform.exit();
        System.exit(0);
    }

    private void showStartupFailure(Exception e) {
        log.error("加载主界面失败，程序将退出", e);
        if (exitImmediatelyInSmokeMode(EXIT_STARTUP_FAILED)) {
            return;
        }
        Alert alert = new Alert(Alert.AlertType.ERROR);
        alert.setTitle(Messages.Startup.FAILED_TITLE);
        alert.setHeaderText(Messages.Startup.FAILED_TITLE);
        alert.setContentText(String.format(Messages.Startup.FAILED_BODY_TEMPLATE,
                e.getClass().getSimpleName() + ": " + e.getMessage(),
                AppContext.current().paths().logDir()));
        alert.setOnHidden(ev -> Platform.exit());
        com.billing.ui.shell.ThemeManager.applyDialogSize(alert.getDialogPane(), 720, 320);
        alert.showAndWait();
        Platform.exit();
    }

    /**
     * 数据库不可用时的阻断式提示（G-36）。
     *
     * <p>刻意给的是"该做什么"而不是异常堆栈：用户此刻最需要的是知道数据还在、以及下一步该做什么，
     * 而不是一行 {@code SQLITE_ERROR}。技术细节已经写入 error.log，错误编号可回溯。
     */
    private void showDatabaseError(Throwable failure) {
        AppPaths paths = AppContext.current().paths();
        String reason = failure == null ? "未知原因"
                : failure.getMessage() == null ? failure.getClass().getSimpleName()
                : failure.getMessage();
        log.error("数据库不可用，已阻断启动：{}", reason);

        if (exitImmediatelyInSmokeMode(EXIT_DATABASE_ERROR)) {
            return;
        }
        Alert alert = new Alert(Alert.AlertType.ERROR);
        alert.setTitle(Messages.Startup.DB_ERROR_TITLE);
        alert.setHeaderText(Messages.Startup.DB_ERROR_HEADER);
        alert.setContentText(String.format(Messages.Startup.DB_ERROR_BODY_TEMPLATE,
                reason, paths.dataDir(), paths.logDir()));
        alert.setResizable(true);
        com.billing.ui.shell.ThemeManager.applyDialogSize(alert.getDialogPane(), 720, 320);
        alert.setOnHidden(e -> Platform.exit());
        alert.showAndWait();
        Platform.exit();
    }
}
