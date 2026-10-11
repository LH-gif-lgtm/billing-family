package com.billing.app;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Optional;

/**
 * 单实例锁（G-37）。
 *
 * <p>SQLite 允许多进程访问同一数据库文件，但会带来"两个窗口同时改余额"这类难以复现的问题，
 * 而家庭场景只需要一个窗口。因此启动时在数据目录内对 {@code .billing.lock} 加独占文件锁：
 * 拿不到锁说明已有实例在运行，第二个实例必须退出（并在可能时激活已有窗口）。
 *
 * <p>锁由操作系统持有：进程崩溃或被杀时锁自动释放，不会留下"永远打不开"的死锁状态。
 */
public final class SingleInstanceLock implements AutoCloseable {

    private final Path lockFile;
    private final FileChannel channel;
    private final FileLock lock;

    private SingleInstanceLock(Path lockFile, FileChannel channel, FileLock lock) {
        this.lockFile = lockFile;
        this.channel = channel;
        this.lock = lock;
    }

    /**
     * 尝试获取锁。
     *
     * @return 成功时返回锁对象（调用方负责 close）；已被其他实例占用时返回 empty
     */
    public static Optional<SingleInstanceLock> tryAcquire(Path lockFile) {
        FileChannel channel = null;
        try {
            channel = FileChannel.open(lockFile,
                    StandardOpenOption.CREATE, StandardOpenOption.READ, StandardOpenOption.WRITE);
            FileLock lock = channel.tryLock();
            if (lock == null) {
                channel.close();
                return Optional.empty();
            }
            writeOwnerInfo(channel);
            return Optional.of(new SingleInstanceLock(lockFile, channel, lock));
        } catch (OverlappingFileLockException e) {
            // 同一个 JVM 内重复获取（例如测试里两次调用）
            closeQuietly(channel);
            return Optional.empty();
        } catch (IOException e) {
            closeQuietly(channel);
            return Optional.empty();
        }
    }

    /**
     * 写入进程信息，便于用户/支持人员判断是哪个进程占用了账本。
     *
     * <p><b>平台约束</b>：持有独占锁期间，Windows 不允许其他句柄读取该文件（会报
     * "另一个程序已锁定文件的一部分"）。因此这段信息只在"程序已退出、锁文件残留"时可读，
     * 用于事后排查。不要编写依赖"运行时读取锁文件"的逻辑——第二个实例是读不到它的，
     * 那里只能给出"已有实例在运行"的结论（进程号可从日志中查到）。
     */
    private static void writeOwnerInfo(FileChannel channel) {
        try {
            String info = "pid=" + ProcessHandle.current().pid()
                    + " since=" + java.time.LocalDateTime.now().withNano(0) + System.lineSeparator();
            channel.truncate(0);
            channel.write(ByteBuffer.wrap(info.getBytes(StandardCharsets.UTF_8)), 0);
        } catch (IOException e) {
            // 仅用于诊断，写不进去不影响锁的有效性
        }
    }

    private static void closeQuietly(FileChannel channel) {
        if (channel != null) {
            try {
                channel.close();
            } catch (IOException ignored) {
                // 关闭失败无需处理
            }
        }
    }

    public Path lockFile() {
        return lockFile;
    }

    @Override
    public void close() {
        try {
            if (lock != null && lock.isValid()) {
                lock.release();
            }
        } catch (IOException ignored) {
            // 释放失败时进程退出会由操作系统回收
        }
        closeQuietly(channel);
    }
}
