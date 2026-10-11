package com.billing.domain;

/**
 * 预算使用分级（BR-705）：80% 提醒、100% 超支、120% 严重超支。
 *
 * <p>分级是<b>给用户看的</b>，所以每一级都带中文标签与样式类：界面直接用
 * {@link #label()} 做文案、用 {@link #styleClass()} 决定颜色，避免"颜色判断"散落在界面代码里。
 *
 * <p>阈值本身存在预算行上（可配置且必须递增，数据库 CHECK 保证），本枚举只表达结论，
 * 不持有具体数字——否则"用户把 80 改成 85"就会和枚举里的常量对不上。
 */
public enum BudgetLevel {

    /** 未达提醒线。 */
    NORMAL("正常", "budget-normal"),

    /** 达到提醒线（默认 80%）。 */
    WARN("接近超支", "budget-warn"),

    /** 已超支（默认 100%）。 */
    ALERT("已超支", "budget-alert"),

    /** 严重超支（默认 120%）。 */
    SEVERE("严重超支", "budget-severe");

    private final String label;
    private final String styleClass;

    BudgetLevel(String label, String styleClass) {
        this.label = label;
        this.styleClass = styleClass;
    }

    public String label() {
        return label;
    }

    /** 界面样式类（对应 base.css 里的语义色）。 */
    public String styleClass() {
        return styleClass;
    }

    /** 是否需要提醒用户（用于"本月有 2 项预算需要注意"这类汇总文案）。 */
    public boolean needsAttention() {
        return this != NORMAL;
    }
}
