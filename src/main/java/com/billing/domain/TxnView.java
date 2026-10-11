package com.billing.domain;

/**
 * 账单列表的读模型：账单本体 + 关联对象的显示名。
 *
 * <p>刻意<b>内嵌 {@link Txn}</b> 而不是把字段抄一遍：列表页要显示"账户名/分类名/成员名"，
 * 但如果把金额、时间、状态也复制一份，就会出现两处需要同步的字段定义，
 * 而"改了 Txn 忘了改 TxnView"是迟早的事。内嵌之后，账单事实永远只有一处。
 *
 * <p>这是只读结构，只由 Repository 构造，不参与业务规则判定。
 *
 * @param txn                 账单本体
 * @param accountName         转出/付款账户名
 * @param accountType         账户类型（列表里用于显示图标）
 * @param targetAccountName   转入账户名（仅转账有值）
 * @param categoryName        分类名（仅收支有值）
 * @param categoryParentName  一级分类名（用于"餐饮 / 买菜"这类展示）
 * @param excludeFromStats    分类是否不计入收支统计（「余额调整」为 true）
 * @param memberName          成员名（未指定时为 null）
 */
public record TxnView(
        Txn txn,
        String accountName,
        AccountType accountType,
        String targetAccountName,
        String categoryName,
        String categoryParentName,
        boolean excludeFromStats,
        String memberName) {

    /** 分类的完整展示名："餐饮 / 买菜"；无分类（转账）时返回空串。 */
    public String categoryPath() {
        if (categoryName == null) {
            return "";
        }
        return categoryParentName == null ? categoryName : categoryParentName + " / " + categoryName;
    }

    /** 账户的展示形式：转账显示"银行卡 → 现金"，收支显示账户名。 */
    public String accountPath() {
        return targetAccountName == null ? accountName : accountName + " → " + targetAccountName;
    }

    /** 是否计入收支统计（作废、转账、以及被标记为不计入的分类都不计入）。 */
    public boolean countsInStats() {
        return txn.countsAsIncomeOrExpense() && !excludeFromStats;
    }

    public String memberNameOrUnspecified() {
        return memberName == null ? "未指定" : memberName;
    }
}
