package com.billing.formal.isolated;

import static org.junit.jupiter.api.Assertions.*;

import com.billing.app.AppPaths;
import com.billing.app.AppServices;
import com.billing.app.AppVersion;
import com.billing.app.TradeServices;
import com.billing.db.Database;
import com.billing.integration.contract.Contracts.BusinessQuery;
import com.billing.integration.contract.Contracts.PageRequest;
import com.billing.integration.contract.Contracts.ReportDefinition;
import com.billing.integration.synthetic.ReportWorkspace;
import com.billing.integration.synthetic.ReportWorkspace.NullOrder;
import com.billing.integration.synthetic.ReportWorkspace.SortDirection;
import com.billing.integration.synthetic.ReportWorkspace.SortSpec;
import com.billing.trade.domain.BusinessPeriod;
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
import com.billing.trade.service.TradeOrderService;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

/**
 * V4.9 P4：25 数据集的 200/201/500/1000+ 边界——翻页完整、无重复无遗漏、
 * 多字段排序稳定、导出与全量一致，防止“先取 200 条再汇总”的旧缺陷回归。
 */
class ReportBoundaryAcceptanceTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 11, 17);

    @TempDir Path temp;

    private Database database;
    private AppServices family;
    private TradeServices trade;
    private FormalIsolatedReportAdapter adapter;
    private long operator;
    private long sku;
    private long unit;
    private long warehouse;
    private long supplier;

    private void setUp() {
        var paths = AppPaths.resolve(temp.resolve("prog"), temp.resolve("fallback"));
        database = Database.open(paths, AppVersion.SCHEMA_VERSION, AppVersion.VERSION);
        family = AppServices.create(database, paths, AppVersion.VERSION);
        var auth = family.authenticationService();
        var first = auth.identities().getFirst();
        char[] secret = UUID.randomUUID().toString().toCharArray();
        try {
            auth.initializeCredential(first.id(), "PASSWORD", secret);
            family.securitySession().switchTo(auth.authenticate(first.id(), secret));
        } finally {
            Arrays.fill(secret, '\0');
        }
        trade = TradeServices.create(database, family);
        trade.periods().upsert(new BusinessPeriod(0, "2026-11",
                LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30), "OPEN"));
        unit = trade.masterData().insertUnit(new Unit(0, "PCS", "个", 0, "ACTIVE"));
        warehouse = trade.masterData().insertWarehouse(new Warehouse(0, "WH01", "主仓",
                null, null, null, true, "ACTIVE"));
        long goods = trade.masterData().insertGoods(new Goods(0, "G001", "边界商品", "GOODS",
                unit, 0, "ACTIVE", null));
        sku = trade.masterData().insertSku(new Sku(0, goods, "SKU001", "标准", unit, "ACTIVE"));
        trade.masterData().insertSkuUnit(sku, unit, 1, 1, true);
        supplier = trade.masterData().insertParty(new Party(0, "SUP001", "供应商", null,
                null, null, null, "ACTIVE"));
        trade.masterData().addPartyRole(supplier, "SUPPLIER");
        operator = trade.operators().insert("OP1", "边界操作员", first.id());
        for (var module : TradeModule.values()) {
            for (var op : TradeOperation.values()) {
                trade.operators().grant(operator, module, op, true);
            }
        }
        var grants = new TradeInventoryPermissionRepository(database.connections());
        for (var action : InventoryAction.values()) {
            grants.setAction(operator, action, true);
            grants.setWarehouse(operator, warehouse, action, true);
        }
        adapter = new FormalIsolatedReportAdapter(trade, operator, family.securitySession());
    }

    @AfterEach
    void tearDown() {
        if (database != null) database.close();
    }

    private void createOrders(int count, int from) {
        for (int i = from; i < from + count; i++) {
            trade.orderService().create(operator, new TradeOrderService.Create(true, supplier,
                    warehouse, TODAY, List.of(new TradeDocumentCommands.Line(sku, unit, 1, 1,
                    Quantity.of("1"), UnitPrice.of((10 + i % 7) + ".00"), 0,
                    "边界订单 " + i, null))), UUID.randomUUID().toString());
        }
    }

    private List<List<String>> readAll() {
        var rows = new ArrayList<List<String>>();
        long total = -1;
        for (int page = 0; ; page++) {
            var result = adapter.run("purchase-orders", new BusinessQuery("", "", null,
                    new PageRequest(page, 200, "", false)));
            if (total < 0) total = result.total();
            rows.addAll(result.rows());
            if (result.rows().isEmpty() || rows.size() >= total) break;
        }
        return rows;
    }

    private void assertBoundary(String stage, int expected, int[] pageSizes) {
        var all = adapter.run("purchase-orders", BusinessQuery.all());
        assertEquals(expected, all.total(), stage + "：total 必须等于真实行数");
        var rows = readAll();
        assertEquals(expected, rows.size(), stage + "：翻页必须覆盖全部行");
        assertEquals(expected, rows.stream().map(row -> row.get(0)).distinct().count(),
                stage + "：跨页不得重复或遗漏");
        var csv = adapter.export("purchase-orders", BusinessQuery.all());
        long lines = csv.lines().count();
        assertEquals(expected + 1, lines, stage + "：导出 = 表头 + 全部数据行");
        // 分页边界
        int sum = 0;
        for (int page = 0; page < pageSizes.length; page++) {
            var result = adapter.run("purchase-orders", new BusinessQuery("", "", null,
                    new PageRequest(page, 200, "", false)));
            assertEquals(pageSizes[page], result.rows().size(),
                    stage + "：第 " + page + " 页行数");
            sum += result.rows().size();
        }
        assertEquals(expected, sum, stage + "：所有页行数之和 = 总数");
    }

    @Test
    @Timeout(180)
    @DisplayName("P4 200/201/500/1005 行边界：全量读取、分页、导出、多字段排序逐行一致")
    void orderDatasetBoundariesStayExact() {
        setUp();
        createOrders(200, 0);
        assertBoundary("200", 200, new int[]{200});
        createOrders(1, 200);
        assertBoundary("201", 201, new int[]{200, 1});
        createOrders(299, 201);
        assertBoundary("500", 500, new int[]{200, 200, 100});
        createOrders(505, 500);
        assertBoundary("1005", 1005, new int[]{200, 200, 200, 200, 200, 5});

        // 多字段排序：金额 DESC, 单号 ASC，页大小 50 全量翻页
        ReportDefinition definition = adapter.definitions().stream()
                .filter(item -> item.id().equals("purchase-orders")).findFirst().orElseThrow();
        var labels = definition.fields().stream()
                .map(com.billing.integration.contract.Contracts.FieldMeta::label).toList();
        var allRows = readAll();
        var plan = new ReportWorkspace.Plan("purchase-orders", labels, List.of(), false, "",
                false, List.of(new SortSpec("金额", SortDirection.DESC, NullOrder.NULLS_LAST),
                new SortSpec("单号", SortDirection.ASC, NullOrder.NULLS_LAST)),
                "", false, true, 50, Map.of());
        var workspace = new ReportWorkspace(adapter);
        var collected = new ArrayList<List<String>>();
        for (int page = 0; page < workspace.preview(plan, 0).pages(); page++) {
            collected.addAll(workspace.preview(plan, page).pageRows());
        }
        assertEquals(1005, collected.size(), "排序后翻页总数不变");

        // 独立排序预期：金额 BigDecimal 降序，金额相同按单号升序
        var expected = new ArrayList<>(allRows);
        expected.sort(Comparator
                .comparing((List<String> row) -> new BigDecimal(row.get(4)),
                        Comparator.reverseOrder())
                .thenComparing(row -> row.get(0)));
        assertEquals(expected, collected, "多字段排序必须与独立排序逐行一致");
    }
}
