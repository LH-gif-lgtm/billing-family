package com.billing.integration.report;

import static com.billing.integration.contract.Contracts.*;

import com.billing.integration.contract.Contracts.Module;
import com.billing.integration.contract.ReportCatalog;
import com.billing.integration.synthetic.SyntheticAdapters;
import com.billing.integration.synthetic.SyntheticSessions;
import java.util.List;

/**
 * R14 报表网关：默认无正式数据源；仅显式合成模式可执行。
 * 正式适配必须经 Gate 0 批准后注入，禁止任何隐式回退。
 */
public final class ReportGateway {
    public enum Mode { FORMAL_UNCONFIGURED, SYNTHETIC_ISOLATED }

    /** 25 个数据集的正式来源映射（只登记已验证的正式端口/表族，不猜测字段）。 */
    public enum FormalSource {
        ORDER_READ_PORT("OrderReadPort + TradeReadAccess"),
        INVENTORY_READ_PORT("InventoryReadPort + 仓库 ACL"),
        SETTLEMENT_READ_PORT("SettlementReadPort + 往来核销"),
        COST_LEDGER("biz_cost_config/pool/layer/entry（V9，已验证）"),
        POLICY_PENDING("依赖 D-08..D-11 财务政策"),
        /** D-08..D-11 政策已获用户批准且正式模块已有实现；正式适配仍须 Gate 0。 */
        POLICY_APPROVED("政策已批 + 正式实现（TradeGrossProfitService/账龄服务），正式适配待 Gate 0");

        public final String description;
        FormalSource(String description) { this.description = description; }
    }

    public record DatasetPlan(String reportId, FormalSource source, String status) {}

    private static final List<DatasetPlan> PLANS = List.of(
            plan("sales-orders", FormalSource.ORDER_READ_PORT),
            plan("purchase-orders", FormalSource.ORDER_READ_PORT),
            plan("inventory-balance", FormalSource.INVENTORY_READ_PORT),
            plan("inventory-flow", FormalSource.INVENTORY_READ_PORT),
            plan("inventory-ledger", FormalSource.INVENTORY_READ_PORT),
            plan("inventory-valuation", FormalSource.COST_LEDGER),
            plan("inventory-turnover", FormalSource.POLICY_APPROVED),
            plan("inventory-anomaly", FormalSource.INVENTORY_READ_PORT),
            plan("funds-accounts", FormalSource.SETTLEMENT_READ_PORT),
            plan("funds-flows", FormalSource.SETTLEMENT_READ_PORT),
            plan("funds-settlements", FormalSource.SETTLEMENT_READ_PORT),
            plan("funds-writeoff", FormalSource.SETTLEMENT_READ_PORT),
            plan("funds-unallocated", FormalSource.SETTLEMENT_READ_PORT),
            plan("party-ar", FormalSource.SETTLEMENT_READ_PORT),
            plan("party-ap", FormalSource.SETTLEMENT_READ_PORT),
            plan("party-aging", FormalSource.POLICY_APPROVED),
            plan("party-summary", FormalSource.SETTLEMENT_READ_PORT),
            plan("safety-stock", FormalSource.INVENTORY_READ_PORT),
            plan("replenishment", FormalSource.INVENTORY_READ_PORT),
            plan("forecast", FormalSource.INVENTORY_READ_PORT),
            plan("forecast-error", FormalSource.INVENTORY_READ_PORT),
            plan("transfer", FormalSource.INVENTORY_READ_PORT),
            plan("inventory-risk", FormalSource.INVENTORY_READ_PORT),
            plan("inventory-capital", FormalSource.COST_LEDGER),
            plan("abc", FormalSource.COST_LEDGER));

    private final Mode mode;
    private final SessionStore sessions;
    private final SyntheticAdapters synthetic;

    private ReportGateway(Mode mode, SessionStore sessions, SyntheticAdapters synthetic) {
        this.mode = mode;
        this.sessions = sessions;
        this.synthetic = synthetic;
    }

    public static ReportGateway formalUnconfigured() {
        return new ReportGateway(Mode.FORMAL_UNCONFIGURED, null, null);
    }

    public static ReportGateway synthetic(SessionStore sessions, SyntheticAdapters adapters) {
        if (sessions == null || adapters == null) {
            throw new AccessDeniedException(ErrorCode.NOT_SUPPORTED, "合成报表网关缺少会话或适配器。");
        }
        return new ReportGateway(Mode.SYNTHETIC_ISOLATED, sessions, adapters);
    }

    public Mode mode() { return mode; }

    public List<DatasetPlan> plans() { return PLANS; }

    public DatasetPlan plan(String reportId) {
        return PLANS.stream().filter(item -> item.reportId().equals(reportId)).findFirst()
                .orElseThrow(() -> new AccessDeniedException(ErrorCode.NOT_FOUND, "报表不存在：" + reportId));
    }

    /** 正式数据提供器未配置时一律拒绝，包含列表与映射查询。 */
    public void requireAvailable() {
        if (mode != Mode.SYNTHETIC_ISOLATED) {
            throw new AccessDeniedException(ErrorCode.NOT_SUPPORTED,
                    "正式报表数据源未配置；Gate 0 关闭前不提供生产数据读取。");
        }
    }

    public ReportResult run(String reportId, BusinessQuery query) {
        requireAvailable();
        SyntheticSessions.require(sessions, Module.REPORTS, query.warehouseId(), requiresCost(reportId), false);
        return synthetic.new ReportAdapter().run(reportId, query);
    }

    public String export(String reportId, BusinessQuery query) {
        requireAvailable();
        SyntheticSessions.require(sessions, Module.REPORTS, query.warehouseId(), requiresCost(reportId), true);
        return synthetic.new ReportAdapter().export(reportId, query);
    }

    /** 成本门禁在网关边界执行：成本台账来源或定义声明 costSensitive 都要求 COST。 */
    public boolean requiresCost(String reportId) {
        var plan = plan(reportId);
        if (plan.source() == FormalSource.COST_LEDGER) return true;
        return ReportCatalog.definitions().stream()
                .filter(definition -> definition.id().equals(reportId))
                .findFirst().map(definition -> definition.costSensitive()).orElse(false);
    }

    private static DatasetPlan plan(String id, FormalSource source) {
        String status = source == FormalSource.POLICY_PENDING ? "POLICY_PENDING"
                : source == FormalSource.POLICY_APPROVED ? "POLICY_APPROVED_FORMAL_ADAPTER_REQUIRED"
                : "FORMAL_ADAPTER_REQUIRED";
        if (source == FormalSource.COST_LEDGER) status = "COST_SOURCE_VERIFIED_POLICY_PENDING";
        return new DatasetPlan(id, source, status);
    }
}
