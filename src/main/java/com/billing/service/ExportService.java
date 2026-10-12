package com.billing.service;

import com.billing.domain.DateRange;
import com.billing.domain.TxnQuery;
import com.billing.domain.TxnView;
import com.billing.infra.BusinessException;
import com.billing.infra.Formatters;
import com.billing.repository.TxnRepository;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 导出业务（BR-916 ~ BR-919）。
 *
 * <h2>三个"看起来是细节、其实是刚需"的点</h2>
 * <ol>
 *   <li><b>CSV 必须带 UTF-8 BOM</b>（BR-916）：不带 BOM 的 UTF-8 CSV 用 Excel 打开，
 *       中文会变成乱码。用户不会去查"编码"是什么，他只会认为这个软件导出的文件是坏的；</li>
 *   <li><b>从不覆盖已有文件</b>（BR-917）：文件名带时间戳，重名时自动加序号。
 *       导出是"留个底"的动作，覆盖掉上一次的底就失去意义了；</li>
 *   <li><b>Excel 用流式写法</b>（BR-919）：SXSSF 只把有限行留在内存里，
 *       十万行导出不会把内存吃光。行数上限之外的多余行会被明确拒绝而不是悄悄截断。</li>
 * </ol>
 *
 * <p>导出是<b>只读操作</b>（BR-918）：本类不调用任何写库方法。
 */
public final class ExportService {

    private static final Logger log = LoggerFactory.getLogger(ExportService.class);

    /** 导出上限：超过就提示分批（避免一次导出把内存与磁盘都拖住）。 */
    /**
     * 单次导出的行数上限。
     *
     * <p><b>必须与仓储的上限是同一个数</b>：这里曾经写 100_000、而
     * {@code TxnRepository.fetchAll} 内部把上限夹到 {@code MAX_EXPORT_ROWS}(20_000)，
     * "是否截断"又拿 100_000 去比——于是 20 001 ~ 100 000 行的导出**静默少数据、还不报警**。
     * 现在直接引用仓储常量，两者不可能再各改一半。
     */
    public static final int MAX_ROWS = com.billing.repository.TxnRepository.MAX_EXPORT_ROWS;

    /** 列名（表头）：顺序与 {@link #rowOf} 一致。 */
    private static final List<String> COLUMNS = List.of(
            "日期时间", "类型", "金额", "账户", "转入账户", "分类", "成员", "备注", "来源", "状态", "作废原因");

    private final TxnRepository txns;

    public ExportService(TxnRepository txns) {
        this.txns = txns;
    }

    /** 导出结果：文件路径 + 行数 + 是否被上限截断。 */
    public record ExportResult(Path file, int rows, boolean truncated) {

        public String describe() {
            String text = String.format("已导出 %d 行到 %s", rows, file.getFileName());
            if (truncated) {
                text += String.format("（已达到 %d 行上限，剩余部分请调整筛选条件后再导一次）", MAX_ROWS);
            }
            return text;
        }
    }

    /** 导出为 CSV（UTF-8 BOM，Excel 直接打开不乱码）。 */
    public ExportResult exportCsv(TxnQuery query, Path exportDir) {
        List<TxnView> rows = fetchRows(query);
        boolean truncated = isTruncated(query);
        return writeCsv(query, exportDir, rows, truncated);
    }

    ExportResult writeCsv(TxnQuery query, Path exportDir, List<TxnView> rows, boolean truncated) {
        Path file = uniqueFile(exportDir, baseName(query), ".csv");
        try (OutputStream output = Files.newOutputStream(file);
             BufferedWriter writer = new BufferedWriter(
                     new OutputStreamWriter(output, StandardCharsets.UTF_8))) {
            // BOM：Excel 靠它判断"这是 UTF-8"，否则中文会变乱码（BR-916）
            writer.write('\uFEFF');
            writer.write(csvLine(COLUMNS));
            for (TxnView view : rows) {
                writer.write(csvLine(rowOf(view)));
            }
        } catch (IOException e) {
            throw new BusinessException("导出失败：" + e.getMessage(),
                    "请确认导出目录可写、磁盘空间充足。");
        }
        log.info("已导出 CSV：{}（{} 行）", file, rows.size());
        return new ExportResult(file, rows.size(), truncated);
    }

    /** 导出为 xlsx（流式写法，十万行不 OOM）。 */
    public ExportResult exportXlsx(TxnQuery query, Path exportDir) {
        List<TxnView> rows = fetchRows(query);
        boolean truncated = isTruncated(query);
        return writeXlsx(query, exportDir, rows, truncated);
    }

    ExportResult writeXlsx(TxnQuery query, Path exportDir, List<TxnView> rows, boolean truncated) {
        Path file = uniqueFile(exportDir, baseName(query), ".xlsx");
        // 只保留 100 行在内存里，其余溢出到临时文件（BR-919）
        try (SXSSFWorkbook workbook = new SXSSFWorkbook(100)) {
            Sheet sheet = workbook.createSheet("账单");
            Row header = sheet.createRow(0);
            for (int index = 0; index < COLUMNS.size(); index++) {
                header.createCell(index).setCellValue(COLUMNS.get(index));
            }
            int rowIndex = 1;
            for (TxnView view : rows) {
                Row row = sheet.createRow(rowIndex++);
                List<String> values = rowOf(view);
                for (int index = 0; index < values.size(); index++) {
                    row.createCell(index).setCellValue(values.get(index));
                }
            }
            try (OutputStream output = Files.newOutputStream(file)) {
                workbook.write(output);
            }
            workbook.dispose();
        } catch (IOException e) {
            throw new BusinessException("导出失败：" + e.getMessage(),
                    "请确认导出目录可写、磁盘空间充足。");
        }
        log.info("已导出 Excel：{}（{} 行）", file, rows.size());
        return new ExportResult(file, rows.size(), truncated);
    }

    /** 某个月的导出（报表页"导出本月"用）。 */
    public static TxnQuery monthQuery(LocalDate anyDayInMonth, TxnQuery.SortField sort,
                                      boolean descending) {
        return rangeQuery(DateRange.ofMonth(anyDayInMonth), sort, descending);
    }

    /** 一段日期的导出。 */
    public static TxnQuery rangeQuery(DateRange range, TxnQuery.SortField sort, boolean descending) {
        return TxnQuery.builder()
                .dateRange(range.from(), range.to())
                .sort(sort == null ? TxnQuery.SortField.TIME : sort, descending)
                .page(1)
                .pageSize(TxnQuery.MAX_PAGE_SIZE)
                .build();
    }

    /** 导出目录（不存在时创建）。 */
    public static void ensureDirectory(Path exportDir) {
        try {
            Files.createDirectories(exportDir);
        } catch (IOException e) {
            throw new BusinessException("无法创建导出目录：" + exportDir,
                    "请检查该位置是否可写。");
        }
    }

    // =====================================================================
    // 内部
    // =====================================================================

    private List<TxnView> fetchRows(TxnQuery query) {
        return txns.fetchAll(query, MAX_ROWS);
    }

    private boolean isTruncated(TxnQuery query) {
        return txns.count(query) > MAX_ROWS;
    }

    /** 一行账单 → 各列文本（顺序与 {@link #COLUMNS} 一致）。 */
    private static List<String> rowOf(TxnView view) {
        List<String> values = new ArrayList<>(COLUMNS.size());
        values.add(Formatters.toDisplay(view.txn().txnTime()));
        values.add(view.txn().txnType().label());
        values.add(view.txn().amountMinor().toPlainString());
        values.add(nullToEmpty(view.accountName()));
        values.add(nullToEmpty(view.targetAccountName()));
        values.add(nullToEmpty(view.categoryPath()));
        values.add(view.txn().memberId() == null ? "" : nullToEmpty(view.memberName()));
        values.add(nullToEmpty(view.txn().remark()));
        values.add(view.txn().source().label());
        values.add(view.txn().status().label());
        values.add(nullToEmpty(view.txn().voidReason()));
        return values;
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }

    /** 用导入时的同一套规则转义：含分隔符 / 引号 / 换行的值加引号，引号翻倍。 */
    static String csvLine(List<String> values) {
        StringBuilder builder = new StringBuilder();
        for (int index = 0; index < values.size(); index++) {
            if (index > 0) {
                builder.append(',');
            }
            builder.append(csvField(values.get(index)));
        }
        builder.append("\r\n");
        return builder.toString();
    }

    static String csvField(String value) {
        String text = value == null ? "" : value;
        boolean needsQuotes = text.contains(",") || text.contains("\"") || text.contains("\n")
                || text.contains("\r") || text.startsWith(" ") || text.endsWith(" ");
        if (!needsQuotes) {
            return text;
        }
        return "\"" + text.replace("\"", "\"\"") + "\"";
    }

    /**
     * 生成不覆盖已有文件的路径（BR-917）。
     *
     * <p>文件名形如 {@code 账单_20260924_0130.csv}；若已存在则追加 {@code _2}、{@code _3}…
     * 无限循环风险为零：序号递增，上限是文件系统的表现，且每轮都会检查。
     */
    static Path uniqueFile(Path dir, String baseName, String extension) {
        ensureDirectory(dir);
        String safeBase = sanitize(baseName);
        Path candidate = dir.resolve(safeBase + extension);
        int index = 2;
        while (Files.exists(candidate)) {
            candidate = dir.resolve(safeBase + "_" + index + extension);
            index++;
        }
        return candidate;
    }

    /** 去掉文件名里不安全的字符（Windows 不允许 {@code \ / : * ? " < > |}）。 */
    static String sanitize(String name) {
        String cleaned = name == null ? "" : name.strip().replaceAll("[\\\\/:*?\"<>|]", "_");
        return cleaned.isEmpty() ? "导出" : cleaned;
    }

    private static String baseName(TxnQuery query) {
        LocalDateTime now = Formatters.now();
        String stamp = String.format("%04d%02d%02d_%02d%02d%02d", now.getYear(), now.getMonthValue(),
                now.getDayOfMonth(), now.getHour(), now.getMinute(), now.getSecond());
        return "账单_" + stamp;
    }

    /** 导出目录下的文件清单（按修改时间倒序，界面显示"最近导出"）。 */
    public static List<Path> recentExports(Path exportDir, int limit) {
        if (!Files.isDirectory(exportDir)) {
            return List.of();
        }
        try (java.util.stream.Stream<Path> stream = Files.list(exportDir)) {
            return stream.filter(Files::isRegularFile)
                    .filter(path -> {
                        String name = path.getFileName().toString().toLowerCase(Locale.ROOT);
                        return name.endsWith(".csv") || name.endsWith(".xlsx");
                    })
                    .sorted((left, right) -> {
                        try {
                            return Files.getLastModifiedTime(right).compareTo(Files.getLastModifiedTime(left));
                        } catch (IOException e) {
                            return 0;
                        }
                    })
                    .limit(Math.max(0, limit))
                    .toList();
        } catch (IOException e) {
            log.debug("读取导出目录失败：{}", e.toString());
            return List.of();
        }
    }

    /** 列名（界面预览表头用）。 */
    public static List<String> columns() {
        return COLUMNS;
    }
}
