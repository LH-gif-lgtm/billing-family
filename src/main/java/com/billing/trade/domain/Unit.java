package com.billing.trade.domain;

/** 计量单位；小数位用于显示与录入精度，不改变库存数量的内部 scale。 */
public record Unit(
        long id,
        String code,
        String name,
        int decimalPlaces,
        String status) {
}
