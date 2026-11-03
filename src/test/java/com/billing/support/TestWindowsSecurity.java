package com.billing.support;

import com.billing.security.windows.WindowsSecurity;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * 测试用 WindowsSecurity 实现：不访问真实 NTFS，只返回可编排的 owner/ACL/reparse 结果。
 *
 * <p>真实 JNA/ACL 行为由 {@code WindowsSecurityIntegrationTest} 在私有 LocalAppData 中验证；
 * 本类用于在不依赖机器 ACL 的情况下覆盖守卫的判定分支。
 */
public final class TestWindowsSecurity implements WindowsSecurity {

    public static final String CURRENT_SID = "S-1-5-21-1111111111-2222222222-3333333333-1001";
    public static final String OTHER_SID = "S-1-5-21-1111111111-2222222222-3333333333-1002";
    public static final String SYSTEM_SID = "S-1-5-18";
    public static final String ADMIN_SID = "S-1-5-32-544";
    public static final String USERS_SID = "S-1-5-32-545";

    private final String currentSid;
    private String ownerSid;
    private boolean daclPresent = true;
    private boolean reparse;
    private final List<Ace> aces = new ArrayList<>();

    private TestWindowsSecurity(String currentSid) {
        this.currentSid = currentSid;
        this.ownerSid = currentSid;
        aces.add(new Ace(currentSid, true, com.sun.jna.platform.win32.WinNT.FILE_ALL_ACCESS, 0));
        aces.add(new Ace(SYSTEM_SID, true, com.sun.jna.platform.win32.WinNT.FILE_ALL_ACCESS, 0));
        aces.add(new Ace(ADMIN_SID, true, com.sun.jna.platform.win32.WinNT.FILE_ALL_ACCESS, 0));
    }

    public static TestWindowsSecurity safe() {
        return new TestWindowsSecurity(CURRENT_SID);
    }

    public TestWindowsSecurity owner(String sid) {
        this.ownerSid = sid;
        return this;
    }

    public TestWindowsSecurity broadUsersAce() {
        aces.add(new Ace(USERS_SID, true, com.sun.jna.platform.win32.WinNT.FILE_GENERIC_READ, 0));
        return this;
    }

    public TestWindowsSecurity nullDacl() {
        this.daclPresent = false;
        return this;
    }

    public TestWindowsSecurity reparse(boolean value) {
        this.reparse = value;
        return this;
    }

    public TestWindowsSecurity removeCurrentFullControl() {
        aces.removeIf(ace -> ace.sid().equals(currentSid));
        return this;
    }

    @Override
    public String currentUserSid() {
        return currentSid;
    }

    @Override
    public FileSecurity inspect(Path path) {
        return new FileSecurity(ownerSid, daclPresent, false, aces);
    }

    @Override
    public boolean isReparsePoint(Path path) {
        return reparse;
    }
}
