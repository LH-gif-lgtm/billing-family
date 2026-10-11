package com.billing.importer;

import com.billing.domain.SourceFormat;
import com.billing.infra.BusinessException;
import java.io.IOException;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * CSV / 文本解析（BR-914）。
 *
 * <h2>编码探测：为什么不能假定 UTF-8</h2>
 * 国内家庭的账单导出里 <b>GBK 仍然很常见</b>（尤其是老版本 Excel 另存的 CSV）。
 * 用 UTF-8 去读 GBK 文件不会抛异常，只会把"餐饮"读成乱码——而乱码的分类名会在导入时
 * 全部变成"分类不存在"，用户看到的是"我的文件明明没问题，为什么全是错误"。
 * 因此：有 BOM 按 BOM；没有 BOM 就先用严格模式试 UTF-8（遇到非法字节序列立刻失败），
 * 失败再按 GBK 读。严格模式是关键——宽容模式会把坏字节替换成 `?` 而"成功"解码。
 *
 * <h2>分隔符探测</h2>
 * 统计前若干行里逗号 / 分号 / 制表符的出现次数（<b>引号内的不算</b>），取最稳定（各行计数一致）
 * 且最多的那个。只看第一行是不够的：表头里带逗号的"金额（元，含税）"会把第一行投给逗号。
 */
public final class CsvParser implements TabularSource {

    /** 一次读取的字节上限：家庭账单文件远小于它，超过就拒绝，避免误选了一个巨大文件。 */
    private static final long MAX_BYTES = 64L * 1024 * 1024;

    private static final List<Character> CANDIDATE_DELIMITERS = List.of(',', ';', '\t', '|');

    private final String fileName;
    private final Charset charset;
    private final char delimiter;
    private final List<String> notes;
    private final List<String> headers;
    private final List<TabularRow> rows;

    private CsvParser(String fileName, Charset charset, char delimiter, List<String> notes,
                      List<String> headers, List<TabularRow> rows) {
        this.fileName = fileName;
        this.charset = charset;
        this.delimiter = delimiter;
        this.notes = notes;
        this.headers = headers;
        this.rows = rows;
    }

    /** 解析一个 CSV 文件；{@code headerRow} 为负数时自动探测表头行。 */
    public static CsvParser parse(Path file, int headerRow) {
        if (!Files.isRegularFile(file)) {
            throw new BusinessException("找不到这个文件：" + file.getFileName(),
                    "请确认文件还在原来的位置，或者重新选择一次。");
        }
        try {
            long size = Files.size(file);
            if (size > MAX_BYTES) {
                throw new BusinessException(
                        String.format("文件太大了（%d MB），超过 64 MB 的文本文件不适合直接导入。",
                                size / (1024 * 1024)),
                        "建议先用 Excel 拆分，或另存为 .xlsx 后再导入。");
            }
            byte[] bytes = Files.readAllBytes(file);
            Decoded decoded = decode(bytes);
            char delimiter = detectDelimiter(decoded.text);
            List<List<String>> records = splitRecords(decoded.text, delimiter);
            int header = headerRow >= 0 ? headerRow : TableHeaders.detect(records);
            List<String> notes = new ArrayList<>(decoded.notes);
            if (headerRow < 0) {
                notes.add(String.format("已自动识别表头在第 %d 行", header + 1));
            }
            return build(file.getFileName().toString(), decoded.charset, delimiter, notes,
                    header, records);
        } catch (IOException e) {
            throw new BusinessException("读取文件失败：" + e.getMessage(),
                    "请确认文件没有被其他程序占用（例如 Excel 正打开着它）。");
        }
    }

    /** 供测试直接构造文本内容（不落盘）。 */
    public static CsvParser parseText(String fileName, String text, int headerRow) {
        char delimiter = detectDelimiter(text);
        return build(fileName, StandardCharsets.UTF_8, delimiter, List.of(),
                headerRow, splitRecords(text, delimiter));
    }

    private static CsvParser build(String fileName, Charset charset, char delimiter,
                                   List<String> notes, int headerRow, List<List<String>> records) {
        if (records.isEmpty()) {
            throw new BusinessException("这个文件里没有任何内容。", "请确认选择的是账单表格文件。");
        }
        List<String> headerCells = headerRow < records.size()
                ? records.get(headerRow) : List.of();
        List<String> headerLineNumbers = new ArrayList<>();
        for (int i = 0; i < headerCells.size(); i++) {
            headerLineNumbers.add(headerCells.get(i));
        }
        List<TabularRow> rows = new ArrayList<>();
        for (int index = headerRow + 1; index < records.size(); index++) {
            // 文本里的"第几条记录"与"第几行"在带换行的单元格里会不同，因此行号按记录序号算，
            // 并在此说明：这是文件里可数的第 N 行（不含表头之前的行）。
            rows.add(new TabularRow(index + 1, records.get(index)));
        }
        return new CsvParser(fileName, charset, delimiter, notes, headerCells, rows);
    }

    @Override
    public SourceFormat format() {
        return SourceFormat.CSV;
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
        List<String> all = new ArrayList<>(notes);
        all.add(String.format("编码：%s，分隔符：%s", charset.name(), describeDelimiter(delimiter)));
        return all;
    }

    public Charset charset() {
        return charset;
    }

    public char delimiter() {
        return delimiter;
    }

    public String fileName() {
        return fileName;
    }

    // =====================================================================
    // 编码
    // =====================================================================

    /** 解码结果：文本 + 实际使用的编码 + 给用户看的说明。 */
    private record Decoded(String text, Charset charset, List<String> notes) {
    }

    private static Decoded decode(byte[] bytes) {
        if (bytes.length == 0) {
            return new Decoded("", StandardCharsets.UTF_8, List.of());
        }
        if (bytes.length >= 3 && (bytes[0] & 0xFF) == 0xEF && (bytes[1] & 0xFF) == 0xBB
                && (bytes[2] & 0xFF) == 0xBF) {
            return new Decoded(new String(bytes, 3, bytes.length - 3, StandardCharsets.UTF_8),
                    StandardCharsets.UTF_8, List.of("检测到 UTF-8 BOM，已自动跳过"));
        }
        String utf8 = tryStrictDecode(bytes, StandardCharsets.UTF_8);
        if (utf8 != null) {
            return new Decoded(utf8, StandardCharsets.UTF_8, List.of());
        }
        String gbk = tryStrictDecode(bytes, gbkCharset());
        if (gbk != null) {
            return new Decoded(gbk, gbkCharset(), List.of("不是有效的 UTF-8，已按 GBK 解码"));
        }
        // 两种都失败：按 UTF-8 容错解码，让用户看到内容并自行判断（总比直接拒绝有用）
        return new Decoded(new String(bytes, StandardCharsets.UTF_8), StandardCharsets.UTF_8,
                List.of("无法确定文件编码，已尽力解码；如出现乱码请另存为 UTF-8 后重试"));
    }

    /** 严格解码：遇到非法字节序列返回 null（而不是替换成问号）。 */
    private static String tryStrictDecode(byte[] bytes, Charset charset) {
        try {
            return charset.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(java.nio.ByteBuffer.wrap(bytes))
                    .toString();
        } catch (CharacterCodingException e) {
            return null;
        }
    }

    private static Charset gbkCharset() {
        return Charset.forName(java.nio.charset.Charset.isSupported("GBK") ? "GBK" : "ISO-8859-1");
    }

    // =====================================================================
    // 分隔符
    // =====================================================================

    private static char detectDelimiter(String text) {
        List<String> lines = sampleLines(text);
        char best = ',';
        int bestScore = -1;
        for (char candidate : CANDIDATE_DELIMITERS) {
            int score = scoreDelimiter(lines, candidate);
            if (score > bestScore) {
                bestScore = score;
                best = candidate;
            }
        }
        return best;
    }

    /** 取前若干条非空行做样本（引号内的换行会让"行"不等于"记录"，这里只看前几行足够）。 */
    private static List<String> sampleLines(String text) {
        List<String> lines = new ArrayList<>();
        for (String line : text.split("\\R", -1)) {
            if (!line.isBlank()) {
                lines.add(line);
            }
            if (lines.size() >= 12) {
                break;
            }
        }
        return lines;
    }

    /**
     * 给某个分隔符打分：每行该分隔符的出现次数（忽略引号内的）。
     *
     * <p>分数 = 最小出现次数 × 2 + 出现次数一致的行的比例。
     * 取"最小值"而不是"总数"是为了抵制"某一行恰好有很多逗号"的干扰；
     * 一致性加分是因为正确的分隔符在每一行的出现次数通常相同。
     */
    private static int scoreDelimiter(List<String> lines, char delimiter) {
        if (lines.isEmpty()) {
            return 0;
        }
        int min = Integer.MAX_VALUE;
        java.util.Map<Integer, Integer> frequency = new java.util.HashMap<>();
        for (String line : lines) {
            int count = countOutsideQuotes(line, delimiter);
            min = Math.min(min, count);
            frequency.merge(count, 1, Integer::sum);
        }
        if (min <= 0) {
            return 0;
        }
        int mostCommon = frequency.values().stream().mapToInt(Integer::intValue).max().orElse(0);
        return min * 2 + mostCommon;
    }

    private static int countOutsideQuotes(String line, char delimiter) {
        int count = 0;
        boolean inQuotes = false;
        for (int i = 0; i < line.length(); i++) {
            char ch = line.charAt(i);
            if (ch == '"') {
                inQuotes = !inQuotes;
            } else if (ch == delimiter && !inQuotes) {
                count++;
            }
        }
        return count;
    }

    static String describeDelimiter(char delimiter) {
        return switch (delimiter) {
            case ',' -> "逗号";
            case ';' -> "分号";
            case '\t' -> "制表符";
            case '|' -> "竖线";
            default -> String.valueOf(delimiter);
        };
    }

    // =====================================================================
    // 记录切分
    // =====================================================================

    /**
     * 切分成记录（正确处理引号内的分隔符与换行、以及 {@code ""} 表示的一个引号）。
     *
     * <p>手写而不是用现成库：这段逻辑只有三十行，而"引号里带换行的单元格"这种边界
     * 恰恰是导入功能最容易出错的地方，写成自己的代码才能用测试逐条钉死。
     */
    static List<List<String>> splitRecords(String text, char delimiter) {
        List<List<String>> records = new ArrayList<>();
        List<String> current = new ArrayList<>();
        StringBuilder field = new StringBuilder();
        boolean inQuotes = false;
        boolean fieldStarted = false;

        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (inQuotes) {
                if (ch == '"') {
                    boolean escaped = i + 1 < text.length() && text.charAt(i + 1) == '"';
                    if (escaped) {
                        field.append('"');
                        i++;
                    } else {
                        inQuotes = false;
                    }
                } else {
                    field.append(ch);
                }
                continue;
            }
            if (ch == '"' && !fieldStarted) {
                inQuotes = true;
                fieldStarted = true;
            } else if (ch == delimiter) {
                current.add(field.toString());
                field.setLength(0);
                fieldStarted = false;
            } else if (ch == '\r') {
                // 单独的 \r 也是换行（老 Mac 风格的文件）；\r\n 里的 \r 忽略，
                // 交给紧随其后的 \n 收尾。
                // 原实现只是 `continue` 跳过 \r，于是"只用 \r 换行"的文件整份会被当成**一条记录**，
                // 用户看到的是"只解析出 1 行"。
                if (i + 1 < text.length() && text.charAt(i + 1) == '\n') {
                    continue;
                }
                current.add(field.toString());
                records.add(current);
                current = new ArrayList<>();
                field.setLength(0);
                fieldStarted = false;
            } else if (ch == '\n') {
                current.add(field.toString());
                records.add(current);
                current = new ArrayList<>();
                field.setLength(0);
                fieldStarted = false;
            } else {
                field.append(ch);
                fieldStarted = true;
            }
        }
        if (field.length() > 0 || !current.isEmpty()) {
            current.add(field.toString());
            records.add(current);
        }
        // 去掉末尾的空记录（文件结尾的换行会产生一条全空记录）
        while (!records.isEmpty() && records.get(records.size() - 1).stream()
                .allMatch(cell -> cell == null || cell.isBlank())) {
            records.remove(records.size() - 1);
        }
        return records;
    }
}
