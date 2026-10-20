package com.billing.support;

import com.billing.infra.Messages;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import javafx.application.Platform;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.stage.Screen;
import javafx.stage.Stage;
import javafx.stage.Window;

/**
 * 真实窗口截图用的启动外壳（阶段三验收工具，不属于产品代码）。
 *
 * <h2>它解决的是"截图截到别的窗口"这件事</h2>
 * 单纯启动 {@code com.billing.Launcher} 再让测试进程用 {@code Robot} 抓屏，有两个
 * 工程上的坑，二者都会让人得出错误的界面结论：
 *
 * <ol>
 *   <li><b>被别的窗口遮挡。</b>被后台进程启动的窗口在 Windows 上拿不到前台焦点，
 *       抓屏抓到的可能是编辑器或别的程序。这里由<b>应用自己</b>把每个窗口
 *       {@code setAlwaysOnTop(true)}，而不是去抢别人窗口的焦点。</li>
 *   <li><b>DPI 虚拟化。</b>系统缩放 150% 时，进程若不声明 DPI 感知，拿到的坐标是
 *       被操作系统缩过的，抓屏会得到"糊的整屏"而不是窗口的原始像素。因此本类与
 *       测试进程统一用 {@code -Dsun.java2d.uiScale=1} + {@code -Dprism.allowhidpi=false}
 *       把两侧都钉在 1:1 物理像素坐标系上。</li>
 * </ol>
 *
 * <h2>它与被测程序的关系</h2>
 * 它<b>不</b>替代 {@code Launcher}，也不改启动顺序：本类的 {@code main} 只是先起一个
 * 观测线程，然后把 {@code main} 原样交给 {@code Launcher.main}。被测的仍然是那条真正的
 * 启动链路（目录解析 → 日志 → 单实例锁 → 数据库 → 服务 → JavaFX → 登录框 → 主窗口）。
 *
 * <h2>观测线程做什么</h2>
 * 每 {@value #POLL_MILLIS} 毫秒在 FX 线程上做三件事：把所有窗口置顶、把主窗口调整到
 * 请求的尺寸、把当前窗口几何写进状态文件。状态文件是"登录是否成功"的可判定信号——
 * 主窗口（标题等于产品窗口标题）只有在登录通过并 {@code show()} 之后才存在。
 *
 * <h2>退出</h2>
 * 测试进程在结束抓取后创建 {@code <状态文件>.stop}，本类看到后调用 {@code Platform.exit()}
 * 正常退出。这样关闭走的是真实关闭路径（释放单实例锁、写收尾日志），而不是强杀。
 */
public final class CaptureLauncher {

    private static final String STATE_PROPERTY = "billing.capture.state";
    private static final String WIDTH_PROPERTY = "billing.capture.width";
    private static final String HEIGHT_PROPERTY = "billing.capture.height";
    private static final String DEADLINE_PROPERTY = "billing.capture.deadline.millis";
    private static final long POLL_MILLIS = 250;
    private static final long DEFAULT_DEADLINE_MILLIS = 240_000;

    private CaptureLauncher() {
    }

    public static void main(String[] args) {
        startObserver();
        com.billing.Launcher.main(args);
    }

    private static void startObserver() {
        Path stateFile = Path.of(System.getProperty(STATE_PROPERTY,
                "capture-state.properties")).toAbsolutePath();
        Path stopFile = stateFile.resolveSibling(stateFile.getFileName() + ".stop");
        double width = Double.parseDouble(System.getProperty(WIDTH_PROPERTY, "1440"));
        double height = Double.parseDouble(System.getProperty(HEIGHT_PROPERTY, "900"));

        Thread observer = new Thread(() -> {
            long deadlineMillis = Long.parseLong(System.getProperty(
                    DEADLINE_PROPERTY, String.valueOf(DEFAULT_DEADLINE_MILLIS)));
            long deadline = System.currentTimeMillis() + deadlineMillis;
            while (System.currentTimeMillis() < deadline) {
                if (Files.exists(stopFile)) {
                    Platform.runLater(Platform::exit);
                    return;
                }
                CountDownLatch once = new CountDownLatch(1);
                try {
                    Platform.runLater(() -> {
                        try {
                            observe(width, height, stateFile);
                        } catch (Throwable ignored) {
                            // 观测失败不该影响被测程序的运行
                        } finally {
                            once.countDown();
                        }
                    });
                } catch (IllegalStateException toolkitNotStartedYet) {
                    sleepQuietly();
                    continue;
                }
                try {
                    once.await(3, TimeUnit.SECONDS);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    return;
                }
                sleepQuietly();
            }
        }, "billing-capture-observer");
        observer.setDaemon(true);
        observer.start();
    }

    /** 在 FX 线程上执行一次观测（必须由调用方保证线程）。 */
    private static void observe(double targetWidth, double targetHeight, Path stateFile)
            throws IOException {
        for (Stage stage : stages()) {
            if (!stage.isAlwaysOnTop()) {
                stage.setAlwaysOnTop(true);
            }
        }

        Stage main = mainWindow();
        if (main != null) {
            if (Math.abs(main.getWidth() - targetWidth) > 1
                    || Math.abs(main.getHeight() - targetHeight) > 1) {
                main.setWidth(targetWidth);
                main.setHeight(targetHeight);
                // 固定位置：多次验收之间窗口位置一致，对照图才不会被"这次窗口在别处"干扰。
                // y 取 10 是为了让最高的对照尺寸（992 逻辑像素）在 150% 缩放下
                // 也不会被任务栏压住底部。
                main.setX(20);
                main.setY(10);
            }
        }

        // 只有"没有任何窗口持有焦点"时才主动前置：持续抢焦点会打断测试正在输入的按键
        if (Window.getWindows().stream().noneMatch(Window::isFocused)) {
            Stage front = main != null ? main : lastStage();
            if (front != null) {
                front.toFront();
                front.requestFocus();
            }
        }

        Properties state = new Properties();
        Screen primary = Screen.getPrimary();
        state.setProperty("screen.width", number(primary.getBounds().getWidth()));
        state.setProperty("screen.height", number(primary.getBounds().getHeight()));
        state.setProperty("ui.scale", String.valueOf(primary.getOutputScaleX()));
        state.setProperty("main.present", String.valueOf(main != null));
        if (main != null) {
            writeRect(state, "main.", main);
            Node root = main.getScene() == null ? null : main.getScene().getRoot();
            if (root != null && root.getScene() != null) {
                Bounds content = root.localToScreen(root.getBoundsInLocal());
                if (content != null) {
                    state.setProperty("content.x", number(content.getMinX()));
                    state.setProperty("content.y", number(content.getMinY()));
                    state.setProperty("content.width", number(content.getWidth()));
                    state.setProperty("content.height", number(content.getHeight()));
                }
            }
        }
        Window focused = Window.getWindows().stream()
                .filter(Window::isFocused).findFirst().orElse(null);
        if (focused != null) {
            writeRect(state, "focused.", focused);
            state.setProperty("focused.node", focusOwner(focused));
        }
        state.setProperty("window.count", String.valueOf(Window.getWindows().size()));

        writeAtomically(stateFile, state);
    }

    /**
     * 当前窗口里的焦点归属（{@code 类名#id}）。
     *
     * <p>自动化必须知道这件事：JavaFX 的对话框默认把焦点给按钮栏上的默认按钮，
     * <b>不是</b>给内容里的输入框。于是"按键有没有落到输入框"完全取决于焦点在谁身上——
     * 不知道焦点时，输入框是空的与"键没送到"这两种情况在截图上看着一模一样。
     */
    private static String focusOwner(Window window) {
        if (!(window instanceof Stage stage) || stage.getScene() == null) {
            return "none";
        }
        Node owner = stage.getScene().getFocusOwner();
        if (owner == null) {
            return "none";
        }
        String id = owner.getId();
        return owner.getClass().getSimpleName()
                + (id == null || id.isBlank() ? "" : "#" + id);
    }

    private static void writeRect(Properties state, String prefix, Window window) {
        state.setProperty(prefix + "x", number(window.getX()));
        state.setProperty(prefix + "y", number(window.getY()));
        state.setProperty(prefix + "width", number(window.getWidth()));
        state.setProperty(prefix + "height", number(window.getHeight()));
        state.setProperty(prefix + "title", String.valueOf(window instanceof Stage stage
                ? stage.getTitle() : ""));
    }

    /** 当前所有 Stage（登录对话框在 JavaFX 里也是 Stage）。 */
    private static List<Stage> stages() {
        List<Stage> stages = new java.util.ArrayList<>();
        for (Window window : List.copyOf(Window.getWindows())) {
            if (window instanceof Stage stage) {
                stages.add(stage);
            }
        }
        return stages;
    }

    private static Stage mainWindow() {
        for (Stage stage : stages()) {
            if (stage.isShowing() && Messages.App.WINDOW_TITLE.equals(stage.getTitle())) {
                return stage;
            }
        }
        return null;
    }

    private static Stage lastStage() {
        List<Stage> stages = stages();
        return stages.isEmpty() ? null : stages.get(stages.size() - 1);
    }

    private static void writeAtomically(Path target, Properties state) throws IOException {
        Path temp = target.resolveSibling(target.getFileName() + ".tmp");
        try (OutputStream out = Files.newOutputStream(temp)) {
            state.store(out, "Billing 阶段三真实窗口截图状态");
        }
        try {
            Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE);
        } catch (java.nio.file.AtomicMoveNotSupportedException fallback) {
            Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static String number(double value) {
        return String.valueOf(Math.round(value));
    }

    /** 状态文件是 UTF-8 中文注释，读取方必须按 UTF-8 解；这里保证写入也是 UTF-8。 */
    static final java.nio.charset.Charset STATE_CHARSET = StandardCharsets.UTF_8;

    private static void sleepQuietly() {
        try {
            Thread.sleep(POLL_MILLIS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }
}
