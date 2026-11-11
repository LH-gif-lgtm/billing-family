package com.billingprototype;

/** Isolated demo scenarios; no external data, no persistence and no formal business side effects. */
enum DemoScenario {
    NORMAL("正常经营", "常规订单、往来、库存与退货的连贯演示数据"),
    FRESH("全新空账本", "只有基础档案，便于演示从零建单"),
    PEAK("销售旺季", "更多销售订单和收款流水"),
    OVERSTOCK("库存积压", "可用库存显著高于常规阈值"),
    REORDER("低库存补货", "低库存风险和补货建议集中出现"),
    OVERDUE("应收逾期", "长期未收余额和催收提醒"),
    PAYMENT("供应商付款", "付款和应付核销为主"),
    RETURNS("大量退货", "退货、退款和冲正状态集中"),
    TRANSFER("多仓调拨", "在途调拨、出入库流水"),
    ANOMALY("财务异常排查", "异常金额和风险提醒便于排查"),
    VOLUME("数据压力演示", "千级订单与流水，用于报表分页与响应验证");

    final String title;
    final String description;

    DemoScenario(String title, String description) {
        this.title = title;
        this.description = description;
    }

    @Override public String toString() { return title; }
}
