package com.billing.trade.security;

/**
 * 旧权限表的 12 个操作位（`o_PrivilType` 列）。
 *
 * <p>证据：列名“浏览/新增/编辑/删除/打印/打印定制/导出/执行/审核/反审核/作废/反作废”。
 * 旧库中这些列的值大多为空，具体角色矩阵尚未验证；这里只固定操作集合，不假设授予关系。
 */
public enum TradeOperation {

    BROWSE("浏览"),
    CREATE("新增"),
    EDIT("编辑"),
    DELETE("删除"),
    PRINT("打印"),
    PRINT_CUSTOM("打印定制"),
    EXPORT("导出"),
    EXECUTE("执行"),
    AUDIT("审核"),
    UNAUDIT("反审核"),
    VOID("作废"),
    UNVOID("反作废");

    private final String displayName;

    TradeOperation(String displayName) {
        this.displayName = displayName;
    }

    public String displayName() {
        return displayName;
    }
}
