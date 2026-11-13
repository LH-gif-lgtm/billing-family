package com.billing.integration.migration.mdb;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Locale;

/** 只读打开与文件头探测：拒绝符号链接/非普通文件，任何路径都不以写方式打开。 */
public final class ReadOnlyMdbFiles {
    /** 合成夹具标记；真实 MDB 不会包含它。 */
    public static final String FIXTURE_MARKER = "SYNTHETIC-MDB-FIXTURE";
    private static final int HEADER_BYTES = 256;

    private ReadOnlyMdbFiles() {}

    public static MdbProbe probe(Path file) {
        if (file == null || !Files.exists(file, LinkOption.NOFOLLOW_LINKS)) {
            return new MdbProbe(MdbFormat.NOT_A_DATABASE, false, "文件不存在");
        }
        if (Files.isSymbolicLink(file)) {
            throw new MdbAccessException("SYMLINK_DENIED", "拒绝通过符号链接读取旧库：" + file);
        }
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
            return new MdbProbe(MdbFormat.NOT_A_DATABASE, false, "不是普通文件");
        }
        byte[] header;
        try (var channel = openReadOnly(file)) {
            var buffer = ByteBuffer.allocate(HEADER_BYTES);
            while (buffer.hasRemaining() && channel.read(buffer) > 0) {
                // 读满头部或到 EOF
            }
            header = new byte[buffer.position()];
            buffer.flip();
            buffer.get(header);
        } catch (IOException error) {
            throw new MdbAccessException("READ_FAILED", "旧库只读打开失败：" + file, error);
        }
        if (header.length < 21) {
            return new MdbProbe(MdbFormat.NOT_A_DATABASE, false, "文件头不完整");
        }
        String ascii = new String(header, StandardCharsets.ISO_8859_1);
        boolean fixture = ascii.contains(FIXTURE_MARKER);
        if (header[0] == 0x00 && header[1] == 0x01 && header[2] == 0x00 && header[3] == 0x00) {
            String signature = ascii.substring(4, Math.min(ascii.length(), 19)).toUpperCase(Locale.ROOT);
            if (signature.startsWith("STANDARD JET DB")) {
                int version = Byte.toUnsignedInt(header[20]);
                var format = version == 0x00 ? MdbFormat.JET3 : version == 0x01 ? MdbFormat.JET4 : MdbFormat.UNKNOWN;
                return new MdbProbe(format, fixture, fixture ? "合成夹具（Jet 头）" : "Jet 文件头");
            }
            if (signature.startsWith("STANDARD ACE DB")) {
                return new MdbProbe(MdbFormat.ACE, fixture, fixture ? "合成夹具（ACE 头）" : "ACE 文件头");
            }
        }
        return new MdbProbe(MdbFormat.UNKNOWN, fixture, "未识别的文件头");
    }

    /** 唯一允许的打开方式：只读，且拒绝符号链接逃逸。 */
    public static FileChannel openReadOnly(Path file) throws IOException {
        if (Files.isSymbolicLink(file)) {
            throw new MdbAccessException("SYMLINK_DENIED", "拒绝通过符号链接读取旧库：" + file);
        }
        return FileChannel.open(file, StandardOpenOption.READ);
    }
}
