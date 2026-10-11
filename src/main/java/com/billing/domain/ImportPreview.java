package com.billing.domain;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 导入预览（BR-902/904/907）：解析与校验的结果，用户确认之前的<b>唯一凭据</b>。
 *
 * <p>三条界面规则都由本对象回答，而不是由界面自己数：
 * <ul>
 *   <li>{@link #validCount()} / {@link #warningCount()} / {@link #errorCount()}：预览里的"有效/警告/错误"；</li>
 *   <li>{@link #canImport()}：<b>有错误行就不允许导入</b>（BR-907）。这条规则放在这里而不是界面上，
 *       是因为"导入"入口不止一个（向导、将来的命令行、测试），规则必须跟着数据走；</li>
 *   <li>{@link #importableRows()}：真正会入库的行——永远不含错误行。</li>
 * </ul>
 *
 * <p>{@code fileSha256} 与 {@code totalRows} 一起构成"这份文件我导过"的判断依据，
 * 在确认页提示用户"这个文件在 X 月 X 日已经导入过一次"（同一份文件重复导入是很常见的手误）。
 */
public record ImportPreview(
        String fileName,
        String filePath,
        String fileSha256,
        SourceFormat sourceFormat,
        int totalRows,
        List<ParsedTxn> importableRows,
        List<ImportIssue> issues,
        List<String> headers) {

    public ImportPreview {
        java.util.Objects.requireNonNull(fileName, "文件名不能为空");
        java.util.Objects.requireNonNull(sourceFormat, "文件格式不能为空");
    }

    /** 有错误的行数（按行去重：一行可能有多个错误，但它仍然只是一行）。 */
    public int errorRowCount() {
        return distinctRowCount(ImportIssue.Severity.ERROR);
    }

    /** 有警告但可以导入的行数。 */
    public int warningRowCount() {
        Set<Integer> errorRows = rowsWith(ImportIssue.Severity.ERROR);
        Set<Integer> warningRows = rowsWith(ImportIssue.Severity.WARNING);
        warningRows.removeAll(errorRows);
        return warningRows.size();
    }

    /** 会被真正导入的行数。 */
    public int validCount() {
        return importableRows.size();
    }

    /** 是否有任何错误行。 */
    public boolean hasErrors() {
        return errorRowCount() > 0;
    }

    /** 能否导入：BR-907——有错误行就不允许。 */
    public boolean canImport() {
        return !hasErrors() && !importableRows.isEmpty();
    }

    /** 不能导入时的原因（界面按钮的禁用提示）。 */
    public String blockedReason() {
        if (importableRows.isEmpty() && !hasErrors()) {
            return "这个文件里没有可导入的账单行";
        }
        if (hasErrors()) {
            return String.format("有 %d 行存在问题，请修正后重新导入（可导出错误清单）",
                    errorRowCount());
        }
        return "";
    }

    /** 错误清单（按行号排序），可直接另存为文本发给别人或自己打开修文件。 */
    public List<ImportIssue> errors() {
        return issues.stream().filter(ImportIssue::isError)
                .sorted(java.util.Comparator.comparingInt(ImportIssue::rowNumber)).toList();
    }

    /** 警告清单（按行号排序）。 */
    public List<ImportIssue> warnings() {
        return issues.stream().filter(issue -> !issue.isError())
                .sorted(java.util.Comparator.comparingInt(ImportIssue::rowNumber)).toList();
    }

    /** 预览摘要（确认页顶部那一行）。 */
    public String describe() {
        return String.format("%s：共 %d 行，可导入 %d 行，警告 %d 行，错误 %d 行",
                fileName, totalRows, validCount(), warningRowCount(), errorRowCount());
    }

    /** 前 N 行预览（界面上只展示前若干行，避免几千行卡住界面）。 */
    public List<ParsedTxn> sampleRows(int limit) {
        int size = Math.min(Math.max(0, limit), importableRows.size());
        return importableRows.subList(0, size);
    }

    private Set<Integer> rowsWith(ImportIssue.Severity severity) {
        Set<Integer> rows = new LinkedHashSet<>();
        for (ImportIssue issue : issues) {
            if (issue.severity() == severity) {
                rows.add(issue.rowNumber());
            }
        }
        return rows;
    }

    private int distinctRowCount(ImportIssue.Severity severity) {
        return rowsWith(severity).size();
    }

    /** 供界面显示的列名清单（映射页用表头名字让人选，而不是让人数第几列）。 */
    public List<String> headerLabels() {
        List<String> labels = new ArrayList<>();
        for (int i = 0; i < headers.size(); i++) {
            String header = headers.get(i);
            labels.add(header == null || header.isBlank() ? "第 " + (i + 1) + " 列" : header);
        }
        return labels;
    }
}
