package com.billing.importer;

import com.billing.domain.SourceFormat;
import com.billing.infra.BusinessException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.DateUtil;
import org.apache.poi.ss.usermodel.FormulaError;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.apache.poi.ss.util.CellRangeAddress;

/**
 * Excel 解析（.xlsx 与 .xls 共用一套代码，BR-915）。
 *
 * <h2>三条刻意的处理</h2>
 * <ol>
 *   <li><b>公式只取缓存值，绝不执行</b>：{@code DataFormatter.formatCellValue(cell)} 在不传求值器时
 *       返回的就是工作簿里保存的缓存结果。这样既安全（不执行文件里带的公式），
 *       又可预期（结果与用户在 Excel 里看到的一致，不会因为本机公式实现不同而变）。</li>
 *   <li><b>合并单元格按左上角取值</b>：账单表里"账户"这类列常常纵向合并，只有第一个格子有值。
 *       不处理的话，第 2 行往下的账户都是空的。这里把每个合并区域左上角的值填满整个区域。</li>
 *   <li><b>日期按 {@code yyyy-MM-dd HH:mm:ss} 文本化</b>：不依赖单元格的显示格式
 *       （那会随文件与区域设置变化，出现 {@code 9/15/26} 这种没法解析的写法），
 *       而是直接读单元格的日期值再统一格式化。</li>
 * </ol>
 *
 * <p>只读第一个工作表：家庭账单导出一份文件一个表，让用户选择工作表是多余的复杂度。
 */
public final class ExcelParser implements TabularSource {

    private final SourceFormat format;
    private final String sheetName;
    private final List<String> headers;
    private final List<TabularRow> rows;
    private final List<String> notes;

    private ExcelParser(SourceFormat format, String sheetName, List<String> headers,
                        List<TabularRow> rows, List<String> notes) {
        this.format = format;
        this.sheetName = sheetName;
        this.headers = headers;
        this.rows = rows;
        this.notes = notes;
    }

    /** 解析 Excel 文件；{@code headerRow} 为负数时自动探测表头行。 */
    public static ExcelParser parse(Path file, int headerRow) {
        SourceFormat format = SourceFormat.ofFileName(file.getFileName().toString());
        if (format != SourceFormat.XLSX && format != SourceFormat.XLS) {
            format = SourceFormat.XLSX;
        }
        try (InputStream input = Files.newInputStream(file);
             Workbook workbook = WorkbookFactory.create(input)) {
            if (workbook.getNumberOfSheets() == 0) {
                throw new BusinessException("这个 Excel 文件里没有任何工作表。",
                        "请确认选择的是账单表格文件。");
            }
            Sheet sheet = workbook.getSheetAt(0);
            List<List<String>> records = readRecords(sheet);
            if (records.isEmpty()) {
                throw new BusinessException("这个工作表里没有内容。", "请确认第一张表就是账单表格。");
            }
            int header = headerRow >= 0 ? headerRow : TableHeaders.detect(records);
            List<String> notes = new ArrayList<>();
            notes.add(String.format("工作表：%s", sheet.getSheetName()));
            if (headerRow < 0) {
                notes.add(String.format("已自动识别表头在第 %d 行", header + 1));
            }
            return build(format, sheet, records, header, notes);
        } catch (IOException e) {
            throw new BusinessException("读取 Excel 失败：" + e.getMessage(),
                    "请确认文件没有被 Excel 占用，且没有损坏。");
        } catch (RuntimeException e) {
            if (e instanceof BusinessException business) {
                throw business;
            }
            throw new BusinessException("这个文件不是有效的 Excel 文件。",
                    "如果是 .xls 的老格式，请用 Excel 另存为 .xlsx 后再试一次。");
        }
    }

    private static ExcelParser build(SourceFormat format, Sheet sheet, List<List<String>> records,
                                     int headerRow, List<String> notes) {
        List<String> headerCells = headerRow < records.size() ? records.get(headerRow) : List.of();
        List<TabularRow> rows = new ArrayList<>();
        for (int index = headerRow + 1; index < records.size(); index++) {
            // Excel 的行号天然是从 1 开始的，直接用下标 +1，与用户在 Excel 里看到的一致
            rows.add(new TabularRow(index + 1, records.get(index)));
        }
        return new ExcelParser(format, sheet.getSheetName(), headerCells, rows, notes);
    }

    /** 把工作表读成"每行一组文本"，同时展开合并单元格。 */
    private static List<List<String>> readRecords(Sheet sheet) {
        DataFormatter formatter = new DataFormatter();
        Map<String, String> mergedValues = mergedCellValues(sheet, formatter);
        // 每行都补到"整表最宽"：否则某行右边的空格子不会被读到，
        // 而合并单元格的值恰恰常常落在这些"某行没有的列"上（纵向合并的账户列就是典型）
        int width = sheetWidth(sheet);
        List<List<String>> records = new ArrayList<>();
        int lastRow = sheet.getLastRowNum();
        for (int rowIndex = sheet.getFirstRowNum(); rowIndex <= lastRow; rowIndex++) {
            Row row = sheet.getRow(rowIndex);
            if (row == null) {
                records.add(blankRow(width));
                continue;
            }
            List<String> cells = new ArrayList<>();
            for (int cellIndex = 0; cellIndex < width; cellIndex++) {
                String merged = mergedValues.get(rowIndex + ":" + cellIndex);
                if (merged != null) {
                    cells.add(merged);
                    continue;
                }
                Cell cell = row.getCell(cellIndex);
                cells.add(cell == null ? "" : textOf(cell, formatter));
            }
            records.add(cells);
        }
        return records;
    }

    /** 整表宽度：所有行的最大列数，以及所有合并区域覆盖到的最右列。 */
    private static int sheetWidth(Sheet sheet) {
        int width = 0;
        for (int rowIndex = sheet.getFirstRowNum(); rowIndex <= sheet.getLastRowNum(); rowIndex++) {
            Row row = sheet.getRow(rowIndex);
            if (row != null) {
                width = Math.max(width, row.getLastCellNum());
            }
        }
        for (int index = 0; index < sheet.getNumMergedRegions(); index++) {
            width = Math.max(width, sheet.getMergedRegion(index).getLastColumn() + 1);
        }
        return Math.max(width, 0);
    }

    private static List<String> blankRow(int width) {
        List<String> cells = new ArrayList<>(width);
        for (int index = 0; index < width; index++) {
            cells.add("");
        }
        return cells;
    }

    /** 合并区域：把左上角的值填满整个区域（否则纵向合并的列只有第一行有值）。 */
    private static Map<String, String> mergedCellValues(Sheet sheet, DataFormatter formatter) {
        Map<String, String> values = new HashMap<>();
        for (int index = 0; index < sheet.getNumMergedRegions(); index++) {
            CellRangeAddress region = sheet.getMergedRegion(index);
            Row firstRow = sheet.getRow(region.getFirstRow());
            if (firstRow == null) {
                continue;
            }
            Cell first = firstRow.getCell(region.getFirstColumn());
            if (first == null) {
                continue;
            }
            String value = textOf(first, formatter);
            for (int rowIndex = region.getFirstRow(); rowIndex <= region.getLastRow(); rowIndex++) {
                for (int columnIndex = region.getFirstColumn();
                        columnIndex <= region.getLastColumn(); columnIndex++) {
                    values.put(rowIndex + ":" + columnIndex, value);
                }
            }
        }
        return values;
    }

    /**
     * 单元格 → 文本；日期统一成 {@code yyyy-MM-dd} 或 {@code yyyy-MM-dd HH:mm:ss}。
     *
     * <p><b>公式单元格必须自己按缓存值类型取值</b>：{@code DataFormatter.formatCellValue(cell)}
     * 在没有传求值器时，对"缓存结果是数字"的公式单元格返回的是<b>公式本身</b>
     * （例如 {@code B3*2}），而不是缓存结果。这既不是用户想要的值，也说明不能依赖它。
     * 因此这里按 {@code getCachedFormulaResultType()} 分支，用对应的取值方法读缓存结果——
     * 全程不求值（BR-915：绝不执行文件里带的公式）。
     */
    private static String textOf(Cell cell, DataFormatter formatter) {
        if (cell.getCellType() == CellType.FORMULA) {
            return cachedValueOf(cell);
        }
        if (cell.getCellType() == CellType.NUMERIC) {
            return numberOrDate(cell, formatter);
        }
        if (cell.getCellType() == CellType.ERROR) {
            return errorText(cell);
        }
        return cell.toString().strip();
    }

    /** 公式单元格的缓存结果（不求值）。 */
    private static String cachedValueOf(Cell cell) {
        switch (cell.getCachedFormulaResultType()) {
            case STRING:
                return cell.getStringCellValue().strip();
            case BOOLEAN:
                return String.valueOf(cell.getBooleanCellValue());
            case NUMERIC:
                return rawNumberOrDate(cell);
            default:
                // 错误值（#DIV/0! 等）与空值：留空，让校验层给出"这一行金额为空"的提示
                return "";
        }
    }

    private static String numberOrDate(Cell cell, DataFormatter formatter) {
        if (DateUtil.isCellDateFormatted(cell)) {
            return formatDate(cell.getLocalDateTimeCellValue());
        }
        // 数字：交给 DataFormatter（尊重单元格格式，例如保留两位小数），但去掉千分位
        return formatter.formatCellValue(cell).replace(",", "").strip();
    }

    /**
     * 缓存值是数字时的取值：按<b>存储值</b>输出，不套用显示格式。
     * 因为"显示格式"要经过格式化器，而格式化器对公式单元格会回头去要公式文本。
     */
    private static String rawNumberOrDate(Cell cell) {
        if (DateUtil.isCellDateFormatted(cell)) {
            return formatDate(DateUtil.getLocalDateTime(cell.getNumericCellValue()));
        }
        return new java.math.BigDecimal(Double.toString(cell.getNumericCellValue()))
                .stripTrailingZeros().toPlainString();
    }

    private static String formatDate(java.time.LocalDateTime dateTime) {
        return dateTime.toLocalTime().equals(java.time.LocalTime.MIDNIGHT)
                ? dateTime.toLocalDate().toString()
                : dateTime.format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
    }

    private static String errorText(Cell cell) {
        try {
            return FormulaError.forInt(cell.getErrorCellValue()).getString();
        } catch (RuntimeException e) {
            return "";
        }
    }

    @Override
    public SourceFormat format() {
        return format;
    }

    @Override
    public List<String> headers() {
        return headers;
    }

    @Override
    public List<TabularRow> rows() {
        return rows;
    }

    @Override
    public List<String> notes() {
        return notes;
    }

    public String sheetName() {
        return sheetName;
    }
}
