package com.billing.integration.migration;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * R12-06 旧系统迁移引擎（隔离合成源；不解析真实 MDB、不写正式账本）。
 * 流程：映射 → 校验/隔离 → 预览 → 提交（可回滚/幂等）→ 对账。
 * 真实 MDB 解码未验证：本引擎仅验证映射/校验/提交/对账逻辑。
 */
public final class LegacyMigration {
    public record Sku(String code, String name, String unit, String rawCost, String rawPrice) {}
    public record Party(String code, String name, String kind) {}
    public record StockRow(String skuCode, String warehouseCode, int quantity, String rawUnitCost) {}
    public record OpenItem(String documentNo, String partyCode, boolean receivable, String rawOriginal,
                           String rawRemaining, String date) {}
    public record Voucher(String number, String date, String debit, String credit) {}

    public record Source(List<Sku> skus, List<Party> parties, List<StockRow> stocks,
                         List<OpenItem> openItems, List<Voucher> vouchers) {
        public Source {
            skus = List.copyOf(skus); parties = List.copyOf(parties); stocks = List.copyOf(stocks);
            openItems = List.copyOf(openItems); vouchers = List.copyOf(vouchers);
        }
    }

    public record Issue(String object, String reference, String type, String detail) {}

    public record Plan(Source source, List<Sku> skus, List<Party> parties, List<StockRow> stocks,
                       List<OpenItem> openItems, List<Voucher> vouchers, List<Issue> issues,
                       String checksum) {
        public Plan {
            skus = List.copyOf(skus); parties = List.copyOf(parties); stocks = List.copyOf(stocks);
            openItems = List.copyOf(openItems); vouchers = List.copyOf(vouchers); issues = List.copyOf(issues);
        }
        public boolean clean() { return issues.isEmpty(); }
    }

    public record Target(List<Sku> skus, List<Party> parties, List<StockRow> stocks,
                         List<OpenItem> openItems, List<Voucher> vouchers) {
        public Target {
            skus = List.copyOf(skus); parties = List.copyOf(parties); stocks = List.copyOf(stocks);
            openItems = List.copyOf(openItems); vouchers = List.copyOf(vouchers);
        }
        public static Target empty() { return new Target(List.of(), List.of(), List.of(), List.of(), List.of()); }
    }

    public record Difference(String object, String key, String source, String target) {}

    public record Reconciliation(Map<String, Integer> sourceCounts, Map<String, Integer> targetCounts,
                                 List<Difference> differences, boolean balanced) {
        public Reconciliation {
            sourceCounts = Map.copyOf(sourceCounts); targetCounts = Map.copyOf(targetCounts);
            differences = List.copyOf(differences);
        }
    }

    public static final class TargetStore {
        private Target current = Target.empty();
        private final Set<String> applied = new HashSet<>();
        public Target current() { return current; }
        public boolean applied(String checksum) { return applied.contains(checksum); }
        void commit(Target next, String checksum) { current = next; applied.add(checksum); }
        Set<String> appliedChecksums() { return Set.copyOf(applied); }
        void restore(Target target, Set<String> checksums) {
            current = target;
            applied.clear();
            applied.addAll(checksums);
        }
        public void reset() { current = Target.empty(); applied.clear(); }
    }

    private LegacyMigration() {}

    public static Plan plan(Source source) {
        var issues = new ArrayList<Issue>();
        var skus = new ArrayList<Sku>();
        var codes = new HashSet<String>();
        for (var sku : source.skus()) {
            String code = text(sku.code());
            if (code.isEmpty() || !codes.add(code)) {
                issues.add(new Issue("SKU", code, "DUPLICATE_OR_EMPTY_KEY", "商品编码重复或为空"));
                continue;
            }
            if (text(sku.name()).isEmpty()) {
                issues.add(new Issue("SKU", code, "MISSING_NAME", "商品名称为空"));
                continue;
            }
            if (money(sku.rawCost()) == null || money(sku.rawPrice()) == null) {
                issues.add(new Issue("SKU", code, "INVALID_MONEY", "成本或售价格式无效"));
                continue;
            }
            skus.add(new Sku(code, sku.name().strip(), text(sku.unit()).isEmpty() ? "件" : sku.unit().strip(),
                    canonical(sku.rawCost()), canonical(sku.rawPrice())));
        }
        var parties = new ArrayList<Party>();
        var partyCodes = new HashSet<String>();
        for (var party : source.parties()) {
            String code = text(party.code());
            if (code.isEmpty() || !partyCodes.add(code)) {
                issues.add(new Issue("PARTY", code, "DUPLICATE_OR_EMPTY_KEY", "往来单位编码重复或为空"));
                continue;
            }
            if (!List.of("CUSTOMER", "SUPPLIER").contains(text(party.kind()).toUpperCase(Locale.ROOT))) {
                issues.add(new Issue("PARTY", code, "INVALID_KIND", "往来类型必须为 CUSTOMER/SUPPLIER"));
                continue;
            }
            parties.add(new Party(code, text(party.name()).strip(), party.kind().toUpperCase(Locale.ROOT)));
        }
        var stocks = new ArrayList<StockRow>();
        var warehouses = Set.of("A", "B");
        var stockKeys = new HashSet<String>();
        for (var stock : source.stocks()) {
            String skuCode = text(stock.skuCode());
            String warehouseCode = text(stock.warehouseCode());
            String key = skuCode + "@" + warehouseCode;
            if (!codes.contains(skuCode)) {
                issues.add(new Issue("STOCK", key, "ORPHAN_SKU", "库存引用了不存在的商品"));
                continue;
            }
            if (!warehouses.contains(warehouseCode)) {
                issues.add(new Issue("STOCK", key, "UNKNOWN_WAREHOUSE", "仓库不在允许范围"));
                continue;
            }
            if (stock.quantity() < 0) {
                issues.add(new Issue("STOCK", key, "NEGATIVE_STOCK", "负库存被隔离，需人工处理"));
                continue;
            }
            if (money(stock.rawUnitCost()) == null) {
                issues.add(new Issue("STOCK", key, "INVALID_COST", "单位成本格式无效，不能编造成本"));
                continue;
            }
            if (!stockKeys.add(key)) {
                issues.add(new Issue("STOCK", key, "DUPLICATE_STOCK_KEY",
                        "同一商品/仓库出现多行库存，禁止猜测合并"));
                continue;
            }
            stocks.add(new StockRow(skuCode, warehouseCode, stock.quantity(),
                    canonical(stock.rawUnitCost())));
        }
        var openItems = new ArrayList<OpenItem>();
        for (var item : source.openItems()) {
            String no = text(item.documentNo());
            String partyCode = text(item.partyCode());
            if (!partyCodes.contains(partyCode)) {
                issues.add(new Issue("OPEN_ITEM", no, "ORPHAN_PARTY", "往来单据引用了不存在的单位"));
                continue;
            }
            BigDecimal original = money(item.rawOriginal());
            BigDecimal remaining = money(item.rawRemaining());
            if (original == null || remaining == null || original.signum() < 0 || remaining.signum() < 0
                    || remaining.compareTo(original) > 0) {
                issues.add(new Issue("OPEN_ITEM", no, "INVALID_AMOUNT", "原始/未结金额非法"));
                continue;
            }
            LocalDate date = date(item.date());
            if (date == null) {
                issues.add(new Issue("OPEN_ITEM", no, "INVALID_DATE", "日期格式无效"));
                continue;
            }
            openItems.add(new OpenItem(no, partyCode, item.receivable(), canonical(item.rawOriginal()),
                    canonical(item.rawRemaining()), date.toString()));
        }
        var vouchers = new ArrayList<Voucher>();
        var voucherNumbers = new HashSet<String>();
        for (var voucher : source.vouchers()) {
            String number = text(voucher.number());
            BigDecimal debit = money(voucher.debit());
            BigDecimal credit = money(voucher.credit());
            if (debit == null || credit == null || debit.compareTo(credit) != 0) {
                issues.add(new Issue("VOUCHER", number, "UNBALANCED",
                        "借贷不平衡，禁止自动调平"));
                continue;
            }
            LocalDate date = date(voucher.date());
            if (date == null) {
                issues.add(new Issue("VOUCHER", number, "INVALID_DATE", "日期格式无效"));
                continue;
            }
            if (!voucherNumbers.add(number)) {
                issues.add(new Issue("VOUCHER", number, "DUPLICATE_VOUCHER_NUMBER",
                        "凭证号重复，禁止覆盖或猜测"));
                continue;
            }
            vouchers.add(new Voucher(number, date.toString(), canonical(voucher.debit()),
                    canonical(voucher.credit())));
        }
        var checksum = fingerprint(source);
        return new Plan(source, skus, parties, stocks, openItems, vouchers, issues, checksum);
    }

    /** 提交到隔离目标：失败回滚、重复执行不重复导入。 */
    public static Target apply(Plan plan, TargetStore store, boolean failMidway) {
        if (store.applied(plan.checksum())) return store.current();
        var previous = store.current();
        var previousApplied = store.appliedChecksums();
        var target = new Target(
                concat(previous.skus(), plan.skus()),
                concat(previous.parties(), plan.parties()),
                concat(previous.stocks(), plan.stocks()),
                concat(previous.openItems(), plan.openItems()),
                concat(previous.vouchers(), plan.vouchers()));
        try {
            if (failMidway) throw new IllegalStateException("注入故障：提交中途失败。");
            store.commit(target, plan.checksum());
            return target;
        } catch (RuntimeException error) {
            store.restore(previous, previousApplied);
            throw error;
        }
    }

    public static Reconciliation reconcile(Source source, Target target) {
        var sourceCounts = new LinkedHashMap<String, Integer>();
        sourceCounts.put("skus", source.skus().size());
        sourceCounts.put("parties", source.parties().size());
        sourceCounts.put("stocks", source.stocks().size());
        sourceCounts.put("openItems", source.openItems().size());
        sourceCounts.put("vouchers", source.vouchers().size());
        var targetCounts = new LinkedHashMap<String, Integer>();
        targetCounts.put("skus", target.skus().size());
        targetCounts.put("parties", target.parties().size());
        targetCounts.put("stocks", target.stocks().size());
        targetCounts.put("openItems", target.openItems().size());
        targetCounts.put("vouchers", target.vouchers().size());
        var differences = new ArrayList<Difference>();
        for (var key : sourceCounts.keySet()) {
            if (!sourceCounts.get(key).equals(targetCounts.get(key))) {
                differences.add(new Difference(key, "*", String.valueOf(sourceCounts.get(key)),
                        String.valueOf(targetCounts.get(key))));
            }
        }
        var sourceQty = source.stocks().stream().mapToInt(StockRow::quantity).sum();
        var targetQty = target.stocks().stream().mapToInt(StockRow::quantity).sum();
        if (sourceQty != targetQty) {
            differences.add(new Difference("stock", "quantity", String.valueOf(sourceQty),
                    String.valueOf(targetQty)));
        }
        var sourceAr = source.openItems().stream().filter(OpenItem::receivable).map(OpenItem::rawRemaining)
                .map(LegacyMigration::money).filter(java.util.Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        var targetAr = target.openItems().stream().filter(OpenItem::receivable).map(OpenItem::rawRemaining)
                .map(LegacyMigration::money).reduce(BigDecimal.ZERO, BigDecimal::add);
        if (sourceAr.compareTo(targetAr) != 0) {
            differences.add(new Difference("ar", "remaining", sourceAr.toPlainString(),
                    targetAr.toPlainString()));
        }
        return new Reconciliation(sourceCounts, targetCounts, differences, differences.isEmpty());
    }

    private static <T> List<T> concat(List<T> left, List<T> right) {
        var all = new ArrayList<T>(left);
        all.addAll(right);
        return all;
    }

    /** 内容指纹：相同数量但不同记录不得被当作已迁移而跳过。 */
    static String fingerprint(Source source) {
        var text = new StringBuilder();
        for (var sku : source.skus()) {
            append(text, "SKU", sku.code(), sku.name(), sku.unit(), sku.rawCost(), sku.rawPrice());
        }
        for (var party : source.parties()) {
            append(text, "PARTY", party.code(), party.name(), party.kind());
        }
        for (var stock : source.stocks()) {
            append(text, "STOCK", stock.skuCode(), stock.warehouseCode(),
                    String.valueOf(stock.quantity()), stock.rawUnitCost());
        }
        for (var item : source.openItems()) {
            append(text, "OPEN_ITEM", item.documentNo(), item.partyCode(), String.valueOf(item.receivable()),
                    item.rawOriginal(), item.rawRemaining(), item.date());
        }
        for (var voucher : source.vouchers()) {
            append(text, "VOUCHER", voucher.number(), voucher.date(), voucher.debit(), voucher.credit());
        }
        try {
            var digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(text.toString().getBytes(StandardCharsets.UTF_8)), 0, 12);
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException("SHA-256 不可用", error);
        }
    }

    private static void append(StringBuilder text, String type, String... values) {
        text.append(type);
        for (var value : values) text.append('\u0000').append(Objects.toString(value, ""));
        text.append('\n');
    }

    private static String text(String value) { return value == null ? "" : value.strip(); }

    public static BigDecimal money(String raw) {
        if (raw == null || raw.isBlank()) return null;
        try {
            var value = new BigDecimal(raw.strip()).setScale(2, RoundingMode.HALF_UP);
            if (value.abs().compareTo(new BigDecimal("1000000000000")) > 0) return null;
            return value;
        } catch (NumberFormatException error) {
            return null;
        }
    }

    public static LocalDate date(String raw) {
        if (raw == null || raw.isBlank()) return null;
        try { return LocalDate.parse(raw.strip()); } catch (DateTimeParseException error) { return null; }
    }

    private static String canonical(String raw) { return money(raw).toPlainString(); }
}
