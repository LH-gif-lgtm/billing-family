package com.billing.domain;

/**
 * 预算使用情况（P-13 每一行显示的东西）：预算本身 + 已用额 + 由此推出的分级与文案。
 *
 * <p>它<b>不是一个数据库对象</b>，而是"预算 × 该周期账单合计"算出来的结果。
 * 区分的意义在于：{@link Budget} 是用户设的（要存下来），本类是随时可重算的（不存），
 * 所以账单被补记、修改、作废之后，预算页刷新即可看到正确结果，不存在"预算用额缓存不一致"。
 *
 * <h2>比例为什么用整数万分比</h2>
 * 阈值判断必须精确：预算 ¥1000、已用 ¥800 恰好是"达到 80% 提醒线"，
 * 用浮点很容易变成 0.7999999 而被判成"正常"。因此比例以万分比整数表达（100% = 10000），
 * 与 BR-109（金额比较走整数分）同一思路。所需的刻度常量写成本类常量，
 * 而不是在算式里写字面量 100——全系统的"×100 / ÷100"只允许出现在金额换算处（元↔分），
 * 由架构测试 T-Arch-09 守着。
 */
public record BudgetUsage(Budget budget, String categoryPath, Money used) {

    /** 比例刻度：100% 记为 10000。 */
    private static final long RATIO_SCALE = 10_000L;

    /** 1% 对应的刻度值。 */
    private static final long RATIO_PER_PERCENT = 100L;

    /** 已用额占预算的比例，万分比整数（8000 = 80.00%）。 */
    public long ratioBasisPoints() {
        return used.toMinor() * RATIO_SCALE / budget.amount().toMinor();
    }

    /** 已用比例取整后的百分数（界面显示"已用 85%"）。 */
    public int ratioPercent() {
        return (int) (ratioBasisPoints() / RATIO_PER_PERCENT);
    }

    /** 分级（BR-705）：按预算行上配置的阈值判定。 */
    public BudgetLevel level() {
        long ratio = ratioBasisPoints();
        if (ratio >= threshold(budget.severePercent())) {
            return BudgetLevel.SEVERE;
        }
        if (ratio >= threshold(budget.alertPercent())) {
            return BudgetLevel.ALERT;
        }
        if (ratio >= threshold(budget.warnPercent())) {
            return BudgetLevel.WARN;
        }
        return BudgetLevel.NORMAL;
    }

    /** 剩余额；超支时为负数（界面不直接显示负数，见 {@link #remainingText()}）。 */
    public Money remaining() {
        return budget.amount().subtract(used);
    }

    /**
     * 剩余额文案（BR-707）：超支时显示"已超支 ¥X"而不是负号。
     *
     * <p>负数是给程序看的，用户看的是"超了多少"。
     */
    public String remainingText() {
        Money remaining = remaining();
        return remaining.isNegative()
                ? "已超支 " + remaining.abs().format()
                : "剩余 " + remaining.format();
    }

    /** 进度文案（例如 {@code ¥680.00 / ¥1,000.00（68%）}）。 */
    public String progressText() {
        return String.format("%s / %s（%d%%）", used.format(), budget.amount().format(), ratioPercent());
    }

    /** 一行说明（界面与测试都用它，避免文案两处维护）。 */
    public String describe() {
        String name = budget.isTotal() ? "总预算" : categoryPath;
        return String.format("%s：%s，%s（%s）", name, progressText(), remainingText(), level().label());
    }

    /** 是否需要提醒（Dashboard 汇总"本月有 N 项预算需要注意"）。 */
    public boolean needsAttention() {
        return level().needsAttention();
    }

    private static long threshold(int percent) {
        return percent * RATIO_PER_PERCENT;
    }
}
