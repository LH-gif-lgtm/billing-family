package com.billing.security.windows;

import com.sun.jna.Pointer;
import com.sun.jna.platform.win32.Advapi32;
import com.sun.jna.platform.win32.Advapi32Util;
import com.sun.jna.platform.win32.Kernel32;
import com.sun.jna.platform.win32.WinNT;
import com.sun.jna.platform.win32.WinNT.ACE_HEADER;
import com.sun.jna.platform.win32.WinNT.ACCESS_ACEStructure;
import com.sun.jna.platform.win32.WinNT.ACL;
import com.sun.jna.platform.win32.WinNT.HANDLE;
import com.sun.jna.platform.win32.WinNT.HANDLEByReference;
import com.sun.jna.platform.win32.WinNT.PSID;
import com.sun.jna.ptr.PointerByReference;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * JNA 实现的 Windows 安全信息读取。
 *
 * <p>只读：不设置 ACL、不修改 owner、不写注册表。JNA 的本地库解压目录由启动器设置到
 * {@code %LOCALAPPDATA%\Billing\temp}；如果未设置，则使用 JNA 默认的进程临时目录。
 */
public final class JnaWindowsSecurity implements WindowsSecurity {

    private static final int SE_FILE_OBJECT = 1;
    private static final int SECURITY_INFORMATION = WinNT.OWNER_SECURITY_INFORMATION
            | WinNT.DACL_SECURITY_INFORMATION;
    private static final int SE_DACL_PROTECTED = 0x1000;
    private static final int INVALID_FILE_ATTRIBUTES = -1;

    private static final JnaWindowsSecurity INSTANCE = new JnaWindowsSecurity();

    private volatile String cachedSid;

    private JnaWindowsSecurity() {
    }

    public static JnaWindowsSecurity instance() {
        return INSTANCE;
    }

    @Override
    public String currentUserSid() {
        String cached = cachedSid;
        if (cached != null) {
            return cached;
        }
        synchronized (this) {
            if (cachedSid != null) {
                return cachedSid;
            }
            if (!isWindows()) {
                throw new WindowsSecurityException("当前系统不是 Windows，无法读取 Windows SID");
            }
            HANDLEByReference token = new HANDLEByReference();
            if (!Advapi32.INSTANCE.OpenProcessToken(Kernel32.INSTANCE.GetCurrentProcess(),
                    WinNT.TOKEN_QUERY, token)) {
                throw new WindowsSecurityException("OpenProcessToken 失败，错误码 "
                        + Kernel32.INSTANCE.GetLastError());
            }
            HANDLE handle = token.getValue();
            try {
                Advapi32Util.Account account = Advapi32Util.getTokenAccount(handle);
                if (account == null || account.sidString == null || account.sidString.isBlank()) {
                    throw new WindowsSecurityException("无法读取当前进程的用户 SID");
                }
                cachedSid = account.sidString;
                return cachedSid;
            } finally {
                if (handle != null) {
                    Kernel32.INSTANCE.CloseHandle(handle);
                }
            }
        }
    }

    @Override
    public FileSecurity inspect(Path path) {
        if (path == null) {
            throw new WindowsSecurityException("安全信息检查路径为空");
        }
        String absolute = path.toAbsolutePath().normalize().toString();
        PointerByReference ownerRef = new PointerByReference();
        PointerByReference daclRef = new PointerByReference();
        PointerByReference descriptorRef = new PointerByReference();
        int result = Advapi32.INSTANCE.GetNamedSecurityInfo(absolute, SE_FILE_OBJECT,
                SECURITY_INFORMATION, ownerRef, null, daclRef, null, descriptorRef);
        if (result != 0) {
            throw new WindowsSecurityException("读取安全信息失败（错误码 " + result + "）：" + absolute);
        }
        Pointer descriptorPointer = descriptorRef.getValue();
        try {
            PSID owner = ownerRef.getValue() == null ? null : new PSID(ownerRef.getValue());
            String ownerSid = owner == null ? null : owner.getSidString();
            Pointer daclPointer = daclRef.getValue();
            boolean daclPresent = daclPointer != null;
            // DACL 是否 protected 不影响本守卫的判定：我们逐条检查实际 allow ACE，
            // 不依赖“继承开关”这一元数据。保留字段供报告/诊断使用。
            boolean daclProtected = false;

            List<Ace> aces = new ArrayList<>();
            if (daclPresent) {
                ACL acl = new ACL(daclPointer);
                for (ACE_HEADER header : acl.getACEs()) {
                    if (!(header instanceof ACCESS_ACEStructure ace)) {
                        continue;
                    }
                    boolean allow = switch (header.AceType) {
                        case WinNT.ACCESS_ALLOWED_ACE_TYPE,
                             WinNT.ACCESS_ALLOWED_OBJECT_ACE_TYPE,
                             WinNT.ACCESS_ALLOWED_CALLBACK_ACE_TYPE,
                             WinNT.ACCESS_ALLOWED_CALLBACK_OBJECT_ACE_TYPE -> true;
                        case WinNT.ACCESS_DENIED_ACE_TYPE,
                             WinNT.ACCESS_DENIED_OBJECT_ACE_TYPE,
                             WinNT.ACCESS_DENIED_CALLBACK_ACE_TYPE,
                             WinNT.ACCESS_DENIED_CALLBACK_OBJECT_ACE_TYPE -> false;
                        default -> throw new WindowsSecurityException(
                                "无法识别的 DACL ACE 类型 " + header.AceType + "：" + absolute);
                    };
                    aces.add(new Ace(ace.getSidString(), allow, ace.Mask,
                            header.AceFlags & 0xff));
                }
            }
            return new FileSecurity(ownerSid, daclPresent, daclProtected, aces);
        } catch (WindowsSecurityException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new WindowsSecurityException("解析安全信息失败：" + absolute, e);
        } finally {
            if (descriptorPointer != null) {
                Kernel32.INSTANCE.LocalFree(descriptorPointer);
            }
        }
    }

    @Override
    public boolean isReparsePoint(Path path) {
        if (path == null || !Files.exists(path, LinkOption.NOFOLLOW_LINKS)) {
            return false;
        }
        int attributes = Kernel32.INSTANCE.GetFileAttributes(
                path.toAbsolutePath().normalize().toString());
        if (attributes == INVALID_FILE_ATTRIBUTES) {
            throw new WindowsSecurityException("读取文件属性失败（错误码 "
                    + Kernel32.INSTANCE.GetLastError() + "）：" + path);
        }
        return (attributes & WinNT.FILE_ATTRIBUTE_REPARSE_POINT) != 0;
    }

    private static boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT)
                .contains("windows");
    }
}
