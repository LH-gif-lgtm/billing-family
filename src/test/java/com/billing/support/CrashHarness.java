package com.billing.support;

import com.billing.app.AppPaths;
import com.billing.app.AppServices;
import com.billing.app.AppVersion;
import com.billing.db.Database;
import com.billing.domain.Money;
import com.billing.service.TransactionCommand;
import java.nio.file.Path;

/**
 * 崩溃测试用的子进程程序（TEST_PLAN §7 的 T-Crash 系列）。
 *
 * <p>为什么必须是<b>独立进程</b>：{@code Runtime.halt()} 会立刻终止 JVM，不做任何清理。
 * 在主测试进程里调用它，整个测试跑就挂了；而且"断电"这件事的语义只有真的杀掉进程才能复现。
 *
 * <p>本类刻意不依赖 JUnit、不依赖日志系统：它要能在最"裸"的状态下跑起来，
 * 因为它的任务恰恰是在任意时刻把自己杀掉。
 *
 * <h2>用法</h2>
 * <pre>java -cp &lt;classpath&gt; com.billing.support.CrashHarness &lt;数据目录&gt; &lt;模式&gt;</pre>
 * 模式：
 * <ul>
 *   <li>{@code midtransaction}——在事务中途（已写账单与余额、尚未提交）强杀；</li>
 *   <li>{@code aftercommit}——提交之后立刻强杀（验证"已提交的数据不丢"）；</li>
 *   <li>{@code normal}——正常提交并关闭（基线，用于确认环境本身没问题）。</li>
 * </ul>
 *
 * <p>三种模式都做同一件事：<b>记一笔 88.00 元的支出</b>，这样父进程可以精确断言
 * "账单与余额要么都在、要么都不在"。
 */
public final class CrashHarness {

    /** 崩溃测试固定使用的金额（父进程据此断言）。 */
    public static final String AMOUNT = "88";

    private CrashHarness() {
    }

    public static void main(String[] args) {
        if (args.length < 2) {
            System.err.println("用法：CrashHarness <数据目录> <midtransaction|aftercommit|normal>");
            System.exit(2);
        }
        Path dataDir = Path.of(args[0]);
        String mode = args[1];
        try {
            // 与父进程使用<b>同一个</b>数据目录：父进程传进来的就是它，不要再自己推导
            // （多推一层父目录会让两边指向不同的数据库，而那时"零写入"的断言会假通过）
            AppPaths paths = TempDb.paths(dataDir);
            Database database = Database.open(paths, AppVersion.SCHEMA_VERSION, AppVersion.VERSION);
            AppServices services = AppServices.create(database, paths, AppVersion.VERSION);
            // 家庭模式写入需要有效会话（AUDIT-OPERATOR-P1）：夹具建立管理员会话
            long harnessIdentity = services.authenticationService().identities().get(0).id();
            services.authenticationService().initializeCredential(harnessIdentity, "PIN",
                    "343434".toCharArray());
            services.securitySession().switchTo(services.authenticationService()
                    .authenticate(harnessIdentity, "343434".toCharArray()));
            long cashId = services.accounts().findByName("现金").orElseThrow().id();
            long categoryId = services.categoryService()
                    .resolveByName("买菜", com.billing.domain.CategoryType.EXPENSE)
                    .orElseThrow().id();

            if ("normal".equals(mode)) {
                writeOneTxn(services);
                database.close();
                System.out.println("NORMAL-DONE");
                return;
            }
            if ("aftercommit".equals(mode)) {
                writeOneTxn(services);
                // 提交已完成（writeOneTxn 内部是独立事务），此刻强杀：
                // 已提交的数据必须在重启后完整可见（WAL + synchronous=FULL 的承诺）
                Runtime.getRuntime().halt(9);
            }
            // midtransaction：手工开事务，写一半后强杀
            database.transactions().inTransaction(() -> {
                writeOneTxn(services);
                // 事务内部写完之后、提交之前强杀：数据库里不该留下任何痕迹
                Runtime.getRuntime().halt(9);
                return null;
            });
        } catch (Throwable failure) {
            failure.printStackTrace();
            System.exit(3);
        }
    }

    private static void writeOneTxn(AppServices services) {
        long cashId = services.accounts().findByName("现金").orElseThrow().id();
        long categoryId = services.categoryService()
                .resolveByName("买菜", com.billing.domain.CategoryType.EXPENSE)
                .orElseThrow().id();
        services.transactionService().create(services.securitySession().requireCurrent(), TransactionCommand
                .expense(Money.parse(AMOUNT), cashId, categoryId,
                        java.time.LocalDateTime.now())
                .withRemark("崩溃测试")
                .confirmedByUser());
    }
}
