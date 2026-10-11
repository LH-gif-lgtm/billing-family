package com.billing.domain;

/**
 * 某个分类在一段时间里的金额合计（分类报表与占比图的一行）。
 *
 * <p>{@code amount} 恒为正数：方向已经由 {@code type} 表达（与账单金额同一约定，BR-101），
 * 因此不需要"负数表示支出"这种容易在排序与合计里出错的做法。
 *
 * <p>占比做成方法而不是字段：占比依赖"同类型的合计"，而那个合计随筛选条件变化，
 * 存进对象里就会出现"筛了分类之后占比还是全局的"这类错误。
 */
public record CategoryStat(long categoryId, String path, CategoryType type, Money amount,
                           long count) {

    /** 占同类型合计的比例（万分比整数，10000 = 100%）。 */
    public long shareBasisPoints(Money total) {
        return Money.shareBasisPoints(amount, total);
    }

    /** 占比的百分数（四舍五入到整数，用于列表显示）。 */
    public int sharePercent(Money total) {
        return Money.sharePercent(amount, total);
    }

    /** 一行说明（报表导出与测试断言共用）。 */
    public String describe() {
        return String.format("%s：%s（%d 笔）", path, amount.format(), count);
    }
}
