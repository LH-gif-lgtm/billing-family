package com.billing.importer;

import java.util.List;

/**
 * 表格里的一行。
 *
 * <p>{@code rowNumber} 是<b>文件里的真实行号（从 1 开始）</b>：错误提示要能对上用户在 Excel 里
 * 看到的行号，否则"第 18 行"就成了一句无用的话。CSV 里带换行的引号单元格会让"第几行"与
 * "第几条记录"不再相等，因此行号必须由解析器给出，不能由调用方按顺序数出来。
 */
public record TabularRow(int rowNumber, List<String> cells) {

    /** 取第 index 列（从 0 开始）；列不存在或为空时返回空字符串。 */
    public String cell(int index) {
        if (index < 0 || index >= cells.size()) {
            return "";
        }
        String value = cells.get(index);
        return value == null ? "" : value.strip();
    }

    /** 该行是否为空行（所有列都是空白）。 */
    public boolean isBlank() {
        for (String cell : cells) {
            if (cell != null && !cell.isBlank()) {
                return false;
            }
        }
        return true;
    }
}
