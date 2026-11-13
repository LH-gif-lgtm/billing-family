package com.billing.integration.migration.mdb;

import java.nio.file.Path;
import java.util.Collection;
import java.util.List;

/**
 * R12-06b 旧库只读解析 SPI。
 *
 * <p>实现只能以只读方式打开源文件，禁止写入、改名或修复；返回的单元格为已解码文本。
 * 当前仓库只交付合成夹具读取器；真实 MDB/ACCDB 解码未验证，默认实现必须失败关闭，
 * 不得用猜测字段或伪造数据替代。</p>
 */
public interface LegacyMdbReader {
    MdbProbe probe(Path file);

    MdbSchema describe(Path file);

    List<MdbTable> read(Path file, Collection<String> tables);
}
