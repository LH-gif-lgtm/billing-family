package com.billing.formal.isolated;

import static org.junit.jupiter.api.Assertions.*;

import com.billing.app.AppServices;
import com.billing.app.AppPaths;
import com.billing.app.AppVersion;
import com.billing.app.TradeServices;
import com.billing.db.Database;
import com.billing.integration.contract.Contracts.AccessDeniedException;
import com.billing.integration.contract.Contracts.BusinessQuery;
import com.billing.integration.contract.Contracts.ErrorCode;
import com.billing.integration.contract.Contracts.ReportAvailability;
import com.billing.integration.synthetic.Csv;
import com.billing.integration.synthetic.ReportWorkspace;
import com.billing.trade.domain.BusinessPeriod;
import com.billing.trade.domain.FundAccount;
import com.billing.trade.domain.Goods;
import com.billing.trade.domain.Party;
import com.billing.trade.domain.Quantity;
import com.billing.trade.domain.Sku;
import com.billing.trade.domain.Unit;
import com.billing.trade.domain.UnitPrice;
import com.billing.trade.domain.Warehouse;
import com.billing.trade.repository.TradeInventoryPermissionRepository;
import com.billing.trade.security.InventoryAction;
import com.billing.trade.security.TradeModule;
import com.billing.trade.security.TradeOperation;
import com.billing.trade.service.TradeDocumentCommands;
import com.billing.trade.service.TradeOpeningBalanceService;
import com.billing.trade.service.TradeOrderService;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * V4.0 隔离集成：正式 Service 在隔离 SQLite 账套上为现代报表适配器提供数据。
 * 仅使用合成数据；不打开默认用户数据目录；不连接真实账本。
 */
class FormalIsolatedReportAdapterTest {
    private static final LocalDate OPENING = LocalDate.of(2026, 1, 1);

    @TempDir Path temp;

    private Database database;
    private AppServices family;
    private TradeServices trade;
    private FormalIsolatedReportAdapter adapter;
    private long operator;
    private long identity;
    private long sku;
    private long unit;
    private long warehouse;
    private long customer;
    private long supplier;
    private long cash;
    private long equity;

    @BeforeEach
    void setUp() {
        var paths = AppPaths.resolve(temp.resolve("prog"), temp.resolve("fallback"));
        database = Database.open(paths, AppVersion.SCHEMA_VERSION, AppVersion.VERSION);
        family = AppServices.create(database, paths, AppVersion.VERSION);
        var auth = family.authenticationService();
        identity = auth.identities().getFirst().id();
        char[] secret = UUID.randomUUID().toString().toCharArray();
        try {
            auth.initializeCredential(identity, "PASSWORD", secret);
            family.securitySession().switchTo(auth.authenticate(identity, secret));
        } finally {
            Arrays.fill(secret, '\0');
        }
        trade = TradeServices.create(database, family);
        operator = trade.operators().insert("OP1", "隔离适配操作员", identity);
        for (var module : TradeModule.values()) {
            for (var operation : TradeOperation.values()) {
                trade.operators().grant(operator, module, operation, true);
            }
        }
        trade.periods().upsert(new BusinessPeriod(0, "2026-01",
                LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 31), "OPEN"));
        unit = trade.masterData().insertUnit(new Unit(0, "PCS", "个", 0, "ACTIVE"));
        warehouse = trade.masterData().insertWarehouse(new Warehouse(0, "WH01", "主仓",
                null, null, null, true, "ACTIVE"));
        long goods = trade.masterData().insertGoods(new Goods(0, "G001", "测试商品", "GOODS",
                unit, 0, "ACTIVE", null));
        sku = trade.masterData().insertSku(new Sku(0, goods, "SKU001", "标准", unit, "ACTIVE"));
        trade.masterData().insertSkuUnit(sku, unit, 1, 1, true);
        customer = trade.masterData().insertParty(new Party(0, "CUS001", "客户甲", null,
                null, null, null, "ACTIVE"));
        trade.masterData().addPartyRole(customer, "CUSTOMER");
        supplier = trade.masterData().insertParty(new Party(0, "SUP001", "供应商乙", null,
                null, null, null, "ACTIVE"));
        trade.masterData().addPartyRole(supplier, "SUPPLIER");
        cash = trade.masterData().insertFundAccount(new FundAccount(0, "CASH01", "现金",
                "CASH", "CNY", true, "ACTIVE", null));
        equity = trade.masterData().insertFundAccount(new FundAccount(0, "OPEN-EQ",
                "期初权益", "OTHER", "CNY", false, "ACTIVE", null));

        var grants = new TradeInventoryPermissionRepository(database.connections());
        for (var action : List.of(InventoryAction.OVERVIEW, InventoryAction.DETAIL,
                InventoryAction.LEDGER, InventoryAction.COST, InventoryAction.EXPORT)) {
            grants.setAction(operator, action, true);
        }
        for (var item : trade.masterData().listWarehouses()) {
            if ("SYS-TRANSIT".equals(item.code())) continue;
            for (var action : List.of(InventoryAction.OVERVIEW, InventoryAction.DETAIL,
                    InventoryAction.LEDGER, InventoryAction.COST, InventoryAction.EXPORT)) {
                grants.setWarehouse(operator, item.id(), action, true);
            }
        }

        trade.openingBalanceService().initialize(operator,
                new TradeOpeningBalanceService.Request(OPENING,
                        List.of(new TradeOpeningBalanceService.InventoryOpening(sku, unit, warehouse,
                                Quantity.of("10").toScaled(), 100_000)),
                        List.of(new TradeOpeningBalanceService.PartyOpening(customer, 50_000,
                                LocalDate.of(2026, 2, 15))),
                        List.of(new TradeOpeningBalanceService.PartyOpening(supplier, 30_000,
                                LocalDate.of(2026, 2, 20))),
                        List.of(new TradeOpeningBalanceService.FundOpening(cash, 20_000)),
                        equity, "合成期初"),
                UUID.randomUUID().toString());

        trade.orderService().create(operator, new TradeOrderService.Create(false, customer, warehouse,
                OPENING, List.of(new TradeDocumentCommands.Line(sku, unit, 1, 1,
                        Quantity.of("2"), UnitPrice.of("150"), 0, "销售订单行", null))),
                UUID.randomUUID().toString());
        trade.orderService().create(operator, new TradeOrderService.Create(true, supplier, warehouse,
                OPENING, List.of(new TradeDocumentCommands.Line(sku, unit, 1, 1,
                        Quantity.of("3"), UnitPrice.of("40"), 0, "采购订单行", null))),
                UUID.randomUUID().toString());

        adapter = new FormalIsolatedReportAdapter(trade, operator);
    }

    @AfterEach
    void tearDown() {
        if (database != null) database.close();
    }

    @Test
    void definitionsMarkOnlyImplementedDatasetsAvailable() {
        var definitions = adapter.definitions();
        assertEquals(25, definitions.size());
        assertEquals(25, definitions.stream()
                .filter(item -> item.availability() == ReportAvailability.AVAILABLE).count());
        assertTrue(definitions.stream().allMatch(item ->
                item.availability() == ReportAvailability.AVAILABLE), "25 集均应有正式隔离适配器");
        assertTrue(definitions.stream().filter(item -> item.id().equals("sales-orders"))
                .findFirst().orElseThrow().source().equals("formal.isolated"));
    }

    @Test
    void ordersComeFromFormalOrderServiceAndRespectStatusFilter() {
        var sales = adapter.run("sales-orders", BusinessQuery.all());
        assertEquals(1, sales.total());
        assertEquals(List.of("单号", "往来单位", "仓库", "状态", "金额"), sales.columns());
        assertEquals("客户甲", sales.rows().getFirst().get(1));
        assertEquals("主仓", sales.rows().getFirst().get(2));
        assertEquals("草稿", sales.rows().getFirst().get(3));
        assertEquals("300.00", sales.rows().getFirst().get(4));

        var draft = adapter.run("sales-orders", new BusinessQuery("", "DRAFT", null,
                com.billing.integration.contract.Contracts.PageRequest.first(50)));
        assertEquals(1, draft.total());
        var approved = adapter.run("sales-orders", new BusinessQuery("", "APPROVED", null,
                com.billing.integration.contract.Contracts.PageRequest.first(50)));
        assertEquals(0, approved.total());
        assertEquals(1, adapter.run("purchase-orders", BusinessQuery.all()).total());
    }

    @Test
    void inventoryRowsUseFormalCostPoolsAndQuantities() {
        var result = adapter.run("inventory-balance", BusinessQuery.all());
        assertEquals(1, result.total());
        var row = result.rows().getFirst();
        assertEquals("SKU001", row.get(0));
        assertEquals("主仓", row.get(1));
        assertEquals("10.0000", row.get(2));
        assertEquals("10.0000", row.get(3));
        assertEquals("100", row.get(4));
        assertEquals("1000.00", row.get(5));
        assertTrue(result.costIncluded());
    }

    @Test
    void fundsAccountsAndOpenItemsComeFromFormalLedgers() {
        var accounts = adapter.run("funds-accounts", BusinessQuery.all());
        var cashRow = accounts.rows().stream().filter(row -> row.getFirst().equals("现金"))
                .findFirst().orElseThrow();
        assertEquals("200.00", cashRow.get(1));
        assertEquals("0.00", cashRow.get(2));
        assertEquals("200.00", cashRow.get(3));

        var ar = adapter.run("party-ar", BusinessQuery.all());
        assertEquals(1, ar.total());
        assertEquals("客户甲", ar.rows().getFirst().get(1));
        assertEquals("500.00", ar.rows().getFirst().get(2));
        assertEquals("2026-01-01", ar.rows().getFirst().get(3));

        var ap = adapter.run("party-ap", BusinessQuery.all());
        assertEquals(1, ap.total());
        assertEquals("供应商乙", ap.rows().getFirst().get(1));
        assertEquals("300.00", ap.rows().getFirst().get(2));

        var summary = adapter.run("party-summary", BusinessQuery.all());
        assertEquals(2, summary.total());
        var customerRow = summary.rows().stream().filter(row -> row.getFirst().equals("客户甲"))
                .findFirst().orElseThrow();
        assertEquals("500.00", customerRow.get(1));
        assertEquals("0.00", customerRow.get(2));
        assertEquals("1", customerRow.get(3));
    }

    @Test
    void modernWorkspaceAggregatesFormalAdapterRows() {
        var workspace = new ReportWorkspace(adapter);
        var plan = new ReportWorkspace.Plan("party-summary", List.of("往来单位", "应收未结", "应付未结"),
                List.of(), false, "", false, "", true, true, 50);
        var preview = workspace.preview(plan, 0);
        assertEquals(2, preview.matchedRows());
        assertEquals(0, preview.totals().get("arOpen").compareTo(new java.math.BigDecimal("500.00")));
        assertEquals(0, preview.totals().get("apOpen").compareTo(new java.math.BigDecimal("300.00")));
    }

    @Test
    void exportRequiresExportPermissionAndUsesFormalRows() {
        var csv = adapter.export("party-summary", BusinessQuery.all());
        assertTrue(csv.startsWith("往来单位,应收未结,应付未结,单据数"));
        assertEquals(3, csv.lines().count());

        long noExport = trade.operators().insert("OP-NOEXPORT", "无导出", null);
        for (var module : TradeModule.values()) {
            for (var operation : TradeOperation.values()) {
                if (operation != TradeOperation.EXPORT) trade.operators().grant(noExport, module, operation, true);
            }
        }
        var denied = assertThrows(AccessDeniedException.class,
                () -> new FormalIsolatedReportAdapter(trade, noExport)
                        .export("party-summary", BusinessQuery.all()));
        assertEquals(ErrorCode.EXPORT_DENIED, denied.code());
    }

    @Test
    void moduleAndCostPermissionsFailClosed() {
        long noModules = trade.operators().insert("OP-NONE", "无权限", null);
        assertThrows(AccessDeniedException.class,
                () -> new FormalIsolatedReportAdapter(trade, noModules)
                        .run("sales-orders", BusinessQuery.all()));

        // 撤销主操作员的成本动作与仓库成本授权后，成本报表必须失败关闭。
        var grants = new TradeInventoryPermissionRepository(database.connections());
        grants.setAction(operator, InventoryAction.COST, false);
        for (var item : trade.masterData().listWarehouses()) {
            if (!"SYS-TRANSIT".equals(item.code())) {
                grants.setWarehouse(operator, item.id(), InventoryAction.COST, false);
            }
        }
        var costDenied = assertThrows(AccessDeniedException.class,
                () -> new FormalIsolatedReportAdapter(trade, operator)
                        .run("inventory-balance", BusinessQuery.all()));
        assertEquals(ErrorCode.COST_DENIED, costDenied.code());
    }

    @Test
    void extendedInventoryFundAndAgingDatasetsUseFormalLedger() {
        var ledger = adapter.run("inventory-ledger", BusinessQuery.all());
        assertEquals(1, ledger.total(), "期初库存应产生一条库存流水");
        assertEquals("SKU001", ledger.rows().getFirst().get(1));
        assertEquals("主仓", ledger.rows().getFirst().get(2));
        assertEquals("10.0000", ledger.rows().getFirst().get(3));

        var flow = adapter.run("inventory-flow", BusinessQuery.all());
        assertEquals(1, flow.total());
        assertEquals("10.0000", flow.rows().getFirst().get(2), "入库数量");
        assertEquals("0.0000", flow.rows().getFirst().get(3), "出库数量");
        assertEquals("10.0000", flow.rows().getFirst().get(4), "期末结存");

        var turnover = adapter.run("inventory-turnover", BusinessQuery.all());
        assertEquals(1, turnover.total());
        assertEquals("0.00", turnover.rows().getFirst().get(4));
        assertEquals("0.00", turnover.rows().getFirst().get(5));

        var capital = adapter.run("inventory-capital", BusinessQuery.all());
        assertEquals(1, capital.total());
        assertEquals("SKU001", capital.rows().getFirst().get(0));
        assertEquals("主仓", capital.rows().getFirst().get(2));
        assertEquals("10.0000", capital.rows().getFirst().get(3));
        assertEquals("1000.00", capital.rows().getFirst().get(4));

        var anomaly = adapter.run("inventory-anomaly", BusinessQuery.all());
        assertEquals(0, anomaly.total(), "期初库存无质量/零可用异常");
        assertEquals(List.of("商品编号", "仓库", "可用", "异常类型", "说明"), anomaly.columns());

        var abc = adapter.run("abc", BusinessQuery.all());
        assertEquals(1, abc.total());
        assertEquals("SKU001", abc.rows().getFirst().get(0));
        assertEquals("1000.00", abc.rows().getFirst().get(1));
        assertEquals("100.00", abc.rows().getFirst().get(2));
        assertEquals("A", abc.rows().getFirst().get(3));

        assertEquals(0, adapter.run("funds-settlements", BusinessQuery.all()).total());
        assertEquals(0, adapter.run("funds-writeoff", BusinessQuery.all()).total());
        assertEquals(0, adapter.run("funds-unallocated", BusinessQuery.all()).total());

        var aging = adapter.run("party-aging", BusinessQuery.all());
        assertEquals(2, aging.total(), "应收与应付各一条未结");
        assertEquals("90 天以上", aging.rows().getFirst().get(4));
    }

    @Test
    void allTwentyFiveDatasetsRunOnFormalAdapterWithoutSyntheticFallback() {
        for (var definition : adapter.definitions()) {
            var result = adapter.run(definition.id(), BusinessQuery.all());
            assertEquals(definition.id(), result.reportId());
            assertEquals(definition.fields().stream().map(field -> field.label()).toList(),
                    result.columns(), "列契约必须与定义一致：" + definition.id());
        }
    }

    @Test
    void decisionDatasetsUseFormalInventoryWithConservativeInsufficiencyLabels() {
        var safety = adapter.run("safety-stock", BusinessQuery.all());
        assertEquals(1, safety.total());
        assertTrue(safety.rows().getFirst().get(2).contains("样本不足"), safety.rows().toString());
        assertEquals("20", safety.rows().getFirst().get(3), "样本不足时共享算法回退固定安全库存 20");
        assertEquals("10.0000", safety.rows().getFirst().get(5), "差距=20-现有10");

        var replenishment = adapter.run("replenishment", BusinessQuery.all());
        assertTrue(replenishment.total() >= 1, "固定安全库存 20 > 现有 10，应产生补货建议");
        assertEquals("SKU001", replenishment.rows().getFirst().get(0));

        var forecast = adapter.run("forecast", BusinessQuery.all());
        assertEquals(1, forecast.total());
        assertTrue(forecast.rows().getFirst().get(2).contains("无有效需求历史"),
                forecast.rows().toString());
        assertEquals("0", forecast.rows().getFirst().get(3));

        assertEquals(0, adapter.run("transfer", BusinessQuery.all()).total(), "单仓无调拨建议");
        assertTrue(adapter.run("inventory-risk", BusinessQuery.all()).total() >= 0);
        assertTrue(adapter.run("forecast-error", BusinessQuery.all()).total() >= 0);
    }

    @Test
    void everyDatasetExportsAlignedHeaderAndAllAuthorizedRows() {
        for (var definition : adapter.definitions()) {
            var csv = adapter.export(definition.id(), BusinessQuery.all());
            var lines = csv.lines().toList();
            var expectedHeader = Csv.line(definition.fields().stream()
                    .map(field -> field.label()).toList());
            assertEquals(expectedHeader, lines.getFirst(), "导出表头必须与字段契约一致：" + definition.id());
            var total = adapter.run(definition.id(), BusinessQuery.all()).total();
            assertEquals(total + 1, lines.size(),
                    "导出必须是完整授权结果而非当前页：" + definition.id());
        }
    }

    @Test
    void searchFilterIsAppliedForEveryNonEmptyDataset() {
        for (var definition : adapter.definitions()) {
            var full = adapter.run(definition.id(), BusinessQuery.all());
            if (full.total() == 0) continue;
            var textIndex = -1;
            for (int index = 0; index < definition.fields().size(); index++) {
                if (definition.fields().get(index).type().equals("TEXT")) { textIndex = index; break; }
            }
            if (textIndex < 0) continue;
            String token = full.rows().getFirst().get(textIndex);
            if (token == null || token.length() < 2) continue;
            var filtered = adapter.run(definition.id(), new BusinessQuery(token, "", null,
                    com.billing.integration.contract.Contracts.PageRequest.first(200)));
            assertTrue(filtered.total() >= 1, "搜索应至少命中源行：" + definition.id() + " token=" + token);
            assertTrue(filtered.total() <= full.total(), "搜索不得扩大结果：" + definition.id());
        }
    }

    @Test
    void salesOrdersBeyondTwoHundredRowsAreReadAndExportedFully() {
        for (int i = 0; i < 205; i++) {
            trade.orderService().create(operator, new TradeOrderService.Create(false, customer,
                    warehouse, OPENING, List.of(new TradeDocumentCommands.Line(sku, unit, 1, 1,
                    Quantity.of("1"), UnitPrice.of("10"), 0, "批量订单" + i, null))),
                    UUID.randomUUID().toString());
        }
        var result = adapter.run("sales-orders", BusinessQuery.all());
        assertEquals(206, result.total(), "1 张夹具订单 + 205 张批量订单");
        var page0 = adapter.run("sales-orders", new BusinessQuery("", "", null,
                com.billing.integration.contract.Contracts.PageRequest.first(50)));
        assertEquals(50, page0.rows().size());
        assertEquals(206, page0.total());
        var csv = adapter.export("sales-orders", BusinessQuery.all());
        assertEquals(207, csv.lines().count(), "导出必须包含全部 206 行 + 表头");
        var workspace = new ReportWorkspace(adapter);
        var preview = workspace.preview(new ReportWorkspace.Plan("sales-orders",
                List.of("单号", "金额"), List.of(), false, "", false, "", true, true, 50), 0);
        assertEquals(206, preview.matchedRows(), "现代报表层不得截断 200 条");
        assertEquals(5, preview.pages());
    }

    @Test
    void decisionParametersStayProvisionalUntilPolicyApproval() {
        var parameters = DecisionParameters.provisionalDefaults();
        assertEquals("NON_PRODUCTION_PROVISIONAL_PARAMETERS", parameters.status());
        assertFalse(parameters.isProductionApproved());
        assertEquals(0.95, parameters.serviceLevel());
        assertEquals(7, parameters.leadDays());
        assertEquals(1, parameters.moq());
        assertEquals(1, parameters.pack());
        assertEquals(90, parameters.historyDays());
        assertEquals(30, parameters.horizon());
        assertThrows(IllegalArgumentException.class,
                () -> new DecisionParameters(1.5, 7, 2, 1, 1, 90, 30, null, null, null, null),
                "服务水平越界必须失败关闭");
        assertThrows(IllegalArgumentException.class,
                () -> new DecisionParameters(0.95, -1, 2, 1, 1, 90, 30, null, null, null, null),
                "提前期为负必须失败关闭");
    }
}
