package com.billing.integration.migration.mdb;

import java.nio.file.Path;
import java.util.Collection;
import java.util.List;

/**
 * 默认读取器：只做文件头探测；真实 MDB 解码未交付，describe/read 一律失败关闭。
 * 不得用合成数据冒充真实旧库解析结果。
 */
public final class UnavailableMdbReader implements LegacyMdbReader {
    public static final String CODE = "REAL_MDB_DECODER_UNAVAILABLE";

    @Override
    public MdbProbe probe(Path file) {
        return ReadOnlyMdbFiles.probe(file);
    }

    @Override
    public MdbSchema describe(Path file) {
        var probe = ReadOnlyMdbFiles.probe(file);
        throw new MdbAccessException(CODE, "真实旧库解码未验证（格式 " + probe.format()
                + "）；仅允许读取合成夹具，禁止猜测结构。");
    }

    @Override
    public List<MdbTable> read(Path file, Collection<String> tables) {
        var probe = ReadOnlyMdbFiles.probe(file);
        throw new MdbAccessException(CODE, "真实旧库解码未验证（格式 " + probe.format()
                + "）；未读取任何业务数据。");
    }
}
