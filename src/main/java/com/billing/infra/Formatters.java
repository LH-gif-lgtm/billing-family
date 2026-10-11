package com.billing.infra;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.Optional;

/**
 * 日期时间格式化与解析（全库统一格式的唯一实现）。
 *
 * <p>时间在数据库中一律是 TEXT 且固定为 {@code yyyy-MM-dd HH:mm:ss}（本地时间、秒精度），
 * 日期为 {@code yyyy-MM-dd}（见 docs/DATABASE_DESIGN.md §1）。绝不在各处自行格式化，
 * 否则会出现"有些行带毫秒、有些行是斜杠分隔"这类无法用字符串比较排序的脏数据。
 */
public final class Formatters {

    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final DateTimeFormatter MONTH_KEY = DateTimeFormatter.ofPattern("yyyy-MM");

    private Formatters() {
    }

    /** 当前时间，截断到秒（与数据库精度一致，避免写入后读回不相等）。 */
    public static LocalDateTime now() {
        return LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS);
    }

    /** 格式化为数据库存储格式 {@code yyyy-MM-dd HH:mm:ss}。 */
    public static String toDb(LocalDateTime dateTime) {
        return dateTime.truncatedTo(ChronoUnit.SECONDS).format(DATE_TIME);
    }

    /** 格式化为数据库存储格式 {@code yyyy-MM-dd}。 */
    public static String toDb(LocalDate date) {
        return date.format(DATE);
    }

    /** 解析数据库中的时间文本；格式非法时返回 empty（由调用方决定如何处理）。 */
    public static Optional<LocalDateTime> parseDateTime(String text) {
        if (text == null || text.isBlank()) {
            return Optional.empty();
        }
        try {
            return Optional.of(LocalDateTime.parse(text, DATE_TIME));
        } catch (DateTimeParseException e) {
            return Optional.empty();
        }
    }

    /** 解析数据库中的日期文本；格式非法时返回 empty。 */
    public static Optional<LocalDate> parseDate(String text) {
        if (text == null || text.isBlank()) {
            return Optional.empty();
        }
        try {
            return Optional.of(LocalDate.parse(text, DATE));
        } catch (DateTimeParseException e) {
            return Optional.empty();
        }
    }

    /** 月份键 {@code yyyy-MM}（预算 period_key）。 */
    public static String monthKey(LocalDate date) {
        return date.format(MONTH_KEY);
    }

    /** 面向界面的时间显示：今天只显示时分，其余显示日期。 */
    public static String toDisplay(LocalDateTime dateTime) {
        LocalDate today = LocalDate.now();
        if (dateTime.toLocalDate().equals(today)) {
            return "今天 " + dateTime.format(DateTimeFormatter.ofPattern("HH:mm"));
        }
        if (dateTime.toLocalDate().equals(today.minusDays(1))) {
            return "昨天 " + dateTime.format(DateTimeFormatter.ofPattern("HH:mm"));
        }
        return dateTime.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"));
    }
}
