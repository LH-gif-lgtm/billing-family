package com.billing.importer;

import com.billing.domain.ColumnMapping;
import com.billing.domain.Money;
import com.billing.domain.TxnType;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

/**
 * 单元格文本 → 日期 / 金额 / 收支方向（T-Imp-03）。
 *
 * <p>这三件事是导入里最容易出错、也最需要"说清原因"的地方：
 * 金额列里出现 {@code 12.3.4}、日期列里出现 {@code 2026-13-01}，
 * 都必须变成"第 18 行：金额格式错误（"12.3.4"）"这样一句话，而不是一个空值或 0。
 *
 * <p>刻意<b>宽容地接受常见的合理写法、绝不猜测</b>（与 {@code Money.parse} 同一原则）：
 * 千分位、货币符号、会计负数括号、全角数字都接受；
 * 但 {@code 12.3.4} 这种明显有问题的写法直接报错，而不是截取前半段。
 */
public final class RowValues {

    private RowValues() {
    }

    /**
     * 严格解析器工厂。
     *
     * <p>**必须用 STRICT**：Java 默认的 {@link java.time.format.ResolverStyle#SMART}
     * 会把 {@code 2026-02-30} 悄悄调整成 {@code 2026-02-28}——导入进来的账目日期就与原始文件
     * 不一致了，而用户完全不会察觉。本项目的底线是"绝不替用户改数据"，
     * 因此这种日期要**当成错误报出来**，让用户自己决定。
     *
     * <p>年份用 {@code uuuu} 而不是 {@code yyyy}：STRICT 模式下后者要求纪元信息，会直接解析失败。
     * （界面上的日期输入框 {@code DateInput} 用的是同一套做法，两处保持一致。）
     */
    private static DateTimeFormatter strict(String pattern) {
        return DateTimeFormatter.ofPattern(pattern)
                .withResolverStyle(java.time.format.ResolverStyle.STRICT);
    }

    /** 常见日期写法（按顺序尝试；带时间的在前，避免"2026-09-15 12:30"被当成纯日期）。 */
    private static final List<DateTimeFormatter> DATE_TIME_FORMATS = List.of(
            strict("uuuu-MM-dd HH:mm:ss"),
            strict("uuuu-MM-dd HH:mm"),
            strict("uuuu/M/d HH:mm:ss"),
            strict("uuuu/M/d HH:mm"),
            strict("uuuu.M.d HH:mm:ss"),
            strict("uuuu年M月d日 HH:mm:ss"),
            strict("uuuu年M月d日 HH:mm"));

    private static final List<DateTimeFormatter> DATE_FORMATS = List.of(
            strict("uuuu-MM-dd"),
            strict("uuuu/M/d"),
            strict("uuuu.M.d"),
            strict("uuuuMMdd"),
            strict("uuuu年M月d日"));

    /** 日期解析结果：成功时带时间，失败时带原因（原因会原样出现在错误提示里）。 */
    public record DateResult(LocalDateTime value, String error) {

        public static DateResult ok(LocalDateTime value) {
            return new DateResult(value, null);
        }

        public static DateResult fail(String error) {
            return new DateResult(null, error);
        }

        public boolean isOk() {
            return value != null;
        }
    }

    /**
     * 解析日期（没有时间部分时补 {@code 12:00:00}）。
     *
     * @param pattern 用户在映射里指定的格式；为空表示按常见写法自动尝试
     */
    /** 写法没问题、但那天不存在（例如 2026-02-30）：判据是该月的实际天数，含闰年。 */
    static boolean looksLikeImpossibleDate(String value) {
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

    public static DateResult parseDate(String text, String pattern) {
        if (text == null || text.isBlank()) {
            return DateResult.fail("日期为空");
        }
        String value = normalize(text);
        if (pattern != null && !pattern.isBlank()) {
            return parseWithPattern(value, pattern.strip());
        }
        for (DateTimeFormatter formatter : DATE_TIME_FORMATS) {
            LocalDateTime parsed = tryParseDateTime(value, formatter);
            if (parsed != null) {
                return DateResult.ok(parsed);
            }
        }
        for (DateTimeFormatter formatter : DATE_FORMATS) {
            try {
                return DateResult.ok(LocalDate.parse(value, formatter)
                        .atTime(java.time.LocalTime.parse(ColumnMapping.DEFAULT_TIME_OF_DAY)));
            } catch (java.time.format.DateTimeParseException ignored) {
                // 继续试下一种写法
            }
        }
        // 到这里说明写法或日期本身有问题。区分两种原因：写法不对 vs 那天根本不存在
        // （例如 2026-02-30）。后者是"记错了日子"，用户需要的是"这个日期不存在"，
        // 而不是"无法识别"——他输入的东西看起来完全正常。
        if (looksLikeImpossibleDate(value)) {
            return DateResult.fail(String.format(
                    "「%s」这个日期不存在，请检查月份与天数（该月没有这一天）", text.strip()));
        }
        return DateResult.fail(String.format("无法识别的日期「%s」", text.strip()));
    }

    private static DateResult parseWithPattern(String value, String pattern) {
        try {
            // 用户自定义格式同样按 STRICT 解析：SMART 会把 2026-02-30 调成 2026-02-28，
            // 那就成了"导入替用户改了日期"。年份的 y 统一换成 u——STRICT 下 yyyy 需要纪元信息。
            DateTimeFormatter formatter = DateTimeFormatter.ofPattern(pattern.replace('y', 'u'))
                    .withResolverStyle(java.time.format.ResolverStyle.STRICT);
            if (pattern.contains("H") || pattern.contains("m") || pattern.contains("s")) {
                return DateResult.ok(LocalDateTime.parse(value, formatter));
            }
            return DateResult.ok(LocalDate.parse(value, formatter)
                    .atTime(java.time.LocalTime.parse(ColumnMapping.DEFAULT_TIME_OF_DAY)));
        } catch (RuntimeException e) {
            if (looksLikeImpossibleDate(value)) {
                return DateResult.fail(String.format(
                        "「%s」这个日期不存在，请检查月份与天数（该月没有这一天）", value.strip()));
            }
            return DateResult.fail(String.format("按格式「%s」无法解析日期「%s」", pattern, value));
        }
    }

    private static LocalDateTime tryParseDateTime(String value, DateTimeFormatter formatter) {
        try {
            return LocalDateTime.parse(value, formatter);
        } catch (java.time.format.DateTimeParseException e) {
            // 只有"格式对上了但值不合法"（例如 2026-13-01）时才值得单独提示
            if (e.getMessage() != null && e.getMessage().contains("Invalid value")) {
                return null;
            }
            return null;
        }
    }

    /** 全角转半角、去掉千分位与空白（与金额解析共用的前置处理）。 */
    public static String normalize(String text) {
        StringBuilder builder = new StringBuilder(text.length());
        for (char ch : text.toCharArray()) {
            char c = ch;
            if (c == '　') {
                c = ' ';
            } else if (c >= '０' && c <= '９') {
                c = (char) ('0' + (c - '０'));
            } else if (c == '．') {
                c = '.';
            } else if (c == '－' || c == '−') {
                c = '-';
            } else if (c == '（') {
                c = '(';
            } else if (c == '）') {
                c = ')';
            }
            builder.append(c);
        }
        return builder.toString().strip();
    }

    /**
     * 解析金额：允许千分位、货币符号、括号负数。
     *
     * <p>用 {@link Money#parse} 而不是自己写正则：金额的解析规则全系统只有一份，
     * 导入与手工记账必须接受同样的写法——否则"手工能记、导入报错"会让人莫名其妙。
     */
    public static Money parseAmount(String text) {
        String value = normalize(text);
        if (value.isEmpty()) {
            return null;
        }
        return Money.parse(value);
    }

    /**
     * 判断收支方向。
     *
     * @param typeLabel   方向列的文字（可空）
     * @param amount      单列模式的金额（可空）
     * @param incomeText  双列模式的收入列（可空）
     * @param expenseText 双列模式的支出列（可空）
     * @param mode        金额列排布方式
     * @return 方向与金额；无法判断时返回 null，由调用方给出错误信息
     */
    public static AmountResult resolveAmount(String typeLabel, Money amount, Money income, Money expense,
                                      ColumnMapping.AmountMode mode) {
        if (mode == ColumnMapping.AmountMode.TWO_COLUMNS) {
            // 取绝对值：这一列表达的是"方向"，金额本身的负号（银行流水里的冲正写成 (500) 或 -500）
            // 不该被带进账本。单列分支一直用的是 .abs()，两列分支漏了，
            // 结果是"预览通过、真正写库时因金额必须大于 0 而整批回滚"。
            Money incomeValue = income == null ? Money.ZERO : income.abs();
            Money expenseValue = expense == null ? Money.ZERO : expense.abs();
            if (incomeValue.isZero() && expenseValue.isZero()) {
                return null;
            }
            if (!incomeValue.isZero() && !expenseValue.isZero()) {
                // 两列都有值：按方向列判断，没有方向列就报错（不猜）
                TxnType type = parseTypeLabel(typeLabel);
                if (type == TxnType.INCOME) {
                    return new AmountResult(type, incomeValue);
                }
                if (type == TxnType.EXPENSE) {
                    return new AmountResult(type, expenseValue);
                }
                return null;
            }
            return incomeValue.isZero()
                    ? new AmountResult(TxnType.EXPENSE, expenseValue)
                    : new AmountResult(TxnType.INCOME, incomeValue);
        }
        if (amount == null || amount.isZero()) {
            return null;
        }
        TxnType fromLabel = parseTypeLabel(typeLabel);
        if (fromLabel != null) {
            return new AmountResult(fromLabel, amount.abs());
        }
        boolean positiveIsExpense = mode == ColumnMapping.AmountMode.POSITIVE_MEANS_EXPENSE;
        if (amount.isNegative()) {
            return new AmountResult(positiveIsExpense ? TxnType.INCOME : TxnType.EXPENSE,
                    amount.abs());
        }
        return new AmountResult(positiveIsExpense ? TxnType.EXPENSE : TxnType.INCOME, amount);
    }

    /** 方向与金额。 */
    public record AmountResult(TxnType type, Money amount) {
    }

    /**
     * 识别"收 / 支"这一列的文字。
     *
     * <p>覆盖国内账单导出里常见的写法；识别不出来时返回 null，由调用方决定是报错还是回退到
     * "正数为支出"的默认约定（不猜，但也不因为一个没见过的写法就否定整行）。
     */
    public static TxnType parseTypeLabel(String label) {
        if (label == null || label.isBlank()) {
            return null;
        }
        String value = normalize(label).toLowerCase(Locale.ROOT);
        if (value.contains("收入") || value.contains("转入") || value.contains("income")
                || value.equals("收") || value.contains("进账") || value.contains("贷")) {
            return TxnType.INCOME;
        }
        if (value.contains("支出") || value.contains("转出") || value.contains("expense")
                || value.equals("支") || value.contains("出账") || value.contains("借")) {
            return TxnType.EXPENSE;
        }
        return null;
    }
}
