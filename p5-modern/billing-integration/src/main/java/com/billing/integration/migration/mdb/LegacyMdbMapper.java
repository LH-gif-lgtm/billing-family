package com.billing.integration.migration.mdb;

import com.billing.integration.migration.LegacyMigration;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 旧库表 → 迁移源映射：只做字段搬运与结构校验，业务校验仍由 {@link LegacyMigration#plan} 负责。
 * 缺表/缺列会形成隔离记录，不猜测字段、不静默丢弃。
 */
public final class LegacyMdbMapper {
    public record MappingResult(LegacyMigration.Source source, List<LegacyMigration.Issue> issues) {
        public MappingResult {
            issues = List.copyOf(issues);
        }

        public boolean clean() {
            return issues.isEmpty();
        }
    }

    private LegacyMdbMapper() {}

    public static MappingResult map(List<MdbTable> tables, MdbMappingProfile profile) {
        var issues = new ArrayList<LegacyMigration.Issue>();
        var byName = new LinkedHashMap<String, MdbTable>();
        for (var table : tables) byName.put(table.name(), table);

        var skuTable = usable(byName, profile.skus(), "SKU", issues);
        var partyTable = usable(byName, profile.parties(), "PARTY", issues);
        var stockTable = usable(byName, profile.stocks(), "STOCK", issues);
        var itemTable = usable(byName, profile.openItems(), "OPEN_ITEM", issues);
        var voucherTable = usable(byName, profile.vouchers(), "VOUCHER", issues);

        var skus = new ArrayList<LegacyMigration.Sku>();
        if (skuTable != null) {
            for (var row : skuTable.rows()) {
                skus.add(new LegacyMigration.Sku(cell(row, profile.skus(), MdbMappingProfile.SKU_CODE),
                        cell(row, profile.skus(), MdbMappingProfile.SKU_NAME),
                        cell(row, profile.skus(), MdbMappingProfile.SKU_UNIT),
                        cell(row, profile.skus(), MdbMappingProfile.SKU_COST),
                        cell(row, profile.skus(), MdbMappingProfile.SKU_PRICE)));
            }
        }

        var parties = new ArrayList<LegacyMigration.Party>();
        if (partyTable != null) {
            for (var row : partyTable.rows()) {
                parties.add(new LegacyMigration.Party(cell(row, profile.parties(), MdbMappingProfile.PARTY_CODE),
                        cell(row, profile.parties(), MdbMappingProfile.PARTY_NAME),
                        cell(row, profile.parties(), MdbMappingProfile.PARTY_KIND)));
            }
        }

        var stocks = new ArrayList<LegacyMigration.StockRow>();
        if (stockTable != null) {
            for (var row : stockTable.rows()) {
                String sku = cell(row, profile.stocks(), MdbMappingProfile.STOCK_SKU).strip();
                String warehouse = cell(row, profile.stocks(), MdbMappingProfile.STOCK_WAREHOUSE).strip();
                String rawQuantity = cell(row, profile.stocks(), MdbMappingProfile.STOCK_QUANTITY).strip();
                Integer quantity = wholeNumber(rawQuantity);
                if (quantity == null) {
                    issues.add(new LegacyMigration.Issue("STOCK", sku + "@" + warehouse, "INVALID_QUANTITY",
                            "数量不是整数，禁止猜测换算：" + rawQuantity));
                    continue;
                }
                stocks.add(new LegacyMigration.StockRow(sku, warehouse, quantity,
                        cell(row, profile.stocks(), MdbMappingProfile.STOCK_COST)));
            }
        }

        var items = new ArrayList<LegacyMigration.OpenItem>();
        if (itemTable != null) {
            for (var row : itemTable.rows()) {
                String document = cell(row, profile.openItems(), MdbMappingProfile.ITEM_DOCUMENT).strip();
                String rawDirection = cell(row, profile.openItems(), MdbMappingProfile.ITEM_DIRECTION).strip();
                Boolean receivable = receivable(rawDirection);
                if (receivable == null) {
                    issues.add(new LegacyMigration.Issue("OPEN_ITEM", document, "UNKNOWN_DIRECTION",
                            "方向无法识别（应收/应付）：" + rawDirection));
                    continue;
                }
                items.add(new LegacyMigration.OpenItem(document,
                        cell(row, profile.openItems(), MdbMappingProfile.ITEM_PARTY).strip(), receivable,
                        cell(row, profile.openItems(), MdbMappingProfile.ITEM_ORIGINAL),
                        cell(row, profile.openItems(), MdbMappingProfile.ITEM_REMAINING),
                        cell(row, profile.openItems(), MdbMappingProfile.ITEM_DATE)));
            }
        }

        var vouchers = new ArrayList<LegacyMigration.Voucher>();
        if (voucherTable != null) {
            for (var row : voucherTable.rows()) {
                vouchers.add(new LegacyMigration.Voucher(
                        cell(row, profile.vouchers(), MdbMappingProfile.VOUCHER_NUMBER),
                        cell(row, profile.vouchers(), MdbMappingProfile.VOUCHER_DATE),
                        cell(row, profile.vouchers(), MdbMappingProfile.VOUCHER_DEBIT),
                        cell(row, profile.vouchers(), MdbMappingProfile.VOUCHER_CREDIT)));
            }
        }
        return new MappingResult(new LegacyMigration.Source(skus, parties, stocks, items, vouchers), issues);
    }

    private static MdbTable usable(Map<String, MdbTable> byName, MdbMappingProfile.Entity entity,
                                   String object, List<LegacyMigration.Issue> issues) {
        var table = byName.get(entity.table());
        if (table == null) {
            issues.add(new LegacyMigration.Issue(object, entity.table(), "MISSING_TABLE",
                    "源库缺少映射表：" + entity.table()));
            return null;
        }
        var missing = new ArrayList<String>();
        for (var column : new java.util.LinkedHashSet<>(entity.fields().values())) {
            if (!table.columns().contains(column)) missing.add(column);
        }
        if (!missing.isEmpty()) {
            for (var column : missing) {
                issues.add(new LegacyMigration.Issue(object, entity.table(), "MISSING_COLUMN",
                        "源表缺少映射列：" + column));
            }
            return null;
        }
        return table;
    }

    private static String cell(Map<String, String> row, MdbMappingProfile.Entity entity, String field) {
        return row.getOrDefault(entity.column(field), "");
    }

    private static Integer wholeNumber(String raw) {
        if (raw == null || raw.isBlank()) return null;
        try {
            var value = new BigDecimal(raw);
            var stripped = value.stripTrailingZeros();
            if (stripped.scale() > 0) return null;
            return stripped.intValueExact();
        } catch (NumberFormatException | ArithmeticException error) {
            return null;
        }
    }

    private static Boolean receivable(String raw) {
        var value = raw.toUpperCase(Locale.ROOT);
        if (value.equals("应收") || value.equals("AR") || value.equals("RECEIVABLE")
                || value.equals("CUSTOMER")) return true;
        if (value.equals("应付") || value.equals("AP") || value.equals("PAYABLE")
                || value.equals("SUPPLIER")) return false;
        return null;
    }
}
