package com.billing.ui.control;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.List;
import java.util.Optional;

/**
 * 日期文本解析（G-48 / T-Date-04）——纯逻辑，因此可以被测试逐条钉死。
 *
 * <p>与 {@code MoneyInput} 同一套路：控件只负责显示，解析规则放在这里。
 *
 * <h2>为什么必须是 STRICT</h2>
 * {@link ResolverStyle#SMART}（Java 的默认）会把 {@code 2026-02-30} 悄悄调成 {@code 2026-02-28}，
 * 把 {@code 2026-04-31} 调成 {@code 2026-04-30}。<b>那不是"容错"，那是替用户改数据</b>：
 * 用户以为记的是 2 月 30 日（打错了），系统记成 2 月 28 日且不吭声，月底对账时无人能解释。
 * 因此这里用 {@link ResolverStyle#STRICT}，非法日期一律拒绝并带出原文。
 *
 * <p>接受的写法覆盖中文环境里常见的手写形式：{@code 2026-09-15}、{@code 2026/9/15}、
 * {@code 2026.9.15}、{@code 20260915}、{@code 2026年9月15日}，以及全角数字。
 */
public final class DateInput {

    /** 严格解析器（{@code uuuu} 而不是 {@code yyyy}：后者在 STRICT 模式下要求纪元信息）。 */
    private static final List<DateTimeFormatter> ACCEPTED = List.of(
            DateTimeFormatter.ofPattern("uuuu-MM-dd").withResolverStyle(ResolverStyle.STRICT),
            // 「2026-9-5」这种不补零的写法同样常见（手写与部分导出文件都有），
            // 缺了它会让"2026年9月15日"这种输入被归一化成 2026-9-15 之后反而解析失败
            DateTimeFormatter.ofPattern("uuuu-M-d").withResolverStyle(ResolverStyle.STRICT),
            DateTimeFormatter.ofPattern("uuuu/M/d").withResolverStyle(ResolverStyle.STRICT),
            DateTimeFormatter.ofPattern("uuuu.M.d").withResolverStyle(ResolverStyle.STRICT),
            DateTimeFormatter.ofPattern("uuuuMMdd").withResolverStyle(ResolverStyle.STRICT));

    private DateInput() {
    }

    /** 解析结果：成功时带日期，失败时带可读原因（原因里包含原文）。 */
    public record Result(LocalDate value, String error) {

        public boolean isOk() {
            return value != null;
        }

        public Optional<LocalDate> optional() {
            return Optional.ofNullable(value);
        }
    }

    /** 解析用户输入的日期文本；空文本视为"未填写"。 */
    public static Result parse(String text) {
        if (text == null || text.isBlank()) {
            return new Result(null, null);
        }
        String value = normalize(text);
        if (value.isEmpty()) {
            return new Result(null, null);
        }
        for (DateTimeFormatter formatter : ACCEPTED) {
            try {
                return new Result(LocalDate.parse(value, formatter), null);
            } catch (DateTimeParseException ignored) {
                // 试下一种写法
            }
        }
        // 报错时带出<b>用户原文</b>而不是归一化之后的文本：
        // 给用户看"九-十五"（他自己的"九月十五"被我们改成这样）只会让人困惑
        return new Result(null, describe(text, value));
    }

    /** 失败原因：说清是什么值、为什么不行、正确写法是什么（G-45）。 */
    private static String describe(String original, String normalized) {
        String shown = original.strip();
        if (looksLikeImpossibleDate(normalized)) {
            return String.format("「%s」这个日期不存在，请检查月份与天数（正确写法：2026-09-15）", shown);
        }
        return String.format("无法识别日期「%s」，请输入 yyyy-MM-dd 形式的日期（例：2026-09-15）", shown);
    }

    /**
     * 判断"写法没问题、但那天不存在"（例如 2026-02-30、2026-04-31）。
     *
     * <p>判据是<b>该月的实际天数</b>（含闰年），不是"天数是否大于 31"——
     * 后者会把 2 月 30 日当成"写法没问题"而给出错误的提示。
     * 这两类错误的用户意图不同：一个是用错了写法，一个是记错了日子。
     */
    private static boolean looksLikeImpossibleDate(String value) {
        String[] parts = value.split("[-/.]");
        if (parts.length != 3) {
            return false;
        }
        try {
            int year = Integer.parseInt(parts[0]);
            int month = Integer.parseInt(parts[1]);
            int day = Integer.parseInt(parts[2]);
            if (month < 1 || month > 12 || day < 1) {
                return false;
            }
            return day > java.time.YearMonth.of(year, month).lengthOfMonth();
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** 全角转半角、中文年月日归一成短横线形式、去掉首尾空白与末尾多余的符号。 */
    static String normalize(String text) {
        StringBuilder builder = new StringBuilder(text.length());
        for (char ch : text.toCharArray()) {
            char c = ch;
            if (c >= '０' && c <= '９') {
                c = (char) ('0' + (c - '０'));
            } else if (c == '年' || c == '月') {
                c = '-';
            } else if (c == '日' || c == '　') {
                continue;
            } else if (c == '．') {
                c = '.';
            } else if (c == '－' || c == '–' || c == '—' || c == '−' || c == '─') {
                // 中文输入法下很容易打出各种"横线"：全角连字符、短破折号、长破折号、减号。
                // 它们看起来一样，用户不该为字符编码不同而重新输一遍。
                c = '-';
            }
            builder.append(c);
        }
        return builder.toString().strip().replaceAll("[-/.]+$", "");
    }

    /** 展示格式（与全库一致，G-13）。 */
    public static String format(LocalDate date) {
        return date == null ? "" : date.toString();
    }
}
