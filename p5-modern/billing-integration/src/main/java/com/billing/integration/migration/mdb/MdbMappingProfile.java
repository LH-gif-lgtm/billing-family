package com.billing.integration.migration.mdb;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 旧库表/列映射档（候选，非真实兼容证明）。
 * 真实小管家库的字段名、编码与类型尚未用获准样本验证；本档只驱动合成夹具与预演。
 */
public record MdbMappingProfile(String id, String description, Entity skus, Entity parties,
                                Entity stocks, Entity openItems, Entity vouchers) {
    public record Entity(String table, Map<String, String> fields) {
        public Entity {
            fields = Map.copyOf(fields);
        }

        public String column(String field) {
            return fields.get(field);
        }
    }

    public static final String SKU_CODE = "code", SKU_NAME = "name", SKU_UNIT = "unit",
            SKU_COST = "cost", SKU_PRICE = "price";
    public static final String PARTY_CODE = "code", PARTY_NAME = "name", PARTY_KIND = "kind";
    public static final String STOCK_SKU = "sku", STOCK_WAREHOUSE = "warehouse", STOCK_QUANTITY = "quantity",
            STOCK_COST = "cost";
    public static final String ITEM_DOCUMENT = "document", ITEM_PARTY = "party", ITEM_DIRECTION = "direction",
            ITEM_ORIGINAL = "original", ITEM_REMAINING = "remaining", ITEM_DATE = "date";
    public static final String VOUCHER_NUMBER = "number", VOUCHER_DATE = "date", VOUCHER_DEBIT = "debit",
            VOUCHER_CREDIT = "credit";

    public MdbMappingProfile {
        require(id, "id");
        require(description, "description");
        requireFields("商品", skus, Set.of(SKU_CODE, SKU_NAME, SKU_UNIT, SKU_COST, SKU_PRICE));
        requireFields("往来单位", parties, Set.of(PARTY_CODE, PARTY_NAME, PARTY_KIND));
        requireFields("库存", stocks, Set.of(STOCK_SKU, STOCK_WAREHOUSE, STOCK_QUANTITY, STOCK_COST));
        requireFields("应收应付", openItems,
                Set.of(ITEM_DOCUMENT, ITEM_PARTY, ITEM_DIRECTION, ITEM_ORIGINAL, ITEM_REMAINING, ITEM_DATE));
        requireFields("凭证", vouchers, Set.of(VOUCHER_NUMBER, VOUCHER_DATE, VOUCHER_DEBIT, VOUCHER_CREDIT));
    }

    /** 小管家商贸通候选映射；未获真实样本验证，只能用于隔离预演。 */
    public static final MdbMappingProfile XGJ_V1 = new MdbMappingProfile(
            "XGJ_V1",
            "小管家商贸通候选映射（未用真实 MDB 验证）",
            new Entity("商品资料", ordered(SKU_CODE, "商品编码", SKU_NAME, "商品名称", SKU_UNIT, "单位",
                    SKU_COST, "成本价", SKU_PRICE, "售价")),
            new Entity("往来单位", ordered(PARTY_CODE, "单位编码", PARTY_NAME, "单位名称", PARTY_KIND, "单位类型")),
            new Entity("库存余额", ordered(STOCK_SKU, "商品编码", STOCK_WAREHOUSE, "仓库编码",
                    STOCK_QUANTITY, "数量", STOCK_COST, "单位成本")),
            new Entity("应收应付", ordered(ITEM_DOCUMENT, "单据编号", ITEM_PARTY, "单位编码",
                    ITEM_DIRECTION, "方向", ITEM_ORIGINAL, "原始金额", ITEM_REMAINING, "未结金额",
                    ITEM_DATE, "单据日期")),
            new Entity("记账凭证", ordered(VOUCHER_NUMBER, "凭证号", VOUCHER_DATE, "日期",
                    VOUCHER_DEBIT, "借方金额", VOUCHER_CREDIT, "贷方金额")));

    private static void require(String value, String field) {
        if (value == null || value.isBlank()) throw new IllegalArgumentException("映射档缺少 " + field);
    }

    private static void requireFields(String label, Entity entity, Set<String> required) {
        if (entity == null) throw new IllegalArgumentException("映射档缺少 " + label);
        for (var field : required) {
            if (entity.column(field) == null || entity.column(field).isBlank()) {
                throw new IllegalArgumentException("映射档 " + label + " 缺少字段 " + field);
            }
        }
    }

    private static Map<String, String> ordered(String... pairs) {
        var map = new LinkedHashMap<String, String>();
        for (int index = 0; index < pairs.length; index += 2) map.put(pairs[index], pairs[index + 1]);
        return map;
    }
}
