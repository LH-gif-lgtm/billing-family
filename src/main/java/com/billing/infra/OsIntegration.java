package com.billing.infra;

import java.awt.Desktop;
import java.io.IOException;
import java.nio.file.Path;

/**
 * 与操作系统的少量集成：用系统文件管理器打开目录。
 *
 * <p>只做"打开目录"这一件事，且只使用 {@link Desktop}，不拼接命令行、不经过 shell，
 * 因此不存在参数注入问题。桌面环境不支持（极少见）时安静失败并返回 false，由调用方提示用户路径。
 */
public final class OsIntegration {

    private OsIntegration() {
    }

    /**
     * 在系统文件管理器中打开目录（不存在则尝试创建）。
     *
     * @return 成功打开返回 true；不支持或失败返回 false（调用方应改为把路径文本展示给用户）
     */
    public static boolean openDirectory(Path dir) {
        if (dir == null) {
            return false;
        }
        try {
            if (!java.nio.file.Files.isDirectory(dir)) {
                java.nio.file.Files.createDirectories(dir);
            }
            if (!Desktop.isDesktopSupported()) {
                return false;
            }
            Desktop desktop = Desktop.getDesktop();
            if (!desktop.isSupported(Desktop.Action.OPEN)) {
                return false;
            }
            desktop.open(dir.toFile());
            return true;
        } catch (IOException | SecurityException | UnsupportedOperationException e) {
            return false;
        }
    }
}
