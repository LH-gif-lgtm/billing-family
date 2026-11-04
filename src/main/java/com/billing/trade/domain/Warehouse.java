package com.billing.trade.domain;

/** 仓库。默认仓最多一个启用项，由数据库部分唯一索引保证。 */
public record Warehouse(
        long id,
        String code,
        String name,
        String address,
        String manager,
        String phone,
        boolean defaultWarehouse,
        String status) {
}
