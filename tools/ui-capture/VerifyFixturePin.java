import com.billing.app.AppPaths;
import com.billing.app.AppServices;
import com.billing.app.AppVersion;
import com.billing.db.Database;
import com.billing.security.AccessContext;
import java.nio.file.Path;

/**
 * 验收辅助（阶段三截图用，不属于产品代码）：直接对指定的测试账本验证一个 PIN。
 *
 * <p>它存在的理由是把两类现象分开：截图流程里"PIN 被拒"既可能是 PIN 本身不对，
 * 也可能是自动化输入的按键没送到目标窗口。先用程序自身走一遍认证，
 * 就能确定到底该查哪一边——否则很容易在错误的怀疑方向上耗掉大量时间。
 *
 * <p>只在测试账本上运行；成功认证会清空该身份的失败计数，因此也顺带把
 * 测试账本从"验证失败锁定"状态里恢复出来。
 */
public final class VerifyFixturePin {

    public static void main(String[] args) {
        Path home = Path.of(args[0]).toAbsolutePath();
        AppPaths paths = AppPaths.resolve(home, home.resolve("_fallback"));
        Database database = Database.open(paths, AppVersion.SCHEMA_VERSION, AppVersion.VERSION);
        try {
            AppServices services = AppServices.create(database, paths, AppVersion.VERSION);
            long identityId = services.authenticationService().identities().get(0).id();
            System.out.println("身份 " + identityId
                    + " requiresSetup=" + services.authenticationService().identities()
                            .get(0).requiresSetup());
            try {
                AccessContext context = services.authenticationService()
                        .authenticate(identityId, args[1].toCharArray());
                System.out.println("结果：PIN 正确，登录成功，角色 " + context.role());
            } catch (RuntimeException rejected) {
                System.out.println("结果：PIN 被拒 -> " + rejected);
            }
        } finally {
            database.close();
        }
    }
}
