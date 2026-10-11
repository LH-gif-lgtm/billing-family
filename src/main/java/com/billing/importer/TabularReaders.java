package com.billing.importer;

import com.billing.domain.SourceFormat;
import com.billing.infra.BusinessException;
import java.nio.file.Path;
import java.util.List;

/**
 * 按文件扩展名选择解析器。
 *
 * <p>扩展名不认识时<b>明确拒绝并给出支持清单</b>，而不是"猜一个解析器试试"——
 * 用 CSV 解析器去读一个 .txt 账单也许能成功，但用错误的解析器读二进制文件只会产生
 * 一堆看不懂的乱码错误行，让用户以为是自己的文件坏了（G-45：错误要说人话）。
 */
public final class TabularReaders {

    /** 自动探测表头行的约定值。 */
    public static final int AUTO_HEADER_ROW = -1;

    private TabularReaders() {
    }

    /** 解析文件；{@code headerRow} 为 {@link #AUTO_HEADER_ROW} 时自动探测表头。 */
    public static TabularSource parse(Path file, int headerRow) {
        SourceFormat format = SourceFormat.ofFileName(file.getFileName().toString());
        if (format == null) {
            throw new BusinessException(
                    String.format("不支持这种文件：「%s」", file.getFileName()),
                    String.format("目前支持 %s（Excel 另存为即可）。", SourceFormat.supportedExtensions()));
        }
        return switch (format) {
            case CSV -> CsvParser.parse(file, headerRow);
            case XLS, XLSX -> ExcelParser.parse(file, headerRow);
        };
    }

    /** 文件格式与支持的扩展名说明（界面提示用）。 */
    public static List<String> supportedFormats() {
        return List.of("Excel 工作簿 .xlsx", "Excel 97-2003 工作簿 .xls", "CSV 文本 .csv");
    }
}
