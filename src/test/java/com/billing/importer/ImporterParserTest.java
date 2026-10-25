package com.billing.importer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.domain.SourceFormat;
import com.billing.infra.BusinessException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.usermodel.XSSFFormulaEvaluator;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * 文件解析测试（TEST_PLAN 的 T-Imp-01 / T-Imp-02 / T-Imp-03 与 BR-914/915）。
 *
 * <p>这些用例看起来"只是解析"，其实是整个导入功能的地基：编码猜错会把中文分类读成乱码，
 * 分隔符猜错会把整行塞进一列，两者都会让用户在预览页看到满屏错误却不知道自己的文件哪里不对。
 */
class ImporterParserTest {

    @TempDir
    Path temp;

    // ================= T-Imp-01：编码探测 =================

    @Test
    @DisplayName("T-Imp-01：UTF-8 / UTF-8 BOM / GBK 三种编码都能正确读出中文")
    void detectsEncodings() throws Exception {
        String text = "日期,金额,备注\n2026-09-15,68.00,买菜\n";

        CsvParser plain = CsvParser.parse(write("plain.csv", text.getBytes("UTF-8")), 0);
        CsvParser bom = CsvParser.parse(
                write("bom.csv", concat(new byte[] {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF},
                        text.getBytes("UTF-8"))), 0);
        CsvParser gbk = CsvParser.parse(write("gbk.csv", text.getBytes("GBK")), 0);

        for (CsvParser parser : List.of(plain, bom, gbk)) {
            assertEquals("买菜", parser.rows().get(0).cell(2), "中文备注必须正确读出");
            assertEquals("日期", parser.headers().get(0));
        }
        assertEquals("UTF-8", plain.charset().name());
        assertEquals("UTF-8", bom.charset().name());
        assertEquals("GBK", gbk.charset().name());
        assertTrue(bom.notes().stream().anyMatch(note -> note.contains("BOM")),
                "跳过 BOM 这件事应当告诉用户");
        assertTrue(gbk.notes().stream().anyMatch(note -> note.contains("GBK")),
                "按 GBK 解码这件事应当告诉用户");
    }

    // ================= T-Imp-02：分隔符探测 =================

    @Test
    @DisplayName("T-Imp-02：逗号 / 分号 / 制表符三种分隔符都能识别")
    void detectsDelimiters() {
        assertEquals(3, CsvParser.parseText("a.csv", "日期,金额,备注\n2026-09-15,68,买菜\n", 0)
                .headers().size());
        assertEquals(';', CsvParser.parseText("a.csv", "日期;金额;备注\n2026-09-15;68;买菜\n", 0)
                .delimiter());
        assertEquals('\t', CsvParser.parseText("a.csv", "日期\t金额\t备注\n2026-09-15\t68\t买菜\n", 0)
                .delimiter());
    }

    @Test
    @DisplayName("T-Imp-02b：表头里的逗号不会把分隔符带偏（用多行一致性判定）")
    void delimiterDetectionIgnoresHeaderNoise() {
        String text = "日期,金额（元，含税）,备注\n2026-09-15,68,买菜\n2026-09-16,12,早餐\n";

        CsvParser parser = CsvParser.parseText("a.csv", text, 0);

        assertEquals(',', parser.delimiter(), "应当按整列一致性判断，而不是只看表头那一行");
        assertEquals(3, parser.headers().size(), "带逗号的表头仍然只是一列");
    }

    // ================= 引号与换行 =================

    @Test
    @DisplayName("引号内的分隔符与换行不会把一行拆开")
    void quotedFieldsSurviveDelimitersAndNewlines() {
        String text = "日期,金额,备注\n2026-09-15,68,\"买菜,含水果\"\n2026-09-16,12,\"第一行\n第二行\"\n";

        CsvParser parser = CsvParser.parseText("a.csv", text, 0);

        assertEquals(2, parser.rows().size(), "引号里的换行不产生新的一行");
        assertEquals("买菜,含水果", parser.rows().get(0).cell(2));
        assertEquals("第一行\n第二行", parser.rows().get(1).cell(2));
    }

    @Test
    @DisplayName("引号内的两个引号表示一个引号（CSV 标准转义）")
    void doubledQuotesMeanOneQuote() {
        CsvParser parser = CsvParser.parseText("a.csv", "日期,备注\n2026-09-15,\"他说\"\"好\"\"\"\n", 0);
        assertEquals("他说\"好\"", parser.rows().get(0).cell(1));
    }

    // ================= 表头探测 =================

    @Test
    @DisplayName("表头不在第一行时能自动找到（银行导出常有标题与说明行）")
    void detectsHeaderRowBelowPreamble() throws Exception {
        String text = """
                账户交易明细
                导出时间：2026-09-20 10:00:00

                交易日期,交易金额,摘要
                2026-09-15,68.00,买菜
                """;

        CsvParser parser = CsvParser.parse(write("bank.csv", text.getBytes("UTF-8")),
                TabularReaders.AUTO_HEADER_ROW);
        ExcelParser excel = ExcelParser.parse(writeSampleWorkbook(), TabularReaders.AUTO_HEADER_ROW);

        assertEquals("交易日期", parser.headers().get(0), "应当跳过前导说明行");
        assertEquals("买菜", parser.rows().get(0).cell(2));
        assertEquals("日期", excel.headers().get(0), "Excel 同样支持自动探测");
        assertTrue(excel.notes().get(0).contains("工作表"), excel.notes().toString());
    }

    @Test
    @DisplayName("E-24：损坏/加密的文件给出可读报错，而不是抛出一串解析器内部异常")
    void brokenExcelFileGivesReadableError() throws Exception {
        // 一个扩展名是 xlsx、内容却是随机字节的文件（下载中断或被加密的常见形态）
        Path file = write("broken.xlsx", new byte[] {0x50, 0x4B, 0x03, 0x04, 0x00, 0x01, 0x02});

        BusinessException failure = assertThrows(BusinessException.class,
                () -> ExcelParser.parse(file, TabularReaders.AUTO_HEADER_ROW));

        assertTrue(failure.getMessage().contains("Excel") || failure.getMessage().contains("读取"),
                failure.getMessage());
        assertFalse(failure.getMessage().contains("Exception"), "报错里不该出现异常类名");
        assertTrue(failure.suggestions().get(0).contains("另存为"), failure.suggestions().toString());
    }

    // ================= 不支持的格式 =================

    @Test
    @DisplayName("扩展名不认识时明确拒绝，并给出支持的格式清单")
    void rejectsUnknownFormat() throws Exception {
        Path file = write("data.txt", "日期,金额\n".getBytes("UTF-8"));

        BusinessException failure = assertThrows(BusinessException.class,
                () -> TabularReaders.parse(file, 0));

        assertTrue(failure.getMessage().contains("不支持"), failure.getMessage());
        assertTrue(failure.suggestions().get(0).contains(".xlsx"), failure.suggestions().toString());
    }

    // ================= T-Imp-03 相关：Excel 细节 =================

    @Test
    @DisplayName("BR-915：Excel 日期统一成 yyyy-MM-dd，公式只取缓存值，合并单元格按左上角展开")
    void excelDatesFormulasAndMergedCells() throws Exception {
        Path file = writeExcelWithFormulaAndMerge();

        // 这个工作簿第 1 行是标题、第 2 行才是列名，因此用自动探测
        ExcelParser parser = ExcelParser.parse(file, TabularReaders.AUTO_HEADER_ROW);

        assertEquals(SourceFormat.XLSX, parser.format());
        TabularRow first = parser.rows().get(0);
        assertEquals("2026-09-15", first.cell(0), "日期单元格应当统一成 yyyy-MM-dd");
        assertEquals("68.5", first.cell(1).replace(".50", ".5"));
        assertEquals("137", first.cell(2), "公式列取的是缓存值（=B3*2，68.5×2），而不是公式文本");

        TabularRow second = parser.rows().get(1);
        assertEquals("现金", second.cell(3), "纵向合并的账户列应当逐行展开");
        assertEquals("现金", first.cell(3));
    }

    @Test
    @DisplayName("空行与行号：数据行保留文件里的真实行号")
    void rowNumbersMatchTheFile() throws Exception {
        String text = "日期,金额,备注\n2026-09-15,68,买菜\n\n2026-09-16,12,早餐\n";

        CsvParser parser = CsvParser.parse(write("gaps.csv", text.getBytes("UTF-8")), 0);

        assertEquals(3, parser.rows().size(), "空行也算一行，否则行号会对不上");
        assertEquals(2, parser.rows().get(0).rowNumber());
        assertEquals(4, parser.rows().get(2).rowNumber(), "第 4 行就是文件里的第 4 行");
        assertTrue(parser.rows().get(1).isBlank());
    }

    // ================= 夹具 =================

    private Path write(String name, byte[] bytes) throws Exception {
        Path file = temp.resolve(name);
        Files.write(file, bytes);
        return file;
    }

    private static byte[] concat(byte[] prefix, byte[] body) {
        byte[] all = new byte[prefix.length + body.length];
        System.arraycopy(prefix, 0, all, 0, prefix.length);
        System.arraycopy(body, 0, all, prefix.length, body.length);
        return all;
    }

    /** 生成一个含标题行、日期、公式与合并单元格的工作簿。 */
    private Path writeExcelWithFormulaAndMerge() throws Exception {
        Path file = temp.resolve("formula.xlsx");
        try (Workbook workbook = new XSSFWorkbook()) {
            Sheet sheet = workbook.createSheet("明细");
            Row title = sheet.createRow(0);
            title.createCell(0).setCellValue("账户交易明细");

            Row header = sheet.createRow(1);
            header.createCell(0).setCellValue("日期");
            header.createCell(1).setCellValue("金额");
            header.createCell(2).setCellValue("双倍");
            header.createCell(3).setCellValue("账户");

            Row first = sheet.createRow(2);
            first.createCell(0).setCellValue(java.time.LocalDate.of(2026, 9, 15));
            first.createCell(1).setCellValue(68.5);
            first.createCell(2).setCellFormula("B3*2");
            first.createCell(3).setCellValue("现金");

            Row second = sheet.createRow(3);
            second.createCell(0).setCellValue(java.time.LocalDate.of(2026, 9, 16));
            second.createCell(1).setCellValue(12);
            second.createCell(2).setCellFormula("B4*2");

            // 账户列纵向合并（第 3~4 行）
            sheet.addMergedRegion(new CellRangeAddress(2, 3, 3, 3));
            CellStyle dateStyle = workbook.createCellStyle();
            dateStyle.setDataFormat(workbook.createDataFormat().getFormat("yyyy-mm-dd"));
            first.getCell(0).setCellStyle(dateStyle);
            second.getCell(0).setCellStyle(dateStyle);

            // 求值一次，让公式的缓存值被写进文件（读的时候我们不求值，只读缓存）
            XSSFFormulaEvaluator.evaluateAllFormulaCells((XSSFWorkbook) workbook);
            try (OutputStream out = Files.newOutputStream(file)) {
                workbook.write(out);
            }
        }
        return file;
    }

    /** 写一个样例工作簿（表头探测用）。 */
    private Path writeSampleWorkbook() throws Exception {
        Path file = temp.resolve("sample.xlsx");
        try (Workbook workbook = new XSSFWorkbook()) {
            Sheet sheet = workbook.createSheet("账单");
            Row header = sheet.createRow(0);
            header.createCell(0).setCellValue("日期");
            header.createCell(1).setCellValue("金额");
            Row row = sheet.createRow(1);
            row.createCell(0).setCellValue(java.time.LocalDate.of(2026, 9, 15));
            row.createCell(1).setCellValue(68);
            try (OutputStream out = Files.newOutputStream(file)) {
                workbook.write(out);
            }
        }
        return file;
    }

    @Test
    @DisplayName("导入日期：不存在的日期必须报错，**不能**被悄悄改成另一个日期（SMART 解析的坑）")
    void impossibleDatesAreRejectedNotSilentlyAdjusted() {
        // Java 默认的 SMART 解析会把 2026-02-30 变成 2026-02-28 并成功返回——
        // 于是导入进来的账目日期与原始文件不一致，用户完全不会察觉。
        // 本项目的底线是"绝不替用户改数据"，因此这类日期必须当成错误。
        for (String text : new String[] {"2026-02-30", "2026-04-31", "2027-02-29"}) {
            RowValues.DateResult result = RowValues.parseDate(text, null);
            assertFalse(result.isOk(),
                    "「" + text + "」不存在，必须报错而不是返回一个改过的日期");
            assertTrue(result.error().contains("不存在"),
                    "提示要说清是「那一天不存在」，而不是笼统的无法识别，实际：" + result.error());
        }

        // 闰年的 2 月 29 日是合法日期，不能被误伤
        assertTrue(RowValues.parseDate("2028-02-29", null).isOk(), "2028 是闰年，2-29 合法");
        // 正常日期与带时间的写法照旧可用
        assertTrue(RowValues.parseDate("2026-09-15", null).isOk());
        assertTrue(RowValues.parseDate("2026-09-15 12:30", null).isOk());
        assertTrue(RowValues.parseDate("2026/9/5", null).isOk(), "不补零的写法仍然可用");
        assertTrue(RowValues.parseDate("2026年9月15日", null).isOk(), "中文写法仍然可用");
    }

    @Test
    @DisplayName("导入日期：用户自定义格式同样严格（2026-02-30 按 yyyy-MM-dd 解析也必须报错）")
    void userPatternIsStrictToo() {
        RowValues.DateResult result = RowValues.parseDate("2026-02-30", "yyyy-MM-dd");
        assertFalse(result.isOk(), "自定义格式也不能把不存在的日期改成 28 号");
        assertTrue(RowValues.parseDate("2026-02-28", "yyyy-MM-dd").isOk());
    }

    // ================= E0 依赖升级回归：commons-compress 1.25.0 → 1.26.2 =================

    @Test
    @DisplayName("E0 回归：POI 在升级后的 commons-compress 上仍能正常写出并读回 xlsx")
    void generatedXlsxRoundTripsOnUpgradedCompress() throws Exception {
        Path file = temp.resolve("compress-upgrade-roundtrip.xlsx");
        try (Workbook workbook = new XSSFWorkbook()) {
            Sheet sheet = workbook.createSheet("账单");
            Row header = sheet.createRow(0);
            header.createCell(0).setCellValue("日期");
            header.createCell(1).setCellValue("金额");
            header.createCell(2).setCellValue("备注");
            Row data = sheet.createRow(1);
            data.createCell(0).setCellValue("2026-09-15");
            data.createCell(1).setCellValue(68);
            data.createCell(2).setCellValue("升级回归");
            try (OutputStream out = Files.newOutputStream(file)) {
                workbook.write(out);
            }
        }

        ExcelParser parser = ExcelParser.parse(file, -1);

        assertEquals(1, parser.rows().size(), "压缩包读回：一行数据");
        assertEquals("升级回归", parser.rows().getFirst().cell(2), "中文备注原样读回");
    }

    @Test
    @DisplayName("E0 回归：损坏 / 截断的 xlsx 必须被优雅拒绝，不得挂死或抛裸异常")
    void corruptAndTruncatedXlsxAreRejectedGracefully() throws Exception {
        Path randomBytes = temp.resolve("not-an-xlsx.xlsx");
        // ZIP 魔数开头 + 随机内容：模拟"改了扩展名的非账单文件"
        byte[] zipMagic = new byte[1024];
        zipMagic[0] = 'P';
        zipMagic[1] = 'K';
        new java.security.SecureRandom().nextBytes(zipMagic);
        Files.write(randomBytes, zipMagic);
        BusinessException rejected = assertThrows(BusinessException.class,
                () -> ExcelParser.parse(randomBytes, -1));
        assertTrue(rejected.getMessage().contains("不是有效的 Excel")
                        || rejected.getMessage().contains("读取 Excel 失败"),
                "随机内容要给出明确的业务提示，实际：" + rejected.getMessage());

        Path truncated = temp.resolve("truncated.xlsx");
        try (Workbook workbook = new XSSFWorkbook()) {
            workbook.createSheet("账单").createRow(0).createCell(0).setCellValue("日期");
            try (OutputStream out = Files.newOutputStream(truncated)) {
                workbook.write(out);
            }
        }
        byte[] full = Files.readAllBytes(truncated);
        Files.write(truncated, java.util.Arrays.copyOf(full, full.length - 64),
                java.nio.file.StandardOpenOption.TRUNCATE_EXISTING);
        BusinessException cut = assertThrows(BusinessException.class,
                () -> ExcelParser.parse(truncated, -1));
        assertTrue(cut.getMessage().contains("不是有效的 Excel")
                        || cut.getMessage().contains("读取 Excel 失败"),
                "截断文件同样走业务异常，实际：" + cut.getMessage());
    }
}
