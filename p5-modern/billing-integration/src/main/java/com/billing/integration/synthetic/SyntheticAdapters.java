package com.billing.integration.synthetic;

import static com.billing.integration.contract.Contracts.*;
import com.billing.integration.contract.Contracts.Module;
import com.billingmodern.inventory.InventoryIntelligence;
import static com.billing.integration.contract.ReportCatalog.definitions;
import static com.billing.integration.contract.ReportCatalog.metrics;
import static com.billing.integration.synthetic.SyntheticSessions.require;

import com.billing.integration.contract.Contracts;
import com.billing.integration.contract.ReportCatalog;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;

/** 合成适配器：采购/销售/库存/结算/报表/智能库存。统一使用 SyntheticWorld 与当前会话。 */
public final class SyntheticAdapters {
    private static final BigDecimal TRANSFER_UNIT_COST = new BigDecimal("1.50");
    private final SyntheticWorld world;
    private final SessionStore sessions;

    public SyntheticAdapters(SyntheticWorld world, SessionStore sessions) {
        this.world = world;
        this.sessions = sessions;
    }

    public SyntheticWorld world() { return world; }
    public SessionStore sessions() { return sessions; }

    private static BigDecimal qty(BigDecimal price, int quantity) {
        return price.multiply(BigDecimal.valueOf(quantity)).setScale(2, RoundingMode.HALF_UP);
    }

    private static String search(OrderSummary summary) {
        return (summary.number() + summary.party() + summary.warehouseName() + summary.status())
                .toLowerCase(Locale.ROOT);
    }

    private OrderSummary summary(SyntheticWorld.Order order) {
        return new OrderSummary(order.id, order.number, order.party, order.warehouseId,
                world.warehouseName(order.warehouseId), order.status.label, order.planned(),
                order.completed(), order.amount(), order.date);
    }

    private <T> PageResult<T> page(List<T> rows, BusinessQuery query) {
        var paged = Contracts.page(rows, query.page());
        return new PageResult<>(paged, rows.size(), query.page().page(), query.page().size());
    }

    private List<SyntheticWorld.Order> orders(boolean purchase, BusinessQuery query, SessionContext session) {
        if (query.warehouseId() != null && !session.canSee(query.warehouseId())) {
            throw new AccessDeniedException(ErrorCode.WAREHOUSE_DENIED, "当前身份未获授权访问该仓。");
        }
        return world.orders().stream()
                .filter(order -> order.purchase == purchase)
                .filter(order -> session.canSee(order.warehouseId))
                .filter(order -> query.warehouseId() == null || order.warehouseId == query.warehouseId())
                .filter(order -> query.status().isBlank() || order.status.label.equals(query.status()))
                .filter(order -> query.search().isBlank() || (order.number + order.party)
                        .toLowerCase(Locale.ROOT).contains(query.search().toLowerCase(Locale.ROOT)))
                .sorted(Comparator.comparing(order -> order.number))
                .toList();
    }

    public final class PurchaseAdapter implements OrderReadPort {
        @Override public Module module() { return Module.PROCUREMENT; }

        @Override public PageResult<OrderSummary> search(BusinessQuery query) {
            var session = require(sessions, Module.PROCUREMENT, query.warehouseId(), false, false);
            return page(orders(true, query, session).stream().map(SyntheticAdapters.this::summary).toList(), query);
        }

        @Override public OrderDetail detail(long orderId) {
            var session = require(sessions, Module.PROCUREMENT, null, false, false);
            var order = world.order(orderId);
            if (order.purchase == false) throw new AccessDeniedException(ErrorCode.NOT_FOUND, "采购单不存在。");
            if (!session.canSee(order.warehouseId)) throw new AccessDeniedException(ErrorCode.WAREHOUSE_DENIED,
                    "当前身份未获授权访问该仓。");
            var lines = order.lines().stream()
                    .map(line -> new OrderLine(order.lines().indexOf(line) + 1, line.sku, line.quantity,
                            line.price, line.fulfilled)).toList();
            return new OrderDetail(summary(order), lines, order.party);
        }
    }

    public final class SalesAdapter implements OrderReadPort {
        @Override public Module module() { return Module.SALES; }

        @Override public PageResult<OrderSummary> search(BusinessQuery query) {
            var session = require(sessions, Module.SALES, query.warehouseId(), false, false);
            return page(orders(false, query, session).stream().map(SyntheticAdapters.this::summary).toList(), query);
        }

        @Override public OrderDetail detail(long orderId) {
            var session = require(sessions, Module.SALES, null, false, false);
            var order = world.order(orderId);
            if (order.purchase) throw new AccessDeniedException(ErrorCode.NOT_FOUND, "销售单不存在。");
            if (!session.canSee(order.warehouseId)) throw new AccessDeniedException(ErrorCode.WAREHOUSE_DENIED,
                    "当前身份未获授权访问该仓。");
            var lines = order.lines().stream()
                    .map(line -> new OrderLine(order.lines().indexOf(line) + 1, line.sku, line.quantity,
                            line.price, line.fulfilled)).toList();
            return new OrderDetail(summary(order), lines, order.party);
        }
    }

    public final class InventoryAdapter implements InventoryReadPort {
        @Override public PageResult<StockBalance> balances(BusinessQuery query) {
            var session = require(sessions, Module.INVENTORY, query.warehouseId(), false, false);
            var rows = world.stock().stream()
                    .filter(stock -> session.canSee(stock.warehouseId))
                    .filter(stock -> query.warehouseId() == null || stock.warehouseId == query.warehouseId())
                    .filter(stock -> query.search().isBlank() || (stock.sku + stock.name)
                            .toLowerCase(Locale.ROOT).contains(query.search().toLowerCase(Locale.ROOT)))
                    .map(stock -> new StockBalance(stock.sku, stock.name, stock.warehouseId,
                            world.warehouseName(stock.warehouseId), stock.onHand, stock.reserved,
                            stock.inspection, stock.damaged, stock.unsaleable, stock.inTransit,
                            session.cost() ? stock.unitCost : null))
                    .toList();
            return page(rows, query);
        }

        @Override public PageResult<StockMovement> movements(BusinessQuery query) {
            var session = require(sessions, Module.INVENTORY, query.warehouseId(), false, false);
            var rows = world.movements().stream()
                    .filter(move -> session.canSee(move.warehouseId))
                    .filter(move -> query.warehouseId() == null || move.warehouseId == query.warehouseId())
                    .filter(move -> query.search().isBlank() || (move.sku + move.type + move.reference)
                            .toLowerCase(Locale.ROOT).contains(query.search().toLowerCase(Locale.ROOT)))
                    .map(move -> new StockMovement(move.id, move.sku, move.type, move.warehouseId,
                            world.warehouseName(move.warehouseId), move.quantity, move.reference))
                    .toList();
            return page(rows, query);
        }

        @Override public SkuCard skuCard(String sku) {
            var session = require(sessions, Module.INVENTORY, null, false, false);
            var rows = world.stock().stream().filter(stock -> stock.sku.equals(sku))
                    .filter(stock -> session.canSee(stock.warehouseId))
                    .map(stock -> new StockBalance(stock.sku, stock.name, stock.warehouseId,
                            world.warehouseName(stock.warehouseId), stock.onHand, stock.reserved,
                            stock.inspection, stock.damaged, stock.unsaleable, stock.inTransit,
                            session.cost() ? stock.unitCost : null)).toList();
            if (rows.isEmpty()) throw new AccessDeniedException(ErrorCode.NOT_FOUND, "商品不存在或无权访问。");
            var first = rows.getFirst();
            return new SkuCard(sku, first.name(), session.cost() ? first.unitCost() : null,
                    rows.stream().mapToInt(StockBalance::onHand).sum(), rows);
        }

        @Override public PageResult<TransferSuggestion> transferPlans(BusinessQuery query) {
            var session = require(sessions, Module.INVENTORY, null, false, false);
            var snapshot = new DecisionAdapter().snapshot(0.95, 30);
            var rows = snapshot.transfers().stream()
                    .filter(transfer -> session.canSee(transfer.sourceWarehouse())
                            && session.canSee(transfer.targetWarehouse()))
                    .toList();
            return page(rows, query);
        }
    }

    public final class SettlementAdapter implements SettlementReadPort {
        @Override public PageResult<FundFlow> flows(BusinessQuery query) {
            require(sessions, Module.SETTLEMENT, null, false, false);
            var rows = world.flows().stream()
                    .filter(flow -> query.search().isBlank() || (flow.reference + flow.description)
                            .toLowerCase(Locale.ROOT).contains(query.search().toLowerCase(Locale.ROOT)))
                    .map(flow -> new FundFlow(flow.id, flow.account, flow.reference, flow.amount, flow.description))
                    .sorted(Comparator.comparingLong(FundFlow::id).reversed()).toList();
            return page(rows, query);
        }

        @Override public PageResult<OpenItemView> openItems(BusinessQuery query) {
            require(sessions, Module.SETTLEMENT, null, false, false);
            var rows = world.openItems().stream()
                    .filter(item -> query.search().isBlank() || item.party.toLowerCase(Locale.ROOT)
                            .contains(query.search().toLowerCase(Locale.ROOT)))
                    .map(item -> new OpenItemView(item.id, item.party, item.receivable, item.original,
                            item.remaining, item.date))
                    .sorted(Comparator.comparingLong(OpenItemView::id)).toList();
            return page(rows, query);
        }

        @Override public FundAccount account() {
            require(sessions, Module.SETTLEMENT, null, false, false);
            return new FundAccount(SyntheticWorld.ACCOUNT, SyntheticWorld.OPENING, world.accountBalance());
        }
    }

    public final class ReportAdapter implements ReportReadPort {
        @Override public List<ReportDefinition> definitions() { return ReportCatalog.definitions(); }

        @Override public ReportResult run(String reportId, BusinessQuery query) {
            var session = require(sessions, Module.REPORTS, query.warehouseId(), false, false);
            var definition = definitions().stream().filter(d -> d.id().equals(reportId)).findFirst()
                    .orElseThrow(() -> new AccessDeniedException(ErrorCode.NOT_FOUND, "报表不存在：" + reportId));
            if (definition.costSensitive() && !session.canCost()) {
                throw new AccessDeniedException(ErrorCode.COST_DENIED, "该报表含成本字段，需要 COST 权限。");
            }
            return SyntheticReportEngine.execute(reportId, query, session, world,
                    decisionInputs(session), definition);
        }

        /** 旧分支已由 SyntheticReportEngine 取代；保留至 R12-01 清理提交，禁止再扩展。 */
        @Deprecated private ReportResult legacyRun(String reportId, BusinessQuery query) {
            var session = require(sessions, Module.REPORTS, query.warehouseId(), false, false);
            var definition = definitions().stream().filter(d -> d.id().equals(reportId)).findFirst()
                    .orElseThrow(() -> new AccessDeniedException(ErrorCode.NOT_FOUND, "报表不存在：" + reportId));
            if (definition.costSensitive() && !session.canCost()) {
                throw new AccessDeniedException(ErrorCode.COST_DENIED, "该报表含成本字段，需要 COST 权限。");
            }
            if (definition.availability() != ReportAvailability.AVAILABLE) {
                throw new AccessDeniedException(ErrorCode.NOT_SUPPORTED,
                        "该数据集在集成适配器中仅登记定义，执行为 R9/R10 原型能力。");
            }
            var rows = new ArrayList<List<String>>();
            for (var input : decisionInputs(session)) {
                if (reportId.equals("safety-stock")) {
                    var stub = ContractDecision.safetyStock(input, 0.95);
                    rows.add(List.of(input.sku(), input.warehouse(), "契约简化口径",
                            String.valueOf(stub), String.valueOf(input.onHand())));
                }
            }
            if (reportId.equals("sales-orders") || reportId.equals("purchase-orders")) {
                boolean purchase = reportId.equals("purchase-orders");
                for (var order : orders(purchase, query, session)) {
                    rows.add(List.of(order.number, order.party, world.warehouseName(order.warehouseId),
                            order.status.label, String.valueOf(order.planned()),
                            order.amount().toPlainString()));
                }
            }
            if (reportId.equals("inventory-balance")) {
                for (var stock : world.stock()) {
                    if (!session.canSee(stock.warehouseId)) continue;
                    rows.add(List.of(stock.sku, world.warehouseName(stock.warehouseId),
                            String.valueOf(stock.onHand), String.valueOf(stock.physical()),
                            stock.unitCost.toPlainString(),
                            qty(stock.unitCost, stock.physical()).toPlainString()));
                }
            }
            if (reportId.equals("funds-flows")) {
                for (var flow : world.flows()) {
                    rows.add(List.of("FLOW-" + flow.id, flow.reference, flow.amount.toPlainString(),
                            flow.description));
                }
            }
            if (reportId.equals("party-ar")) {
                for (var item : world.openItems()) {
                    if (!item.receivable) continue;
                    rows.add(List.of(item.party, item.remaining.toPlainString(), item.date));
                }
            }
            if (reportId.equals("replenishment")) {
                for (var input : decisionInputs(session)) {
                    var stub = ContractDecision.replenish(input, session.cost());
                    rows.add(List.of(input.sku(), input.warehouse(), "契约简化口径",
                            String.valueOf(stub.suggestedQuantity()), stub.capital() == null ? "—" : stub.capital().toPlainString()));
                }
            }
            if (reportId.equals("abc")) {
                var values = new LinkedHashMap<String, BigDecimal>();
                BigDecimal total = BigDecimal.ZERO;
                for (var stock : world.stock()) {
                    if (!session.canSee(stock.warehouseId)) continue;
                    var value = qty(stock.unitCost, stock.physical());
                    values.merge(stock.sku, value, BigDecimal::add);
                    total = total.add(value);
                }
                for (var entry : values.entrySet()) {
                    double share = total.signum() == 0 ? 0 : entry.getValue().doubleValue() / total.doubleValue();
                    rows.add(List.of(entry.getKey(), entry.getValue().toPlainString(),
                            String.format(Locale.ROOT, "%.1f", share * 100),
                            share >= 0.3 ? "A" : share >= 0.15 ? "B" : "C"));
                }
            }
            var columns = definition.fields().stream()
                    .filter(field -> field.label().length() > 0).map(FieldMeta::label).toList();
            return new ReportResult(reportId, columns.subList(0, Math.min(columns.size(), 6)), rows,
                    rows.size(), definition.costSensitive(), "AVAILABLE");
        }

        @Override public String export(String reportId, BusinessQuery query) {
            require(sessions, Module.REPORTS, query.warehouseId(), false, true);
            var result = run(reportId, query);
            var csv = new StringBuilder();
            csv.append(String.join(",", result.columns())).append(System.lineSeparator());
            for (var row : result.rows()) {
                csv.append(String.join(",", row)).append(System.lineSeparator());
            }
            return csv.toString();
        }
    }

    public final class DecisionAdapter implements InventoryDecisionReadPort {
        @Override public DecisionSnapshot snapshot(double serviceLevel, int horizon) {
            var session = require(sessions, Module.DECISIONS, null, false, false);
            var inputs = decisionInputs(session);
            var sharedInputs = inputs.stream().map(ContractDecision::shared).toList();
            var snapshot = com.billingmodern.inventory.InventoryIntelligence.snapshot(sharedInputs,
                    serviceLevel, horizon, 2000, TRANSFER_UNIT_COST);
            var risks = snapshot.risks().stream().map(risk -> new RiskFlag(risk.id(), risk.sku(),
                    risk.warehouse(), riskType(risk.type()), risk.severity(), risk.evidence())).toList();
            var suggestions = snapshot.suggestions().stream().map(item -> new ReplenishmentSuggestion(
                    item.sku(), item.warehouse(), item.position(), item.safety(), item.quantity(),
                    session.cost() ? item.capital() : null, item.supplier(), item.priority())).toList();
            var forecasts = new java.util.ArrayList<ForecastView>();
            for (int i = 0; i < snapshot.forecasts().size(); i++) {
                var item = snapshot.forecasts().get(i);
                var input = inputs.get(i);
                forecasts.add(new ForecastView(input.sku(), input.warehouse(), item.horizon(),
                        item.total(), item.model(), item.backtest().mae(), item.sufficiency()));
            }
            var transfers = snapshot.transfers().stream()
                    .filter(item -> warehouseId(item.source()) > 0 && warehouseId(item.target()) > 0)
                    .map(item -> new TransferSuggestion(item.sku(), warehouseId(item.source()),
                            warehouseId(item.target()), item.quantity(), item.sourceSurplus(),
                            item.targetShortage(), item.priority())).toList();
            return new DecisionSnapshot(inputs, risks, suggestions, transfers, forecasts,
                    "共享 InventoryIntelligence（R12-02）：R10 与 R11 使用同一安全库存、预测、补货、调拨算法。");
        }

        @Override public List<ForecastView> forecasts(int horizon) {
            var session = require(sessions, Module.DECISIONS, null, false, false);
            return decisionInputs(session).stream().map(input -> ContractDecision.forecast(input, horizon)).toList();
        }

        private static String riskType(String type) {
            return switch (type) {
                case "LOW-SAFETY" -> "低于安全库存";
                case "STOCKOUT" -> "预计缺货";
                case "OVERSTOCK" -> "库存超储";
                case "SLOW-MOVING" -> "长期滞销";
                case "TURNOVER" -> "周转异常";
                case "DEMAND-SHIFT" -> "需求异常变化";
                case "CAPITAL" -> "资金占用";
                default -> type;
            };
        }
    }

    private List<DecisionInput> decisionInputs(SessionContext session) {
        var incoming = new LinkedHashMap<String, Integer>();
        for (var order : world.orders()) {
            if (!order.purchase || order.status == SyntheticWorld.Status.DONE) continue;
            for (var line : order.lines()) {
                incoming.merge(line.sku + "@" + order.warehouseId, line.remaining(), Integer::sum);
            }
        }
        var inputs = new ArrayList<DecisionInput>();
        for (var stock : world.stock()) {
            if (!session.canSee(stock.warehouseId)) continue;
            int index = List.of(SyntheticWorld.SKU).indexOf(stock.sku);
            inputs.add(new DecisionInput(stock.sku, world.warehouseName(stock.warehouseId),
                    world.demand(stock.sku, stock.warehouseId, 180), stock.onHand,
                    incoming.getOrDefault(stock.sku + "@" + stock.warehouseId, 0),
                    SyntheticWorld.LEAD_DAYS[index % 3], SyntheticWorld.LEAD_SIGMA[index % 3],
                    SyntheticWorld.MOQ[index % 3], SyntheticWorld.PACK[index % 3],
                    session.cost() ? stock.unitCost : null,
                    SyntheticWorld.SUPPLIERS[index % 3]));
        }
        return inputs;
    }

    private static double avg(int[] history) {
        return history.length == 0 ? 0 : java.util.Arrays.stream(history).average().orElse(0);
    }







    private static long warehouseId(String name) {
        for (int i = 0; i < SyntheticWorld.WAREHOUSES.length; i++) {
            if (SyntheticWorld.WAREHOUSES[i].equals(name)) return i + 1;
        }
        return 0;
    }
}
