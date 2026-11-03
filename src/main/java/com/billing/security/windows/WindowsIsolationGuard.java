package com.billing.security.windows;

import com.billing.app.AppPaths;
import com.billing.security.windows.WindowsSecurity.Ace;
import com.billing.security.windows.WindowsSecurity.FileSecurity;
import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.List;
import java.util.Set;

/**
 * 启动前的 Windows 用户隔离守卫。
 *
 * <p>检查顺序：
 * <ol>
 *   <li>生产布局必须是每用户 {@code %LOCALAPPDATA%\Billing}；</li>
 *   <li>数据根、子目录、文件都不是 symlink/junction/reparse point；</li>
 *   <li>真实路径与预期路径一致（防止路径替换）；</li>
 *   <li>owner SID 只能是当前用户/SYSTEM/Administrators；</li>
 *   <li>DACL 必须存在，且所有 allow ACE 只能授予当前用户/SYSTEM/Administrators；</li>
 *   <li>当前用户必须拥有完全控制；不能出现 null DACL。</li>
 * </ol>
 *
 * <p>不添加 DENY，不修改 ACL。发现异常时只失败关闭，由用户/管理员修复目录权限。
 */
public final class WindowsIsolationGuard {

    public static final String SYSTEM_SID = "S-1-5-18";
    public static final String ADMINISTRATORS_SID = "S-1-5-32-544";

    /** 单次启动扫描上限；超过则失败关闭，避免异常目录导致启动不可控。 */
    private static final int MAX_TREE_ENTRIES = 20_000;

    private WindowsIsolationGuard() {
    }

    /** 生产入口：使用 JNA 系统实现。 */
    public static void enforce(AppPaths paths) {
        enforce(paths, WindowsSecurity.system());
    }

    /** 可注入实现，供测试覆盖判定逻辑。 */
    public static void enforce(AppPaths paths, WindowsSecurity security) {
        if (!paths.enforcedUserRoot()) {
            // 旧测试布局不应用生产守卫；生产入口 resolve() 恒为 true。
            return;
        }
        String currentSid = security.currentUserSid();
        if (!looksLikeSid(currentSid)) {
            throw new IsolationException("当前进程的 Windows SID 无效：" + currentSid);
        }

        Path root = paths.userRoot().toAbsolutePath().normalize();
        if (root.getFileName() == null
                || !"Billing".equalsIgnoreCase(root.getFileName().toString())) {
            throw new IsolationException("用户数据根不是 Billing 目录：" + root);
        }
        Path expected = paths.installDir() == null ? null
                : paths.installDir().toAbsolutePath().normalize();
        if (expected != null && root.equals(expected)) {
            throw new IsolationException("程序目录与用户数据根不能是同一个目录：" + root);
        }

        Path dataDir = paths.dataDir().toAbsolutePath().normalize();
        if (!dataDir.startsWith(root)) {
            throw new IsolationException("数据目录不在当前用户数据根内：" + dataDir);
        }

        checkNoReparse(root, security);
        validateTree(root, currentSid, security);
    }

    /**
     * 数据库打开后再次检查账本文件（DB/WAL/SHM/journal/lock）。
     *
     * <p>这些文件在启动守卫第一次扫描时可能还不存在；打开后必须确认它们继承了安全边界。
     */
    public static void validateLedgerFiles(AppPaths paths, WindowsSecurity security) {
        if (!paths.enforcedUserRoot()) {
            return;
        }
        String currentSid = security.currentUserSid();
        validatePath(paths.databaseFile(), currentSid, security);
        validatePath(paths.dataDir().resolve("billing.db-wal"), currentSid, security);
        validatePath(paths.dataDir().resolve("billing.db-shm"), currentSid, security);
        validatePath(paths.dataDir().resolve("billing.db-journal"), currentSid, security);
        validatePath(paths.lockFile(), currentSid, security);
        validatePath(paths.configFile(), currentSid, security);
    }

    /** 校验单个文件/目录（不存在时跳过；调用方应保证路径应存在）。 */
    public static void validatePath(Path path, WindowsSecurity security) {
        String currentSid = security.currentUserSid();
        validatePath(path, currentSid, security);
    }

    private static void validatePath(Path path, String currentSid, WindowsSecurity security) {
        if (path == null || !Files.exists(path, LinkOption.NOFOLLOW_LINKS)) {
            return;
        }
        checkNoReparse(path, security);
        FileSecurity fileSecurity = security.inspect(path);
        validateOwnerAndAcl(path, fileSecurity, currentSid);
    }

    private static void validateTree(Path root, String currentSid, WindowsSecurity security) {
        int[] count = {0};
        try {
            Files.walkFileTree(root, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs)
                        throws IOException {
                    checkCount(count);
                    checkNoReparse(dir, security);
                    validatePath(dir, currentSid, security);
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs)
                        throws IOException {
                    checkCount(count);
                    checkNoReparse(file, security);
                    validatePath(file, currentSid, security);
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFileFailed(Path file, IOException exc)
                        throws IOException {
                    throw new IOException("无法检查数据路径：" + file + "（" + exc.getMessage() + "）", exc);
                }
            });
        } catch (IOException e) {
            throw new IsolationException("扫描用户数据根失败：" + e.getMessage(), e);
        }
    }

    private static void checkCount(int[] count) {
        count[0]++;
        if (count[0] > MAX_TREE_ENTRIES) {
            throw new IsolationException("用户数据根条目超过 " + MAX_TREE_ENTRIES
                    + "，拒绝在无法完整校验 ACL 的情况下启动");
        }
    }

    private static void checkNoReparse(Path path, WindowsSecurity security) {
        if (Files.isSymbolicLink(path)) {
            throw new IsolationException("数据路径是符号链接，拒绝使用：" + path);
        }
        if (security.isReparsePoint(path)) {
            throw new IsolationException("数据路径是 reparse point/junction，拒绝使用：" + path);
        }
        try {
            Path real = path.toRealPath();
            Path expected = path.toAbsolutePath().normalize();
            if (!real.toString().equalsIgnoreCase(expected.toString())) {
                throw new IsolationException("数据路径真实位置与预期不一致（可能是链接/重定向）："
                        + path + " -> " + real);
            }
        } catch (IOException e) {
            throw new IsolationException("无法解析数据路径真实位置：" + path, e);
        }
    }

    private static void validateOwnerAndAcl(Path path, FileSecurity security, String currentSid) {
        String owner = security.ownerSid();
        if (owner == null || owner.isBlank()) {
            throw new IsolationException("无法读取文件 owner SID：" + path);
        }
        if (!isAllowedOwner(owner, currentSid)) {
            throw new IsolationException("文件 owner 不是当前用户/SYSTEM/Administrators："
                    + owner + "（" + path + "）");
        }
        if (!security.daclPresent()) {
            throw new IsolationException("文件没有 DACL（null DACL 等于所有人可访问）：" + path);
        }
        boolean currentUserFull = false;
        for (Ace ace : security.aces()) {
            if (!ace.allow()) {
                continue;
            }
            if (!isAllowedAceSid(ace.sid(), currentSid)) {
                throw new IsolationException("数据路径 ACL 向非授权账户授予访问权："
                        + ace.sid() + "（" + path + "）");
            }
            if (ace.sid().equalsIgnoreCase(currentSid)
                    && (ace.mask() & com.sun.jna.platform.win32.WinNT.FILE_ALL_ACCESS)
                    == com.sun.jna.platform.win32.WinNT.FILE_ALL_ACCESS) {
                currentUserFull = true;
            }
        }
        if (!currentUserFull) {
            throw new IsolationException("当前用户对数据路径没有完全控制权：" + path);
        }
    }

    private static boolean isAllowedOwner(String sid, String currentSid) {
        return sid.equalsIgnoreCase(currentSid)
                || SYSTEM_SID.equalsIgnoreCase(sid)
                || ADMINISTRATORS_SID.equalsIgnoreCase(sid);
    }

    private static boolean isAllowedAceSid(String sid, String currentSid) {
        return sid != null && (sid.equalsIgnoreCase(currentSid)
                || SYSTEM_SID.equalsIgnoreCase(sid)
                || ADMINISTRATORS_SID.equalsIgnoreCase(sid));
    }

    private static boolean looksLikeSid(String value) {
        return value != null && value.startsWith("S-1-") && value.length() >= 8;
    }

    /** 供测试与诊断：返回允许的 SID 列表（不包含当前用户，调用方自行加入）。 */
    public static List<String> fixedAllowedSids() {
        return List.of(SYSTEM_SID, ADMINISTRATORS_SID);
    }

    /** 供测试/诊断：固定系统 SID 集合。 */
    public static Set<String> fixedSidSet() {
        return Set.of(SYSTEM_SID, ADMINISTRATORS_SID);
    }
}
