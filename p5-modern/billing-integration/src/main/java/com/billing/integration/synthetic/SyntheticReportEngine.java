package com.billing.integration.synthetic;

import static com.billing.integration.contract.Contracts.*;

import com.billing.integration.contract.Contracts.DecisionInput;
import com.billingmodern.inventory.InventoryIntelligence;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;

/**
 * R12-01 唯一报表执行器：全部 25 个数据集共享 SyntheticWorld 与共享库存算法。
 * 行宽严格等于定义字段数；金额两位小数；授权范围在行构造前过滤。
 */
final class SyntheticReportEngine {
    private static final LocalDate TODAY = LocalDate.of(2026, 11, 12);

    private SyntheticReportEngine() {}

    static ReportResult execute(String reportId, BusinessQuery query, SessionContext session,
                                SyntheticWorld world, List<DecisionInput> inputs,
                                ReportDefinition definition) {
        var rows = switch (reportId) {
            case "sales-orders" -> orders(world, session, query, false);
            case "purchase-orders" -> orders(world, session, query, true);
            case "inventory-balance", "inventory-valuation" -> balance(world, session, query);
            case "inventory-flow" -> flow(world, session, query);
            case "inventory-ledger" -> ledger(world, session, query);
            case "inventory-turnover" -> turnover(world, session, query);
            case "inventory-anomaly" -> anomaly(world, session, query);
            case "funds-accounts" -> accounts(world);
            case "funds-flows" -> flows(world, query);
            case "funds-settlements" -> settlements(world, query);
            case "funds-writeoff" -> writeoff(world, query);
            case "funds-unallocated" -> unallocated(world, query);
            case "party-ar" -> partyItems(world, query, true);
            case "party-ap" -> partyItems(world, query, false);
            case "party-aging" -> aging(world, query);
            case "party-summary" -> summary(world, query);
            case "safety-stock" -> safety(inputs);
            case "replenishment" -> replenishment(inputs, session);
            case "forecast" -> forecast(inputs);
            case "forecast-error" -> forecastError(inputs);
            case "transfer" -> transfer(inputs);
            case "inventory-risk" -> risks(inputs, session);
            case "inventory-capital" -> capital(inputs);
            case "abc" -> abc(inputs);
            default -> throw new AccessDeniedException(ErrorCode.NOT_FOUND, "报表不存在：" + reportId);
        };
        long total = rows.size();
        var paged = page(rows, query.page());
        return new ReportResult(reportId, definition.fields().stream().map(FieldMeta::label).toList(),
                paged, total, definition.costSensitive(), "AVAILABLE");
    }

    private static boolean visible(SyntheticWorld world, SessionContext session, long warehouseId) {
        return session.canSee(warehouseId);
    }

    private static String search(BusinessQuery query) {
        return query.search().toLowerCase(Locale.ROOT);
    }

    private static List<List<String>> orders(SyntheticWorld world, SessionContext session, BusinessQuery query,
                                             boolean purchase) {
        var rows = new ArrayList<List<String>>();
        String term = search(query);
        for (var order : world.orders()) {
            if (order.purchase() != purchase || !visible(world, session, order.warehouseId())) continue;
            if (query.warehouseId() != null && order.warehouseId() != query.warehouseId()) continue;
            if (!query.status().isBlank() && !order.status().label.equals(query.status())) continue;
            String joined = (order.number() + order.party() + world.warehouseName(order.warehouseId())
                    + order.status().label).toLowerCase(Locale.ROOT);
            if (!term.isEmpty() && !joined.contains(term)) continue;
            rows.add(List.of(order.number(), order.party(), world.warehouseName(order.warehouseId()),
                    order.status().label, order.amount().toPlainString()));
        }
        return rows;
    }

    private static List<List<String>> balance(SyntheticWorld world, SessionContext session, BusinessQuery query) {
        var rows = new ArrayList<List<String>>();
        String term = search(query);
        for (var stock : world.stock()) {
            if (!visible(world, session, stock.warehouseId)) continue;
            if (query.warehouseId() != null && stock.warehouseId != query.warehouseId()) continue;
            String joined = (stock.sku + stock.name).toLowerCase(Locale.ROOT);
            if (!term.isEmpty() && !joined.contains(term)) continue;
            rows.add(List.of(stock.sku, world.warehouseName(stock.warehouseId), String.valueOf(stock.onHand),
                    String.valueOf(stock.physical()), stock.unitCost.toPlainString(),
                    stock.unitCost.multiply(BigDecimal.valueOf(stock.physical())).toPlainString()));
        }
        return rows;
    }

    private static int[] flowOf(SyntheticWorld world, String sku, long warehouseId) {
        int in = 0, out = 0;
        for (var move : world.movements()) {
            if (!move.sku().equals(sku) || move.warehouseId() != warehouseId) continue;
            if (move.quantity() >= 0) in += move.quantity(); else out += -move.quantity();
        }
        return new int[]{in, out};
    }

    private static List<List<String>> flow(SyntheticWorld world, SessionContext session, BusinessQuery query) {
        var rows = new ArrayList<List<String>>();
        String term = search(query);
        for (var stock : world.stock()) {
            if (!visible(world, session, stock.warehouseId)) continue;
            if (query.warehouseId() != null && stock.warehouseId != query.warehouseId()) continue;
            if (!term.isEmpty() && !(stock.sku + stock.name).toLowerCase(Locale.ROOT).contains(term)) continue;
            var flow = flowOf(world, stock.sku, stock.warehouseId);
            rows.add(List.of(stock.sku, world.warehouseName(stock.warehouseId), String.valueOf(flow[0]),
                    String.valueOf(flow[1]), String.valueOf(stock.physical())));
        }
        return rows;
    }

    private static List<List<String>> ledger(SyntheticWorld world, SessionContext session, BusinessQuery query) {
        var rows = new ArrayList<List<String>>();
        String term = search(query);
        for (var move : world.movements()) {
            if (!visible(world, session, move.warehouseId())) continue;
            if (query.warehouseId() != null && move.warehouseId() != query.warehouseId()) continue;
            String joined = (move.type() + move.sku() + move.reference()).toLowerCase(Locale.ROOT);
            if (!term.isEmpty() && !joined.contains(term)) continue;
            rows.add(List.of(move.type(), move.sku(), world.warehouseName(move.warehouseId()),
                    String.valueOf(move.quantity()), move.reference()));
        }
        return rows;
    }

    private static List<List<String>> turnover(SyntheticWorld world, SessionContext session, BusinessQuery query) {
        var rows = new ArrayList<List<String>>();
        String term = search(query);
        for (var stock : world.stock()) {
            if (!visible(world, session, stock.warehouseId)) continue;
            if (query.warehouseId() != null && stock.warehouseId != query.warehouseId()) continue;
            if (!term.isEmpty() && !(stock.sku + stock.name).toLowerCase(Locale.ROOT).contains(term)) continue;
            int out = flowOf(world, stock.sku, stock.warehouseId)[1];
            int closing = stock.physical();
            BigDecimal turnover = closing == 0 ? BigDecimal.ZERO
                    : BigDecimal.valueOf(out).divide(BigDecimal.valueOf(closing), 2, RoundingMode.HALF_UP);
            BigDecimal days = out == 0 || closing == 0 ? BigDecimal.ZERO
                    : BigDecimal.valueOf(365L * closing).divide(BigDecimal.valueOf(out), 2, RoundingMode.HALF_UP);
            rows.add(List.of(stock.sku, world.warehouseName(stock.warehouseId), String.valueOf(out),
                    String.valueOf(closing), turnover.toPlainString(), days.toPlainString()));
        }
        return rows;
    }

    private static List<List<String>> anomaly(SyntheticWorld world, SessionContext session, BusinessQuery query) {
        var rows = new ArrayList<List<String>>();
        for (var stock : world.stock()) {
            if (!visible(world, session, stock.warehouseId)) continue;
            if (query.warehouseId() != null && stock.warehouseId != query.warehouseId()) continue;
            if (stock.onHand < 16) {
                rows.add(List.of(stock.sku, world.warehouseName(stock.warehouseId), String.valueOf(stock.onHand),
                        "低库存", "可用数量低于 16 件补货阈值"));
            }
            if (stock.damaged + stock.unsaleable > 0) {
                rows.add(List.of(stock.sku, world.warehouseName(stock.warehouseId), String.valueOf(stock.onHand),
                        "质量隔离", "破损 " + stock.damaged + " 件，不可售 " + stock.unsaleable + " 件"));
            }
            if (stock.inspection > 0) {
                rows.add(List.of(stock.sku, world.warehouseName(stock.warehouseId), String.valueOf(stock.onHand),
                        "待检", "待检 " + stock.inspection + " 件"));
            }
        }
        return rows;
    }

    private static List<List<String>> accounts(SyntheticWorld world) {
        BigDecimal inflow = BigDecimal.ZERO, outflow = BigDecimal.ZERO;
        for (var flow : world.flows()) {
            if (flow.amount().signum() >= 0) inflow = inflow.add(flow.amount());
            else outflow = outflow.add(flow.amount().abs());
        }
        return List.of(List.of(SyntheticWorld.ACCOUNT, inflow.toPlainString(), outflow.toPlainString(),
                world.accountBalance().toPlainString()));
    }

    private static List<List<String>> flows(SyntheticWorld world, BusinessQuery query) {
        var rows = new ArrayList<List<String>>();
        String term = search(query);
        for (var flow : world.flows()) {
            String joined = (flow.reference() + flow.description()).toLowerCase(Locale.ROOT);
            if (!term.isEmpty() && !joined.contains(term)) continue;
            rows.add(List.of("FLOW-" + flow.id(), flow.reference(), flow.amount().toPlainString(),
                    flow.description()));
        }
        return rows;
    }

    private static List<List<String>> settlements(SyntheticWorld world, BusinessQuery query) {
        var rows = new ArrayList<List<String>>();
        String term = search(query);
        for (var flow : world.flows()) {
            String joined = (flow.reference() + flow.description()).toLowerCase(Locale.ROOT);
            if (!term.isEmpty() && !joined.contains(term)) continue;
            rows.add(List.of("FLOW-" + flow.id(), flow.amount().signum() >= 0 ? "收款" : "付款",
                    flow.amount().abs().toPlainString(), flow.description()));
        }
        return rows;
    }

    private static List<List<String>> writeoff(SyntheticWorld world, BusinessQuery query) {
        var rows = new ArrayList<List<String>>();
        String term = search(query);
        for (var item : world.openItems()) {
            if (!term.isEmpty() && !item.party().toLowerCase(Locale.ROOT).contains(term)) continue;
            BigDecimal settled = item.settled();
            BigDecimal progress = item.original().signum() == 0 ? BigDecimal.ZERO
                    : settled.multiply(BigDecimal.valueOf(100))
                    .divide(item.original(), 2, RoundingMode.HALF_UP);
            rows.add(List.of("OPEN-" + item.id(), item.party(), item.receivable() ? "应收" : "应付",
                    item.original().toPlainString(), settled.toPlainString(), item.remaining().toPlainString(),
                    progress.toPlainString()));
        }
        return rows;
    }

    private static List<List<String>> unallocated(SyntheticWorld world, BusinessQuery query) {
        var rows = new ArrayList<List<String>>();
        String term = search(query);
        for (var item : world.prepayments()) {
            if (!term.isEmpty() && !item.party().toLowerCase(Locale.ROOT).contains(term)) continue;
            rows.add(List.of("ADV-" + item.id(), item.party(), item.type(),
                    item.amount().toPlainString(), item.unused().toPlainString()));
        }
        return rows;
    }

    private static List<List<String>> partyItems(SyntheticWorld world, BusinessQuery query, boolean receivable) {
        var rows = new ArrayList<List<String>>();
        String term = search(query);
        for (var item : world.openItems()) {
            if (item.receivable() != receivable) continue;
            if (!term.isEmpty() && !item.party().toLowerCase(Locale.ROOT).contains(term)) continue;
            rows.add(List.of("OPEN-" + item.id(), item.party(), item.remaining().toPlainString(), item.date()));
        }
        return rows;
    }

    private static List<List<String>> aging(SyntheticWorld world, BusinessQuery query) {
        var rows = new ArrayList<List<String>>();
        String term = search(query);
        for (var item : world.openItems()) {
            if (!term.isEmpty() && !item.party().toLowerCase(Locale.ROOT).contains(term)) continue;
            int days = (int) Math.max(0, ChronoUnit.DAYS.between(LocalDate.parse(item.date()), TODAY));
            String bucket = days <= 30 ? "0-30 天" : days <= 60 ? "31-60 天" : days <= 90 ? "61-90 天" : "90 天以上";
            rows.add(List.of("OPEN-" + item.id(), item.party(), item.remaining().toPlainString(),
                    String.valueOf(days), bucket));
        }
        return rows;
    }

    private static List<List<String>> summary(SyntheticWorld world, BusinessQuery query) {
        var groups = new LinkedHashMap<String, BigDecimal[]>();
        var counts = new LinkedHashMap<String, Integer>();
        String term = search(query);
        for (var item : world.openItems()) {
            if (!term.isEmpty() && !item.party().toLowerCase(Locale.ROOT).contains(term)) continue;
            var values = groups.computeIfAbsent(item.party(), unused -> new BigDecimal[]{BigDecimal.ZERO, BigDecimal.ZERO});
            if (item.remaining().signum() > 0) {
                int index = item.receivable() ? 0 : 1;
                values[index] = values[index].add(item.remaining());
            }
            counts.merge(item.party(), 1, Integer::sum);
        }
        var rows = new ArrayList<List<String>>();
        for (var entry : groups.entrySet()) {
            rows.add(List.of(entry.getKey(), entry.getValue()[0].toPlainString(),
                    entry.getValue()[1].toPlainString(), String.valueOf(counts.getOrDefault(entry.getKey(), 0))));
        }
        return rows;
    }

    private static List<List<String>> safety(List<DecisionInput> inputs) {
        var rows = new ArrayList<List<String>>();
        for (var input : inputs) {
            var safety = InventoryIntelligence.safety(ContractDecision.shared(input), 0.95);
            rows.add(List.of(input.sku(), input.warehouse(), safety.model(),
                    String.valueOf(safety.suggested()), String.valueOf(input.onHand()),
                    String.valueOf(safety.suggested() - input.onHand())));
        }
        return rows;
    }

    private static List<List<String>> replenishment(List<DecisionInput> inputs, SessionContext session) {
        var rows = new ArrayList<List<String>>();
        for (var input : inputs) {
            var item = ContractDecision.replenish(input, session.canCost());
            rows.add(List.of(input.sku(), input.warehouse(), String.valueOf(item.inventoryPosition()),
                    String.valueOf(item.safety()), String.valueOf(item.suggestedQuantity()),
                    item.capital() == null ? "—" : item.capital().toPlainString(), item.priority()));
        }
        return rows;
    }

    private static List<List<String>> forecast(List<DecisionInput> inputs) {
        var rows = new ArrayList<List<String>>();
        for (var input : inputs) {
            var result = ContractDecision.forecast(input, 30);
            rows.add(List.of(input.sku(), input.warehouse(), result.model(), String.valueOf(result.total()),
                    Double.isNaN(result.mae()) ? "—" : String.format(Locale.ROOT, "%.2f", result.mae())));
        }
        return rows;
    }

    private static List<List<String>> forecastError(List<DecisionInput> inputs) {
        var rows = new ArrayList<List<String>>();
        for (var input : inputs) {
            var shared = ContractDecision.shared(input);
            for (var model : InventoryIntelligence.candidates(shared.history())) {
                var backtest = InventoryIntelligence.backtest(model, shared.history());
                if (!backtest.valid()) continue;
                rows.add(List.of(model, String.format(Locale.ROOT, "%.2f", backtest.mae()),
                        String.format(Locale.ROOT, "%+.2f", backtest.bias())));
            }
        }
        return rows;
    }

    private static List<List<String>> transfer(List<DecisionInput> inputs) {
        var rows = new ArrayList<List<String>>();
        var shared = inputs.stream().map(ContractDecision::shared).toList();
        for (var item : InventoryIntelligence.transfers(shared, 0.95, new BigDecimal("1.50"))) {
            rows.add(List.of(item.sku(), item.source(), item.target(), String.valueOf(item.quantity()),
                    item.priority()));
        }
        return rows;
    }

    private static List<List<String>> risks(List<DecisionInput> inputs, SessionContext session) {
        var rows = new ArrayList<List<String>>();
        var shared = inputs.stream().map(ContractDecision::shared).toList();
        for (var risk : InventoryIntelligence.risks(shared, 0.95, session.canCost())) {
            rows.add(List.of(risk.id(), risk.sku(), risk.type(), risk.severity(), risk.evidence()));
        }
        return rows;
    }

    private static String category(String sku) {
        String suffix = sku.length() >= 2 ? sku.substring(sku.length() - 2) : sku;
        int index = Integer.parseInt(suffix.replaceAll("[^0-9]", "0"));
        return index <= 2 ? "包装材料" : index <= 4 ? "器具设备" : "仓储用品";
    }

    private static List<List<String>> capital(List<DecisionInput> inputs) {
        var rows = new ArrayList<List<String>>();
        for (var input : inputs) {
            if (input.unitCost() == null) continue;
            int physical = input.onHand() + input.incoming();
            rows.add(List.of(input.sku(), category(input.sku()), input.warehouse(), String.valueOf(physical),
                    input.unitCost().multiply(BigDecimal.valueOf(physical)).toPlainString()));
        }
        return rows;
    }

    private static List<List<String>> abc(List<DecisionInput> inputs) {
        var rows = new ArrayList<List<String>>();
        var shared = inputs.stream().map(ContractDecision::shared).toList();
        var capital = InventoryIntelligence.capital(shared, 0.95, new BigDecimal("1.50"));
        for (var item : capital.abc()) {
            rows.add(List.of(item.sku(), item.value().toPlainString(),
                    String.format(Locale.ROOT, "%.1f", item.share() * 100), item.grade()));
        }
        return rows;
    }
}
