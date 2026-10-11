package com.billing.support;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.app.AppPaths;
import com.billing.app.AppVersion;
import com.billing.db.Database;
import com.billing.domain.Money;
import java.nio.file.Path;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 崩溃与断电测试（TEST_PLAN §7 的 T-Crash，对应 E-29 ~ E-31）。
 *
 * <p>做法：启动一个独立 JVM 执行 {@link CrashHarness}，它在写库过程中的指定时刻调用
 * {@code Runtime.halt()} 把自己杀掉；本测试随后重新打开数据库，断言数据
 * <b>要么全在、要么全不在</b>。
 *
 * <p>这是"原子性"唯一能被真正验证的方式：在同一个 JVM 里抛异常只能验证回滚代码，
 * 验证不了"进程突然消失"——而后者才是断电、任务管理器结束进程、蓝屏的真实形态。
 * WAL + {@code synchronous=FULL} 的承诺正是针对这种情况做的。
 *
 * <p>两个用例分别断言两种正确结果：提交前被杀 → 数据<b>消失</b>（由 SQLite 回滚）；
 * 提交后被杀 → 数据<b>完整存在</b>（已提交的不丢）。
 *
 * <h2>关于启动子进程</h2>
 * 子进程通过 {@link ProcessLauncher} 启动：它用"参数列表"而不是拼接命令行，
 * 不经 shell，因此不存在命令注入面（参数只有 Java 可执行文件路径、classpath、类名与数据目录，
 * 全部来自本机运行时而非外部输入）。
 */
class CrashTest {

    /**
     * 临时目录自己管理，不用 {@code @TempDir}。
     *
     * <p>原因很具体：被强杀的进程留下的内存映射句柄，Windows 释放得比进程退出略晚，
     * 于是 {@code @TempDir} 的自动清理会报"无法删除 billing.db-wal"，
     * 让一个<b>断言全部通过</b>的测试变成失败。测试自己的清理是"尽力而为"，
     * 平台的延迟释放不该被当成产品缺陷。
     */
    private Path temp;

    @BeforeEach
    void createTempDir() throws Exception {
        temp = java.nio.file.Files.createTempDirectory("billing-crash-");
    }

    @AfterEach
    void cleanup() {
        deleteBestEffort(temp);
    }

    @Test
    @DisplayName("T-Crash-01（E-29/E-30）：事务中途被强杀 → 账单与余额都不留痕迹")
    void killedMidTransactionLeavesNothing() throws Exception {
        AppPaths paths = TempDb.paths(temp);
        long cashBefore = cashBalance(paths);

        ProcessLauncher.Result result = ProcessLauncher.runHarnessProcess(temp, "midtransaction");

        assertEquals(9, result.exitCode(), "子进程应当是被强杀的（halt(9)）：" + result.output());
        // 重新打开数据库：这里才是真正被验证的东西
        assertEquals(0, txnCount(paths), "事务没提交，账单不该存在");
        assertEquals(cashBefore, cashBalance(paths), "事务没提交，余额也不该变");
    }

    @Test
    @DisplayName("T-Crash-02（E-29）：提交之后立刻被强杀 → 账单与余额都完整保留")
    void killedRightAfterCommitKeepsEverything() throws Exception {
        AppPaths paths = TempDb.paths(temp);
        long cashBefore = cashBalance(paths);

        ProcessLauncher.Result result = ProcessLauncher.runHarnessProcess(temp, "aftercommit");

        assertEquals(9, result.exitCode(), "子进程应当是被强杀的：" + result.output());
        assertEquals(1, txnCount(paths), "已提交的账单必须在重启后可见（WAL + synchronous=FULL）");
        assertEquals(cashBefore - Money.parse(CrashHarness.AMOUNT).toMinor(), cashBalance(paths),
                "余额必须与账单一致地变化——不存在「账单在、余额没改」的半条数据");
    }

    @Test
    @DisplayName("T-Crash-03：正常关闭作为基线（确认崩溃用例的差异确实来自强杀）")
    void normalRunIsTheBaseline() throws Exception {
        AppPaths paths = TempDb.paths(temp);
        long cashBefore = cashBalance(paths);

        ProcessLauncher.Result result = ProcessLauncher.runHarnessProcess(temp, "normal");

        assertEquals(0, result.exitCode(), result.output());
        assertTrue(result.output().contains("NORMAL-DONE"), result.output());
        assertEquals(1, txnCount(paths));
        assertEquals(cashBefore - Money.parse(CrashHarness.AMOUNT).toMinor(), cashBalance(paths));
    }

    /** 尽力删除临时目录：失败只记一笔（见 {@link #temp} 的说明），绝不因此让测试变红。 */
    private void deleteBestEffort(Path root) {
        try (var walk = java.nio.file.Files.walk(root)) {
            walk.sorted(java.util.Comparator.reverseOrder()).forEach(path -> {
                try {
                    java.nio.file.Files.deleteIfExists(path);
                } catch (java.io.IOException ignored) {
                    // 句柄尚未释放：留给操作系统的临时清理
                }
            });
        } catch (java.io.IOException ignored) {
            // 同上
        }
    }

    private long txnCount(AppPaths paths) {
        try (Database database = Database.open(paths, AppVersion.SCHEMA_VERSION,
                AppVersion.VERSION)) {
            return com.billing.db.DbStatistics.transactionCount(database.connections());
        }
    }

    private long cashBalance(AppPaths paths) {
        try (Database database = Database.open(paths, AppVersion.SCHEMA_VERSION,
                AppVersion.VERSION)) {
            com.billing.repository.AccountRepository accounts =
                    new com.billing.repository.AccountRepository(database.connections());
            return accounts.findByName("现金").orElseThrow().balanceMinor().toMinor();
        }
    }
}
