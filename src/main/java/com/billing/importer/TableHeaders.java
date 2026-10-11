package com.billing.importer;

import java.util.List;
import java.util.Locale;

/**
 * 表头行探测：找出"哪一行是列名"。
 *
 * <p>为什么需要：真实的账单导出往往前几行是标题与说明（"账户交易明细"、"导出时间：…"、
 * 空行、说明文字），列名在第 3~6 行。强制用户从第 1 行开始数，等于强迫他先手工清理文件。
 *
 * <p>判定策略克制而明确：先找<b>含有列名关键词</b>且至少两个非空格子的行；
 * 找不到就退化成"第一个有两个以上非空格子的行"。两种都失败时返回 0——
 * 宁可让用户手工指定，也不要猜一个错误的行出来。
 */
final class TableHeaders {

    private TableHeaders() {
    }

    /** 列名关键词（中英文都要有：导出文件可能来自中文或英文软件）。 */
    private static final List<String> KEYWORDS = List.of(
            "日期", "时间", "金额", "收支", "类型", "备注", "摘要", "分类", "账户", "成员", "说明",
            "date", "time", "amount", "value", "type", "remark", "memo", "note", "category",
            "account", "member", "description");

    /** 探测表头所在行（0 开始）；探测不出来时返回 0。 */
    static int detect(List<List<String>> records) {
        for (int index = 0; index < Math.min(records.size(), 20); index++) {
            List<String> row = records.get(index);
            if (nonBlankCount(row) < 2) {
                continue;
            }
            if (hasKeyword(row)) {
                return index;
            }
        }
        for (int index = 0; index < Math.min(records.size(), 20); index++) {
            if (nonBlankCount(records.get(index)) >= 2) {
                return index;
            }
        }
        return 0;
    }

    private static int nonBlankCount(List<String> row) {
        int count = 0;
        for (String cell : row) {
            if (cell != null && !cell.isBlank()) {
                count++;
            }
        }
        return count;
    }

    private static boolean hasKeyword(List<String> row) {
        for (String cell : row) {
            if (cell == null) {
                continue;
            }
            String lower = cell.strip().toLowerCase(Locale.ROOT);
            for (String keyword : KEYWORDS) {
                if (lower.contains(keyword)) {
                    return true;
                }
            }
        }
        return false;
    }
}
