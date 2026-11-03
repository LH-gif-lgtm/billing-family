package com.billing.security.windows;

import java.nio.file.Path;
import java.util.List;

/**
 * Windows 原生安全信息的只读访问边界。
 *
 * <p>生产实现使用 JNA 调用 advapi32/kernel32；测试可以注入一个只返回合成 SID/ACL 的实现，
 * 从而在不依赖真实 NTFS 的情况下覆盖判定逻辑。任何读取失败都必须抛出
 * {@link WindowsSecurityException}，由启动守卫失败关闭，不能把“读不到”当成“安全”。
 */
public interface WindowsSecurity {

    /** 当前进程真实安全令牌对应的 Windows SID（不是用户名）。 */
    String currentUserSid();

    /** 读取文件/目录的 owner SID 与 DACL。 */
    FileSecurity inspect(Path path);

    /** 是否为 reparse point（symlink/junction/其他重解析点）。 */
    boolean isReparsePoint(Path path);

    /** 系统实现。 */
    static WindowsSecurity system() {
        return JnaWindowsSecurity.instance();
    }

    /**
     * 一次文件安全快照。
     *
     * @param ownerSid     owner 的 SID 字符串
     * @param daclPresent 是否存在 DACL；false 等价于 null DACL（所有人完全控制）
     * @param daclProtected 是否设置了 SE_DACL_PROTECTED（禁用继承）
     * @param aces         DACL 中的 ACE（只保留可解析的 allow/deny 项）
     */
    record FileSecurity(String ownerSid, boolean daclPresent, boolean daclProtected,
                        List<Ace> aces) {

        public FileSecurity {
            aces = aces == null ? List.of() : List.copyOf(aces);
        }
    }

    /**
     * 一个 ACE。
     *
     * @param sid   trustee SID
     * @param allow true=ACCESS_ALLOWED，false=ACCESS_DENIED
     * @param mask  访问掩码
     * @param flags ACE flags（含 INHERITED_ACE 等）
     */
    record Ace(String sid, boolean allow, int mask, int flags) {
    }
}
