package com.billing.domain;

import java.util.List;
import java.util.Objects;

/**
 * 列映射：把表格的"第几列"翻译成账单的字段（BR-913 的核心内容）。
 *
 * <h2>为什么金额要区分三种模式</h2>
 * 各家导出的账单表差别最大的就是金额：有的只有一列"金额"，正数是支出（记账软件常见）；
 * 有的分成"收入""支出"两列（银行流水常见）；有的是一列带正负号的金额（正数收入、负数支出）。
 * 硬性要求用户改表不现实，因此这三种都要支持——由 {@link AmountMode} 表达。
 *
 * <h2>默认值的必要性</h2>
 * 导入的数据常常缺少本软件需要的信息：银行流水没有分类、没有成员，账户也得由用户指定。
 * 因此映射里带三个默认值（账户必填，分类与成员可选）：缺失的部分用默认值补齐，
 * 而不是让每一行都变成"错误行"——那样导入功能就没法用了。
 *
 * <p>本对象会被序列化成 JSON 存进 {@code import_profile.mapping_json}，
 * 因此字段都是简单类型。
 */
public record ColumnMapping(
        int headerRow,
        Integer dateColumn,
        Integer amountColumn,
        Integer incomeColumn,
        Integer expenseColumn,
        AmountMode amountMode,
        Integer typeColumn,
        Integer accountColumn,
        Integer categoryColumn,
        Integer memberColumn,
        Integer remarkColumn,
        String dateFormat,
        long defaultAccountId,
        Long defaultCategoryId,
        Long defaultMemberId) {

    /** 金额列的三种排布方式。 */
    public enum AmountMode {
        /** 一列金额，正数为支出、负数为收入（记账软件导出的常见形态）。 */
        POSITIVE_MEANS_EXPENSE("一列金额：正数为支出，负数为收入"),
        /** 一列金额，正数为收入、负数为支出（银行流水的常见形态）。 */
        POSITIVE_MEANS_INCOME("一列金额：正数为收入，负数为支出"),
        /** 两列金额：收入一列、支出一列（只填其中一列）。 */
        TWO_COLUMNS("两列金额：收入列与支出列分开");

        private final String label;

        AmountMode(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    /** 只有日期没有时间时补的时分秒：中午比 00:00 更不容易与"凌晨消费"混淆。 */
    public static final String DEFAULT_TIME_OF_DAY = "12:00:00";

    public ColumnMapping {
        Objects.requireNonNull(amountMode, "请选择金额列的排布方式");
        if (headerRow < 0) {
            throw new DomainException("表头所在行不能为负数");
        }
    }

    /**
     * 校验"这份映射已经可以用了"。
     *
     * <p>刻意<b>不放在构造函数里</b>：向导第二步需要一份"部分填好"的映射来描述当前的选择
     * （用户还没选完时也得有个对象拿着他选过的部分），而"能不能用"只有真正去解析文件时才知道。
     * 因此完整性检查放在使用它的地方（预览、执行、保存档案），错误信息与以前完全一致。
     */
    public void requireComplete() {
        if (dateColumn == null) {
            throw new DomainException("请指定哪一列是日期");
        }
        if (amountMode == AmountMode.TWO_COLUMNS) {
            if (incomeColumn == null && expenseColumn == null) {
                throw new DomainException("两列金额模式下至少要指定收入列或支出列");
            }
        } else if (amountColumn == null) {
            throw new DomainException("请指定哪一列是金额");
        }
    }

    /** 是否已经填好了必需的部分（界面据此决定"下一步"能不能点）。 */
    public boolean isComplete() {
        try {
            requireComplete();
            return true;
        } catch (DomainException e) {
            return false;
        }
    }

    /** 一个最简映射：日期 + 单列金额（正数为支出），其余用默认值。 */
    public static ColumnMapping simple(int dateColumn, int amountColumn, AmountMode mode,
                                       long defaultAccountId) {
        return new ColumnMapping(0, dateColumn, amountColumn, null, null, mode, null, null, null,
                null, null, null, defaultAccountId, null, null);
    }

    // 说明（2026-09-24 清理）：这里原本有 usedColumns() 与 maxColumn() 两个方法，
    // 都**没有任何调用方**，而且 usedColumns() 用 List.of(...) 装可能为 null 的列下标——
    // 只要映射里有一个可空列（这是常态）就会抛 NPE。
    // 判断"这行是不是空行"的职责实际由 TabularRow.isBlank() 承担（遍历整行单元格），
    // 不需要"最大列下标"。留着一段没人用、又有潜在异常的代码只会让人误以为它是活的，
    // 因此删掉；将来真需要"用到哪些列"时再按当时的需求写。

    public boolean hasTypeColumn() {
        return typeColumn != null;
    }

    public ColumnMapping withDateFormat(String newDateFormat) {
        return new ColumnMapping(headerRow, dateColumn, amountColumn, incomeColumn, expenseColumn,
                amountMode, typeColumn, accountColumn, categoryColumn, memberColumn, remarkColumn,
                newDateFormat, defaultAccountId, defaultCategoryId, defaultMemberId);
    }

    public ColumnMapping withDefaults(long accountId, Long categoryId, Long memberId) {
        return new ColumnMapping(headerRow, dateColumn, amountColumn, incomeColumn, expenseColumn,
                amountMode, typeColumn, accountColumn, categoryColumn, memberColumn, remarkColumn,
                dateFormat, accountId, categoryId, memberId);
    }

    /** 一句话描述（界面与档案列表里显示）。 */
    public String describe() {
        return String.format("日期=第 %d 列，%s%s", dateColumn + 1, amountMode.label(),
                typeColumn == null ? "" : "，方向=第 " + (typeColumn + 1) + " 列");
    }
}
