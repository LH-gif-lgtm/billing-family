package com.billing.formal.isolated;

import static com.billing.integration.contract.Contracts.*;

import com.billing.app.TradeServices;
import com.billing.infra.BusinessException;
import com.billing.integration.contract.Contracts.AccessDeniedException;
import com.billing.integration.contract.Contracts.BusinessQuery;
import com.billing.integration.contract.Contracts.ErrorCode;
import com.billing.integration.contract.Contracts.ReportAvailability;
import com.billing.integration.contract.Contracts.ReportDefinition;
import com.billing.integration.contract.Contracts.ReportReadPort;
import com.billing.integration.contract.Contracts.ReportResult;
import com.billing.integration.contract.ReportCatalog;
import com.billing.integration.synthetic.Csv;
import com.billing.trade.repository.TradeFundLedgerRepository;
import com.billing.trade.repository.TradeOrderRepository;
import com.billing.trade.repository.TradePayableRepository;
import com.billing.trade.repository.TradeSettlementRepository;
import com.billing.trade.security.TradeAccessDeniedException;
import com.billing.trade.security.TradeModule;
import com.billing.trade.security.TradeOperation;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

/**
 * V4.0 隔离适配器：使用现有正式业务 Service/Repository 在<b>隔离 SQLite 测试账套</b>上执行报表读取。
 *
 * <p>边界：
 * <ul>
 *   <li>仅在开发/测试模块中使用；不进入正式应用依赖，不进入便携发行物；</li>
 *   <li>必须由调用方传入已认证的 {@link TradeServices} 与 operatorId；本类从不打开默认数据目录；</li>
 *   <li>每个数据集在执行前调用现有授权服务（模块 BROWSE / 导出 EXPORT / 成本 COST / 仓库可见性）；</li>
 *   <li>未实现的数据集明确返回 {@code NOT_SUPPORTED}，不回退 SyntheticWorld，不伪造数据。</li>
 * </ul>
 */
public final class FormalIsolatedReportAdapter implements ReportReadPort {
    /** 已实现正式隔离读取的数据集；其余保持 DEFINITION_ONLY。 */
    public static final Set<String> IMPLEMENTED = Set.of(
            "sales-orders", "purchase-orders",
            "inventory-balance", "inventory-valuation",
            "funds-accounts", "funds-flows",
            "party-ar", "party-ap", "party-summary");

    private final TradeServices trade;
    private final long operatorId;

    public FormalIsolatedReportAdapter(TradeServices trade, long operatorId) {
        if (trade == null) throw new IllegalArgumentException("TradeServices 不能为空。");
        if (operatorId <= 0) throw new IllegalArgumentException("operatorId 无效。");
        this.trade = trade;
        this.operatorId = operatorId;
    }

    @Override
    public List<ReportDefinition> definitions() {
        return ReportCatalog.definitions().stream().map(definition -> new ReportDefinition(
                definition.id(), definition.title(), "formal.isolated",
                definition.costSensitive(), definition.warehouseScoped(),
                definition.exportRequiresPermission(), definition.fields(), definition.groupable(),
                definition.sortable(), definition.summaryPolicy(),
                IMPLEMENTED.contains(definition.id())
                        ? ReportAvailability.AVAILABLE : ReportAvailability.DEFINITION_ONLY))
                .toList();
    }

    @Override
    public ReportResult run(String reportId, BusinessQuery query) {
        var definition = definition(reportId);
        if (!IMPLEMENTED.contains(reportId)) {
            throw new AccessDeniedException(ErrorCode.NOT_SUPPORTED,
                    "该数据集尚未接入正式隔离适配器：" + reportId);
        }
        var rows = rows(reportId, query == null ? BusinessQuery.all() : query);
        var page = com.billing.integration.contract.Contracts.page(rows,
                (query == null ? BusinessQuery.all() : query).page());
        return new ReportResult(reportId, labels(definition), page, rows.size(),
                definition.costSensitive(), "AVAILABLE");
    }

    @Override
    public String export(String reportId, BusinessQuery query) {
        var definition = definition(reportId);
        if (!IMPLEMENTED.contains(reportId)) {
            throw new AccessDeniedException(ErrorCode.NOT_SUPPORTED,
                    "该数据集尚未接入正式隔离适配器：" + reportId);
        }
        requireExport(reportId);
        var rows = rows(reportId, query == null ? BusinessQuery.all() : query);
        var csv = new StringBuilder();
        csv.append(Csv.line(labels(definition))).append(System.lineSeparator());
        for (var row : rows) csv.append(Csv.line(row)).append(System.lineSeparator());
        return csv.toString();
    }

    private List<List<String>> rows(String reportId, BusinessQuery query) {
        return translate(() -> switch (reportId) {
            case "sales-orders" -> orders(query, false);
            case "purchase-orders" -> orders(query, true);
            case "inventory-balance", "inventory-valuation" -> inventory(query);
            case "funds-accounts" -> fundAccounts(query);
            case "funds-flows" -> fundFlows(query);
            case "party-ar" -> receivables(query);
            case "party-ap" -> payables(query);
            case "party-summary" -> partySummary(query);
            default -> throw new AccessDeniedException(ErrorCode.NOT_SUPPORTED,
                    "该数据集尚未接入正式隔离适配器：" + reportId);
        });
    }

    // ---------- 数据集 ----------

    private List<List<String>> orders(BusinessQuery query, boolean purchase) {
        require(purchase ? TradeModule.PURCHASE : TradeModule.SALES, TradeOperation.BROWSE);
        var parties = partyNames();
        var warehouses = warehouseNames();
        var rows = new ArrayList<List<String>>();
        for (var order : trade.orders().searchVisible(operatorId,
                purchase ? "PURCHASE" : "SALES",
                blankToNull(query.search()), null, blankToNull(query.status()),
                null, null, null, null, 0, 100_000)) {
            if (query.warehouseId() != null && order.warehouseId() != query.warehouseId()) continue;
            String party = parties.getOrDefault(order.partyId(), "#" + order.partyId());
            String warehouse = warehouses.getOrDefault(order.warehouseId(), "#" + order.warehouseId());
            if (!matchesText(query.search(), order.orderNo() + party + warehouse + order.status())) continue;
            rows.add(List.of(order.orderNo(), party, warehouse, statusLabel(order.status()),
                    money(order.totalAmountMinor())));
        }
        return rows;
    }

    private List<List<String>> inventory(BusinessQuery query) {
        require(TradeModule.INVENTORY, TradeOperation.BROWSE);
        var valuation = trade.financialReportService().inventoryValuation(operatorId);
        var skus = skuCodes();
        var warehouses = warehouseNames();
        var rows = new ArrayList<List<String>>();
        for (var item : valuation) {
            String sku = skus.getOrDefault(item.skuId(), "#" + item.skuId());
            String warehouse = warehouses.getOrDefault(item.warehouseId(), "#" + item.warehouseId());
            if (query.warehouseId() != null && item.warehouseId() != query.warehouseId()) continue;
            if (!matchesText(query.search(), sku + warehouse)) continue;
            long quantity = item.quantityScaled();
            BigDecimal quantityValue = BigDecimal.valueOf(quantity, 4);
            BigDecimal amount = BigDecimal.valueOf(item.amountMinor(), 2);
            BigDecimal unitCost = quantity == 0 ? BigDecimal.ZERO
                    : amount.divide(quantityValue, 4, RoundingMode.HALF_UP);
            rows.add(List.of(sku, warehouse, quantity(quantity), quantity(quantity),
                    unitCost.stripTrailingZeros().toPlainString(), money(item.amountMinor())));
        }
        return rows;
    }

    private List<List<String>> fundAccounts(BusinessQuery query) {
        require(TradeModule.FUND, TradeOperation.BROWSE);
        var rows = new ArrayList<List<String>>();
        for (var account : trade.masterData().fundAccounts()) {
            if (!matchesText(query.search(), account.name() + account.code())) continue;
            long inflow = 0, outflow = 0;
            for (var entry : trade.fundLedger().listEntries(account.id(), null, null, null,
                    0, 100_000)) {
                if ("IN".equals(entry.direction())) inflow += entry.amountMinor();
                else outflow += entry.amountMinor();
            }
            rows.add(List.of(account.name(), money(inflow), money(outflow),
                    money(trade.fundLedger().netForAccount(account.id()))));
        }
        return rows;
    }

    private List<List<String>> fundFlows(BusinessQuery query) {
        require(TradeModule.FUND, TradeOperation.BROWSE);
        var parties = partyNames();
        var rows = new ArrayList<List<String>>();
        for (var entry : trade.fundLedger().listEntries(null, null, null, null, 0, 100_000)) {
            String reference = entry.sourceNo() == null ? "" : entry.sourceNo();
            String description = entryLabel(entry.entryType())
                    + (entry.partyId() == null ? "" : " · " + parties.getOrDefault(entry.partyId(),
                    "#" + entry.partyId()));
            if (!matchesText(query.search(), reference + description + entry.entryType())) continue;
            long signed = "OUT".equals(entry.direction()) ? -entry.amountMinor() : entry.amountMinor();
            rows.add(List.of(entry.entryType() + "-" + entry.entryId(), reference,
                    money(signed), description));
        }
        return rows;
    }

    private List<List<String>> receivables(BusinessQuery query) {
        require(TradeModule.RECEIVABLE_PAYABLE, TradeOperation.BROWSE);
        var parties = partyNames();
        var rows = new ArrayList<List<String>>();
        for (var item : trade.settlements().listReceivables(null, null, null, null, 100_000)) {
            if (item.balanceMinor() <= 0 || "VOID".equals(item.status())) continue;
            if (!statusMatches(query.status(), item.status())) continue;
            var document = trade.documents().find(item.documentId()).orElse(null);
            String no = document == null ? "#" + item.documentId() : document.documentNo();
            String date = document == null ? "" : document.documentDate().toString();
            String party = parties.getOrDefault(item.partyId(), "#" + item.partyId());
            String text = no + party + date + item.status();
            if (!matchesText(query.search(), text)) continue;
            rows.add(List.of(no, party, money(item.balanceMinor()), date));
        }
        return rows;
    }

    private List<List<String>> payables(BusinessQuery query) {
        require(TradeModule.RECEIVABLE_PAYABLE, TradeOperation.BROWSE);
        var parties = partyNames();
        var rows = new ArrayList<List<String>>();
        for (var item : trade.payables().listAll(100_000)) {
            if (item.balanceMinor() <= 0 || "VOID".equals(item.status())) continue;
            if (!statusMatches(query.status(), item.status())) continue;
            var document = trade.documents().find(item.documentId()).orElse(null);
            String no = document == null ? "#" + item.documentId() : document.documentNo();
            String date = document == null ? "" : document.documentDate().toString();
            String party = parties.getOrDefault(item.partyId(), "#" + item.partyId());
            String text = no + party + date + item.status();
            if (!matchesText(query.search(), text)) continue;
            rows.add(List.of(no, party, money(item.balanceMinor()), date));
        }
        return rows;
    }

    private List<List<String>> partySummary(BusinessQuery query) {
        require(TradeModule.RECEIVABLE_PAYABLE, TradeOperation.BROWSE);
        var parties = partyNames();
        var ar = new LinkedHashMap<Long, long[]>();
        for (var item : trade.settlements().listReceivables(null, null, null, null, 100_000)) {
            if (item.balanceMinor() <= 0 || "VOID".equals(item.status())) continue;
            ar.computeIfAbsent(item.partyId(), unused -> new long[2])[0] += item.balanceMinor();
            ar.get(item.partyId())[1]++;
        }
        var ap = new LinkedHashMap<Long, long[]>();
        for (var item : trade.payables().listAll(100_000)) {
            if (item.balanceMinor() <= 0 || "VOID".equals(item.status())) continue;
            ap.computeIfAbsent(item.partyId(), unused -> new long[2])[0] += item.balanceMinor();
            ap.get(item.partyId())[1]++;
        }
        var ids = new java.util.TreeSet<Long>();
        ids.addAll(ar.keySet());
        ids.addAll(ap.keySet());
        var rows = new ArrayList<List<String>>();
        for (long partyId : ids) {
            String party = parties.getOrDefault(partyId, "#" + partyId);
            if (!matchesText(query.search(), party)) continue;
            long[] a = ar.getOrDefault(partyId, new long[2]);
            long[] b = ap.getOrDefault(partyId, new long[2]);
            rows.add(List.of(party, money(a[0]), money(b[0]), String.valueOf(a[1] + b[1])));
        }
        return rows;
    }

    // ---------- 权限与异常 ----------

    private void require(TradeModule module, TradeOperation operation) {
        try {
            trade.authorization().require(operatorId, module, operation);
        } catch (TradeAccessDeniedException error) {
            throw new AccessDeniedException(ErrorCode.MODULE_DENIED, error.getMessage());
        }
    }

    private void requireExport(String reportId) {
        try {
            trade.authorization().require(operatorId, moduleFor(reportId), TradeOperation.EXPORT);
        } catch (TradeAccessDeniedException error) {
            throw new AccessDeniedException(ErrorCode.EXPORT_DENIED, error.getMessage());
        }
    }

    private static TradeModule moduleFor(String reportId) {
        if (reportId.startsWith("sales-orders")) return TradeModule.SALES;
        if (reportId.startsWith("purchase-orders")) return TradeModule.PURCHASE;
        if (reportId.startsWith("inventory")) return TradeModule.INVENTORY;
        if (reportId.startsWith("funds")) return TradeModule.FUND;
        return TradeModule.RECEIVABLE_PAYABLE;
    }

    private <T> T translate(Supplier<T> work) {
        try {
            return work.get();
        } catch (AccessDeniedException error) {
            throw error;
        } catch (TradeAccessDeniedException error) {
            throw new AccessDeniedException(mapCode(error.getMessage()), error.getMessage());
        } catch (BusinessException error) {
            throw new AccessDeniedException(ErrorCode.INVALID_ARGUMENT, error.getMessage());
        }
    }

    private static ErrorCode mapCode(String message) {
        String text = message == null ? "" : message;
        if (text.contains("成本") || text.toUpperCase(Locale.ROOT).contains("COST")) return ErrorCode.COST_DENIED;
        if (text.contains("仓库")) return ErrorCode.WAREHOUSE_DENIED;
        if (text.contains("导出")) return ErrorCode.EXPORT_DENIED;
        return ErrorCode.MODULE_DENIED;
    }

    // ---------- 查询/格式辅助 ----------

    private ReportDefinition definition(String reportId) {
        return definitions().stream().filter(item -> item.id().equals(reportId))
                .findFirst().orElseThrow(() -> new AccessDeniedException(ErrorCode.NOT_FOUND,
                        "数据集不存在：" + reportId));
    }

    private static List<String> labels(ReportDefinition definition) {
        return definition.fields().stream().map(field -> field.label()).toList();
    }

    private Map<Long, String> partyNames() {
        var result = new HashMap<Long, String>();
        for (var party : trade.masterData().listParties()) result.put(party.id(), party.name());
        return result;
    }

    private Map<Long, String> warehouseNames() {
        var result = new HashMap<Long, String>();
        for (var warehouse : trade.masterData().listWarehouses()) {
            result.put(warehouse.id(), warehouse.name());
        }
        return result;
    }

    private Map<Long, String> skuCodes() {
        var result = new HashMap<Long, String>();
        for (var sku : trade.masterData().listSkus()) result.put(sku.id(), sku.skuCode());
        return result;
    }

    private static String money(long minor) {
        return BigDecimal.valueOf(minor, 2).toPlainString();
    }

    private static String quantity(long scaled) {
        return BigDecimal.valueOf(scaled, 4).toPlainString();
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    private static boolean statusMatches(String requested, String actual) {
        String filter = blankToNull(requested);
        return filter == null || actual.equals(filter);
    }

    private static boolean matchesText(String search, String value) {
        String term = search == null ? "" : search.strip().toLowerCase(Locale.ROOT);
        return term.isEmpty() || value.toLowerCase(Locale.ROOT).contains(term);
    }

    private static String statusLabel(String status) {
        return switch (status) {
            case "DRAFT" -> "草稿";
            case "SUBMITTED" -> "已提交";
            case "APPROVED" -> "已审核";
            case "PARTIALLY_FULFILLED" -> "部分执行";
            case "COMPLETED" -> "已完成";
            case "CANCELLED" -> "已取消";
            case "CLOSED" -> "已关闭";
            default -> status;
        };
    }

    private static String entryLabel(String type) {
        return switch (type) {
            case "CUSTOMER_RECEIPT" -> "客户收款";
            case "SUPPLIER_PAYMENT" -> "供应商付款";
            case "INTERNAL_TRANSFER" -> "内部转账";
            case "REFUND" -> "退款";
            case "REFUND_PAYMENT" -> "退款支付";
            case "REFUND_PAYMENT_REVERSAL" -> "退款支付冲正";
            case "REVERSAL" -> "资金冲正";
            default -> type;
        };
    }
}
