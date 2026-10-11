package com.billing.importer;

import com.billing.domain.SourceFormat;
import java.util.List;

/**
 * 解析后的表格（CSV 与 Excel 的统一抽象）。
 *
 * <p>把两种文件格式归一成"表头 + 若干行文本"，导入流程的其余部分（列映射、校验、预览、入库）
 * 就完全不关心文件格式了。文本化也带来一个好处：Excel 里的日期、金额、公式缓存值
 * 在解析器内部就统一成字符串，校验层只需要一套解析规则，而不是"Excel 的日期是数字、
 * CSV 的日期是文本"两套。
 */
public interface TabularSource {

    SourceFormat format();

    /** 表头（取自 {@code headerRow}；缺失的列名为空字符串）。 */
    List<String> headers();

    /** 数据行（不含表头行与空行），带文件里的真实行号。 */
    List<TabularRow> rows();

    /** 解析用时生成的提示（例如"已按 GBK 解码"），供预览页展示——解析选择应当对用户可见。 */
    default List<String> notes() {
        return List.of();
    }
}
