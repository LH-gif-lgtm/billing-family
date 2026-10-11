package com.billing.app;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * 单实例锁测试（G-37）。
 *
 * <p>双开写库是最难排查的一类数据问题（两个窗口各自持有一份余额缓存），因此这个锁必须在
 * 第二个实例启动时可靠地拦下来。
 */
class SingleInstanceLockTest {

    @TempDir
    Path temp;

    @Test
    @DisplayName("首次获取成功，且锁文件被创建")
    void acquiresLock() {
        Path lockFile = temp.resolve(".billing.lock");

        Optional<SingleInstanceLock> lock = SingleInstanceLock.tryAcquire(lockFile);

        assertTrue(lock.isPresent());
        assertTrue(Files.exists(lockFile));
        lock.ifPresent(SingleInstanceLock::close);
    }

    @Test
    @DisplayName("已有实例持锁时，第二次获取必须失败")
    void secondAcquireFails() {
        Path lockFile = temp.resolve(".billing.lock");

        try (SingleInstanceLock first = SingleInstanceLock.tryAcquire(lockFile).orElseThrow()) {
            Optional<SingleInstanceLock> second = SingleInstanceLock.tryAcquire(lockFile);

            assertFalse(second.isPresent(), "第二个实例必须拿不到锁，否则会双开写库");
        }
    }

    @Test
    @DisplayName("释放后可以重新获取（程序正常关闭后能再次启动）")
    void canReacquireAfterClose() {
        Path lockFile = temp.resolve(".billing.lock");

        SingleInstanceLock first = SingleInstanceLock.tryAcquire(lockFile).orElseThrow();
        first.close();

        try (SingleInstanceLock second = SingleInstanceLock.tryAcquire(lockFile).orElseThrow()) {
            assertTrue(second.lockFile().equals(lockFile));
        }
    }

    @Test
    @DisplayName("锁文件写入了持有者进程信息（关闭后才能校验：Windows 独占锁期间其他句柄读不到该文件）")
    void writesOwnerInfo() throws Exception {
        Path lockFile = temp.resolve(".billing.lock");

        SingleInstanceLock lock = SingleInstanceLock.tryAcquire(lockFile).orElseThrow();
        lock.close();

        String content = Files.readString(lockFile);
        assertTrue(content.contains("pid="), "锁文件应记录持有者进程号，便于事后排查");
    }
}
