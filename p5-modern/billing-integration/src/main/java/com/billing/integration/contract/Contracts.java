package com.billing.integration.contract;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** R11 业务契约：会话、权限、查询、DTO 与端口。只依赖 JDK，不依赖正式业务/数据库。 */
public final class Contracts {
    private Contracts() {}

    public enum Module { PROCUREMENT, SALES, INVENTORY, SETTLEMENT, REPORTS, DECISIONS }

    public enum ErrorCode {
        NO_SESSION, STALE_SESSION, MODULE_DENIED, WAREHOUSE_DENIED, COST_DENIED, EXPORT_DENIED,
        INVALID_ARGUMENT, NOT_FOUND, NOT_SUPPORTED
    }

    public static final class AccessDeniedException extends RuntimeException {
        private final ErrorCode code;
        public AccessDeniedException(ErrorCode code, String message) {
            super(message);
            this.code = code;
        }
        public ErrorCode code() { return code; }
    }

    /** 当前登录身份。界面不能提交 operatorId；适配器只读取该上下文。 */
    public record SessionContext(long userId, long operatorId, String displayName, Set<Module> modules,
                                 Set<Long> warehouses, boolean cost, boolean export, boolean readOnly,
                                 long generation) {
        public SessionContext {
            modules = Set.copyOf(modules);
            warehouses = Set.copyOf(warehouses);
        }
        public boolean has(Module module) { return modules.contains(module); }
        public boolean canSee(long warehouseId) { return warehouses.contains(warehouseId); }
        public boolean canCost() { return cost; }
        public boolean canExport() { return export; }
        public boolean canWrite() { return !readOnly; }
    }

    public interface SessionStore {
        SessionContext current();
        void switchTo(SessionContext context);
        void revokeModule(Module module);
        void revokeWarehouse(long warehouseId);
        void revokeCost();
        void revokeExport();
        long generation();
    }

    public record PageRequest(int page, int size, String sortKey, boolean descending) {
        public PageRequest {
            if (page < 0) throw new AccessDeniedException(ErrorCode.INVALID_ARGUMENT, "页码不能为负。");
            if (size < 1 || size > 200) throw new AccessDeniedException(ErrorCode.INVALID_ARGUMENT, "每页数量需在 1–200。");
            sortKey = sortKey == null ? "" : sortKey;
        }
        public static PageRequest first(int size) { return new PageRequest(0, size, "", false); }
    }

    public record PageResult<T>(List<T> rows, long total, int page, int size) {
        public PageResult {
            rows = List.copyOf(rows);
            if (total < rows.size()) throw new IllegalArgumentException("total 不能小于当前页行数。");
        }
    }

    public record BusinessQuery(String search, String status, Long warehouseId, PageRequest page) {
        public BusinessQuery {
            search = search == null ? "" : search.strip();
            status = status == null ? "" : status;
            page = page == null ? PageRequest.first(20) : page;
            if (warehouseId != null && warehouseId <= 0) {
                throw new AccessDeniedException(ErrorCode.INVALID_ARGUMENT, "仓库参数无效。");
            }
        }
        public static BusinessQuery all() { return new BusinessQuery("", "", null, PageRequest.first(50)); }
    }

    // ---------- DTO ----------

    public record OrderSummary(long id, String number, String party, long warehouseId, String warehouseName,
                               String status, int planned, int completed, BigDecimal amount, String date) {}

    public record OrderLine(int lineNo, String sku, int quantity, BigDecimal price, int fulfilled) {
        public int remaining() { return quantity - fulfilled; }
    }

    public record OrderDetail(OrderSummary summary, List<OrderLine> lines, String partner) {
        public OrderDetail { lines = List.copyOf(lines); }
    }

    public record StockBalance(String sku, String name, long warehouseId, String warehouseName,
                               int onHand, int reserved, int inspection, int damaged, int unsaleable,
                               int inTransit, BigDecimal unitCost) {
        public int physical() { return onHand + reserved + inspection + damaged + unsaleable; }
        public int sellable() { return onHand; }
        public int inventoryPosition() { return onHand + inTransit; }
    }

    public record StockMovement(long id, String sku, String type, long warehouseId, String warehouseName,
                                int quantity, String reference) {}

    public record SkuCard(String sku, String name, BigDecimal unitCost, int totalOnHand,
                          List<StockBalance> balances) {
        public SkuCard { balances = List.copyOf(balances); }
    }

    public record FundAccount(String account, BigDecimal opening, BigDecimal balance) {}

    public record FundFlow(long id, String account, String reference, BigDecimal amount, String description) {}

    public record OpenItemView(long id, String party, boolean receivable, BigDecimal original,
                               BigDecimal remaining, String date) {}

    public record ReportResult(String reportId, List<String> columns, List<List<String>> rows, long total,
                               boolean costIncluded, String availability) {
        public ReportResult {
            columns = List.copyOf(columns);
            rows = rows.stream().map(List::copyOf).toList();
        }
    }

    public record DecisionInput(String sku, String warehouse, int[] history, int onHand, int incoming,
                                int leadDays, double leadSigma, int moq, int pack, BigDecimal unitCost,
                                String supplier) {
        public DecisionInput { history = history.clone(); }
        public int[] historyCopy() { return history.clone(); }
    }

    public record RiskFlag(String id, String sku, String warehouse, String type, String severity,
                           String evidence) {}

    public record ReplenishmentSuggestion(String sku, String warehouse, int inventoryPosition, int safety,
                                          int suggestedQuantity, BigDecimal capital, String supplier,
                                          String priority) {}

    public record ForecastView(String sku, String warehouse, int horizon, int total, String model,
                               double mae, String sufficiency) {}

    public record TransferSuggestion(String sku, long sourceWarehouse, long targetWarehouse, int quantity,
                                     int sourceSurplus, int targetShortage, String priority) {}

    public record DecisionSnapshot(List<DecisionInput> inputs, List<RiskFlag> risks,
                                   List<ReplenishmentSuggestion> suggestions, List<TransferSuggestion> transfers,
                                   List<ForecastView> forecasts, String engineNote) {
        public DecisionSnapshot {
            inputs = List.copyOf(inputs); risks = List.copyOf(risks);
            suggestions = List.copyOf(suggestions); transfers = List.copyOf(transfers);
            forecasts = List.copyOf(forecasts);
        }
    }

    // ---------- 端口 ----------

    public interface OrderReadPort {
        Module module();
        PageResult<OrderSummary> search(BusinessQuery query);
        OrderDetail detail(long orderId);
    }

    public interface InventoryReadPort {
        PageResult<StockBalance> balances(BusinessQuery query);
        PageResult<StockMovement> movements(BusinessQuery query);
        SkuCard skuCard(String sku);
        PageResult<TransferSuggestion> transferPlans(BusinessQuery query);
    }

    public interface SettlementReadPort {
        PageResult<FundFlow> flows(BusinessQuery query);
        PageResult<OpenItemView> openItems(BusinessQuery query);
        FundAccount account();
    }

    public record VoucherSummary(long id, String number, String date, String status, long warehouseId,
                                 String warehouseName, String sourceRef, BigDecimal debitTotal,
                                 BigDecimal creditTotal, boolean amountsMasked) {}

    public record VoucherLine(int lineNo, String account, BigDecimal debit, BigDecimal credit, String summary) {}

    public record VoucherDetail(VoucherSummary summary, List<VoucherLine> lines) {
        public VoucherDetail { lines = List.copyOf(lines); }
    }

    public interface VoucherReadPort {
        PageResult<VoucherSummary> search(BusinessQuery query);
        VoucherDetail detail(long voucherId);
        String export(BusinessQuery query);
    }

    public interface ReportReadPort {
        List<ReportDefinition> definitions();
        ReportResult run(String reportId, BusinessQuery query);
        /** 导出为 CSV 文本（不写文件）；独立校验 EXPORT，成本报表另需 COST。 */
        String export(String reportId, BusinessQuery query);
    }

    public interface InventoryDecisionReadPort {
        DecisionSnapshot snapshot(double serviceLevel, int horizon);
        List<ForecastView> forecasts(int horizon);
    }

    /** 字段级聚合语义：由报表定义显式声明，禁止按列位置推断。 */
    public enum Aggregation { SUM, COUNT, COUNT_DISTINCT, AVERAGE, MIN, MAX, NONE }

    public record FieldMeta(String key, String label, String type, List<String> operators,
                            boolean costSensitive, Aggregation aggregation) {
        public FieldMeta {
            operators = List.copyOf(operators);
            aggregation = aggregation == null ? Aggregation.NONE : aggregation;
        }
        /** 兼容旧定义：未声明聚合语义时按 NONE 处理，绝不猜测。 */
        public FieldMeta(String key, String label, String type, List<String> operators,
                         boolean costSensitive) {
            this(key, label, type, operators, costSensitive, Aggregation.NONE);
        }
    }

    public enum ReportAvailability { AVAILABLE, DEFINITION_ONLY }

    public record ReportDefinition(String id, String title, String source, boolean costSensitive,
                                   boolean warehouseScoped, boolean exportRequiresPermission,
                                   List<FieldMeta> fields, List<String> groupable, List<String> sortable,
                                   String summaryPolicy, ReportAvailability availability) {
        public ReportDefinition {
            fields = List.copyOf(fields); groupable = List.copyOf(groupable); sortable = List.copyOf(sortable);
        }
    }

    public record MetricDefinition(String id, String title, String formula, String sourceModel,
                                   String status, String decision) {}

    public record SessionAudit(long generation, String event, long atEpochMillis) {}

    public record NamedValue(String name, BigDecimal value) {}

    public static <T> List<T> page(List<T> rows, PageRequest request) {
        int from = Math.min(request.page() * request.size(), rows.size());
        int to = Math.min(from + request.size(), rows.size());
        return rows.subList(from, to);
    }

    public static String text(Object value) {
        if (value == null) return "";
        if (value instanceof BigDecimal decimal) return decimal.toPlainString();
        return String.valueOf(value);
    }

    public static Map<String, BigDecimal> emptyTotals() { return Map.of(); }
}
