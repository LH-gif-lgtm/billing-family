package com.billing.domain;

/**
 * 导入文件的格式（与 {@code import_batch.source_format} / {@code import_profile.source_format} 一致）。
 *
 * <p>格式决定了用哪个解析器：CSV 需要自己探测编码与分隔符（BR-914），
 * Excel 需要处理公式缓存值与合并单元格（BR-915）。
 */
public enum SourceFormat {

    XLSX("Excel (.xlsx)", ".xlsx"),
    XLS("Excel 97-2003 (.xls)", ".xls"),
    CSV("CSV / 文本 (.csv)", ".csv");

    private final String label;
    private final String extension;

    SourceFormat(String label, String extension) {
        this.label = label;
        this.extension = extension;
    }

    public String label() {
        return label;
    }

    public String extension() {
        return extension;
    }

    public String dbValue() {
        return name();
    }

    public static SourceFormat fromDb(String value) {
        return EnumValues.parse(SourceFormat.class, value, "导入文件格式");
    }

    /**
     * 按扩展名判断格式（不区分大小写）。
     *
     * @return 无法识别时返回 null——由调用方给出"只支持 .xlsx / .xls / .csv"这类可读提示
     */
    public static SourceFormat ofFileName(String fileName) {
        if (fileName == null) {
            return null;
        }
        String lower = fileName.toLowerCase(java.util.Locale.ROOT);
        for (SourceFormat format : values()) {
            if (lower.endsWith(format.extension)) {
                return format;
            }
        }
        return null;
    }

    /** 支持的扩展名清单（错误提示里直接给出）。 */
    public static String supportedExtensions() {
        return ".xlsx / .xls / .csv";
    }
}
