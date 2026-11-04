package com.billing.support;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

/**
 * 启动"会被强杀的"子进程（崩溃测试用）。
 *
 * <p>单独一个类，是为了把"启动外部进程"这件事收在一处、并且写法明确：
 * <b>用参数列表而不是拼接命令行</b>（{@code ProcessBuilder} 的参数形式不经 shell，
 * 因此不存在命令注入面）。这里的参数全部来自本机运行时（Java 可执行文件路径、
 * 当前 classpath、子进程类名、测试临时目录与固定模式名），没有任何外部输入。
 *
 * <p>超时保护：子进程若没能按预期杀掉自己（例如 {@code halt} 之前的逻辑卡住），
 * 测试不能无限等——60 秒后强制销毁并明确报错，而不是挂住整个构建。
 */
final class ProcessLauncher {

    /** 子进程执行结果。 */
    record Result(int exitCode, String output) {
    }

    private ProcessLauncher() {
    }

    /**
     * 执行 {@link CrashHarness}。
     *
     * @param dataDir 测试的数据目录（子进程在这里建库并写入）
     * @param mode    {@code midtransaction} / {@code aftercommit} / {@code normal}
     */
    static Result runHarnessProcess(Path dataDir, String mode) throws IOException {
        String javaExecutable = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        String classpath = System.getProperty("java.class.path");
        String harnessClass = CrashHarness.class.getName();

        ProcessBuilder builder = new ProcessBuilder();
        builder.redirectErrorStream(true);
        // 依次是：Java 可执行文件、classpath、主类、数据目录、模式。
        // 每一项都是独立参数（不拼成一条命令行），因此不会被 shell 解析。
        // 崩溃测试子进程也必须把日志写进临时目录；否则 Logback 默认会写项目根 logs/。
        builder.command(javaExecutable,
                "-Dbilling.logs.dir=" + dataDir.toAbsolutePath().resolve("logs"),
                "-cp", classpath, harnessClass, dataDir.toString(), mode);
        Process process = builder.start();

        String output = drainOutput(process);
        boolean finished;
        try {
            finished = process.waitFor(60, TimeUnit.SECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            process.destroyForcibly();
            throw new IOException("等待崩溃测试子进程时被中断", interrupted);
        }
        if (!finished) {
            process.destroyForcibly();
            throw new IOException("崩溃测试子进程超时未结束（60 秒）：" + output);
        }
        return new Result(process.exitValue(), output);
    }

    /** 先把输出读干净再等退出：管道满了会让子进程阻塞在写日志上。 */
    private static String drainOutput(Process process) throws IOException {
        try (var input = process.getInputStream()) {
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
