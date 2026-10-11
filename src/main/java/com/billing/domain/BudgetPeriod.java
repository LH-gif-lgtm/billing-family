package com.billing.domain;

import java.time.LocalDate;

/**
 * 预算周期类型（BR-701）：月度与年度。
 *
 * <p>周期用<b>文本键</b>（{@code period_key}）表示而不是两个整数列：{@code '2026-09'} 与
 * {@code '2026'} 一眼能看出是哪个周期，数据库的 GLOB 约束也能直接校验格式。
 * 字符串排序天然等于时间排序，因此"上个月"就是键的字典序前一个。
 *
 * <p>本类同时承担"键 ↔ 日期区间"的换算，这是预算查询的唯一入口：已用额按账单时间
 * （{@code txn_time}）归属周期（BR-709），所以"这个月"必须能被翻译成一段左闭右开的时间区间。
 */
public enum BudgetPeriod {

    /** 月度预算，键形如 {@code 2026-09}。 */
    MONTH("月度"),

    /** 年度预算，键形如 {@code 2026}。 */
    YEAR("年度");

    private final String label;

    BudgetPeriod(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    public String dbValue() {
        return name();
    }

    public static BudgetPeriod fromDb(String value) {
        return EnumValues.parse(BudgetPeriod.class, value, "预算周期");
    }

    /** 某个日期所属周期的键。 */
    public String keyOf(LocalDate day) {
        return this == MONTH
                ? String.format("%04d-%02d", day.getYear(), day.getMonthValue())
                : String.format("%04d", day.getYear());
    }

    /** 周期第一天。 */
    public LocalDate startOf(String periodKey) {
        requireValidKey(periodKey);
        return this == MONTH
                ? LocalDate.of(year(periodKey), month(periodKey), 1)
                : LocalDate.of(year(periodKey), 1, 1);
    }

    /**
     * 周期的<b>结束日（含）</b>。
     *
     * <p>查询时用"结束日 + 1 天的零点"作为开区间上界，与账单列表的时间筛选口径一致
     * （左闭右开，避免 23:59:59 之后的毫秒级数据被漏掉）。
     */
    public LocalDate endOf(String periodKey) {
        LocalDate start = startOf(periodKey);
        return this == MONTH
                ? start.withDayOfMonth(start.lengthOfMonth())
                : start.withDayOfYear(start.lengthOfYear());
    }

    /** 下一个周期的键（用于"这个月过完了吗"这类判断）。 */
    public String nextKey(String periodKey) {
        LocalDate start = startOf(periodKey);
        return keyOf(this == MONTH ? start.plusMonths(1) : start.plusYears(1));
    }

    /** 上一个周期的键（「复制上月预算」按钮使用，BR-708）。 */
    public String previousKey(String periodKey) {
        LocalDate start = startOf(periodKey);
        return keyOf(this == MONTH ? start.minusMonths(1) : start.minusYears(1));
    }

    /** 键是否合法（格式与取值范围），供服务层在写库前给出可读的错误。 */
    public boolean isValidKey(String periodKey) {
        if (periodKey == null) {
            return false;
        }
        String text = periodKey.strip();
        int expectedLength = this == MONTH ? 7 : 4;
        if (text.length() != expectedLength) {
            return false;
        }
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            boolean digitPosition = this == MONTH ? (i != 4) : true;
            if (digitPosition && (ch < '0' || ch > '9')) {
                return false;
            }
            if (!digitPosition && ch != '-') {
                return false;
            }
        }
        if (this == MONTH) {
            int month = month(text);
            return month >= 1 && month <= 12;
        }
        return true;
    }

    private void requireValidKey(String periodKey) {
        if (!isValidKey(periodKey)) {
            throw new DomainException(String.format("「%s」不是有效的%s周期（正确写法：%s）",
                    periodKey == null ? "" : periodKey, label, exampleKey()));
        }
    }

    /** 正确写法示例（错误提示里直接给出，省得用户猜）。 */
    public String exampleKey() {
        return this == MONTH ? "2026-09" : "2026";
    }

    private static int year(String periodKey) {
        return Integer.parseInt(periodKey.strip().substring(0, 4));
    }

    private static int month(String periodKey) {
        return Integer.parseInt(periodKey.strip().substring(5, 7));
    }
}
