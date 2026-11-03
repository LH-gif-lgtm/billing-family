package com.billing.support;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * 真实启动一次程序（阶段门里的"启动验证"，V2 起自动化）。
 *
 * <h2>它验证的是别的手段验证不了的东西</h2>
 * 页面能被加载、布局能收敛，都不等于"程序能跑起来"：日志初始化顺序、单实例锁、
 * 数据库迁移、备份、界面装配——这条链路只有真的启动一次才知道通不通。
 * V1 的每个阶段都是手工做的这一步，因此每次都要有人在旁边守着；
 * 自动化之后，"启动 → 显示主窗口 → 干净退出"变成一条会在每次构建里被跑到的断言。
 *
 * <h2>为什么用子进程</h2>
 * 主程序会调用 {@code Application.launch} 并在退出时 {@code Platform.exit}，
 * 这在同一个 JVM 里没法重复做（JavaFX 工具箱只启动一次、退出即终结）。
 * 子进程还顺带保证了"测试进程的内存状态"与"程序的干净启动"互不干扰。
 *
 * <h2>沙箱</h2>
 * 子进程用 {@code -Duser.dir=<临时目录>} 启动，并把 {@code LOCALAPPDATA} 指向当前用户
 * {@code %LOCALAPPDATA%} 下的唯一测试根（不能放 {@code %TEMP%}：本机 TEMP 可能带有
 * 其他标准用户的 Modify ACL，安全守卫会正确拒绝）。程序数据只落在该测试根内，
 * <b>绝不触碰真实用户的 {@code %LOCALAPPDATA%\Billing}</b>。
 */
class AppLaunchTest {

    /** 窗口显示多久后自动退出：够走完一次完整的启动与装配，又不至于让测试变慢。 */
    private static final int SMOKE_SECONDS = 4;

    @TempDir
    Path temp;

    @Test
    @DisplayName("程序能真实启动：显示主窗口 → 自动退出 → 退出码 0、error.log 为空")
    void applicationStartsShowsWindowAndExitsCleanly() throws Exception {
        Path home = Files.createDirectories(temp.resolve("home"));
        Path localAppData = privateTestLocalAppData("launch");
        Result result = launchApp(home, localAppData);

        assertTrue(result.output().contains("主窗口已显示"),
                "程序应当真的把主窗口显示出来；实际输出：\n" + result.output());
        assertEquals(0, result.exitCode(),
                "程序应当干净退出（退出码 0），实际 " + result.exitCode() + "：\n" + result.output());

        // 数据落在测试用户根内（同时也证明目录解析没有跑到程序目录或真实账本）
        Path userRoot = localAppData.resolve("Billing");
        Path dataDir = userRoot.resolve("data");
        assertTrue(Files.isRegularFile(dataDir.resolve("billing.db")),
                "启动后应当建好数据库：" + dataDir.resolve("billing.db"));
        assertFalse(Files.exists(home.resolve("data").resolve("billing.db")),
                "程序目录下不应再出现数据库：" + home.resolve("data"));

        // 阶段门里的硬指标：error.log 必须是 0 字节
        Path errorLog = userRoot.resolve("logs").resolve("error.log");
        assertTrue(Files.exists(errorLog), "应当生成 error.log（哪怕为空）");
        assertEquals(0, Files.size(errorLog),
                "启动过程中不该有任何 ERROR 级日志，实际内容：\n"
                        + Files.readString(errorLog, StandardCharsets.UTF_8));

        // 正常关闭的痕迹：日志末尾应当有收尾记录，而不是"日志戛然而止"
        String log = Files.readString(userRoot.resolve("logs").resolve("application.log"),
                StandardCharsets.UTF_8);
        assertTrue(log.contains("已关闭"), "关闭时应当记录收尾日志；日志末尾：\n" + tail(log));
    }

    @Test
    @DisplayName("启动失败时不会留下半截状态：第二次启动能正常起来（单实例锁已释放）")
    void secondLaunchSucceedsAfterCleanExit() throws Exception {
        Path home = Files.createDirectories(temp.resolve("home2"));
        Path localAppData = privateTestLocalAppData("relaunch");

        assertEquals(0, launchApp(home, localAppData).exitCode(), "第一次启动应当正常退出");
        Result second = launchApp(home, localAppData);
        assertEquals(0, second.exitCode(),
                "第二次启动也应当正常（说明单实例锁在退出时被释放了）：\n" + second.output());
        assertTrue(second.output().contains("主窗口已显示"), second.output());
    }

    // ==================================================================

    private record Result(int exitCode, String output) {
    }

    /**
     * 在当前用户真实的 LocalAppData 下创建唯一测试根。
     *
     * <p>为什么不放在 {@code @TempDir}：本机 TEMP 可能被安全工具/沙箱授予其他标准用户
     * Modify，生产守卫会（正确地）拒绝；测试不能为了“跑通”而放宽安全基线。
     */
    private static Path privateTestLocalAppData(String label) throws IOException {
        Path base = Path.of(System.getenv("LOCALAPPDATA"))
                .resolve("Billing-Acceptance-Tests")
                .resolve(label + "-" + java.util.UUID.randomUUID());
        return Files.createDirectories(base);
    }

    /** 启动一次主程序并等它自己退出（超时则强杀并报错）。 */
    private Result launchApp(Path home, Path localAppData) throws IOException, InterruptedException {
        String javaExecutable = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        ProcessBuilder builder = new ProcessBuilder();
        builder.redirectErrorStream(true);
        builder.environment().put("LOCALAPPDATA", localAppData.toAbsolutePath().toString());
        // 参数逐项给出，不拼命令行：这里的每一项都来自运行时与固定常量，没有外部输入
        builder.command(List.of(javaExecutable,
                "-Duser.dir=" + home.toAbsolutePath(),
                "-Dbilling.smoke.exitAfterSeconds=" + SMOKE_SECONDS,
                "-cp", System.getProperty("java.class.path"),
                "com.billing.Launcher"));
        Process process = builder.start();

        String output;
        try (var input = process.getInputStream()) {
            output = new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
        if (!process.waitFor(90, TimeUnit.SECONDS)) {
            process.destroyForcibly();
            throw new AssertionError("程序启动后没有按预期自动退出（90 秒超时）——"
                    + "这种情况通常意味着界面线程卡住了。输出：\n" + output);
        }
        return new Result(process.exitValue(), output);
    }

    private static String tail(String text) {
        String[] lines = text.split("\n");
        int from = Math.max(0, lines.length - 12);
        return String.join("\n", List.of(lines).subList(from, lines.length));
    }
}
