package com.billing.formal.isolated;

import static org.junit.jupiter.api.Assertions.*;

import com.billing.app.AppPaths;
import com.billing.app.AppServices;
import com.billing.app.AppVersion;
import com.billing.app.TradeServices;
import com.billing.db.Database;
import com.billing.integration.contract.Contracts.BusinessQuery;
import com.billing.integration.contract.Contracts.FieldMeta;
import com.billing.integration.contract.Contracts.PageRequest;
import com.billing.integration.contract.Contracts.ReportDefinition;
import com.billing.integration.contract.Contracts.ReportResult;
import com.billing.integration.synthetic.ReportWorkspace;
import com.billing.integration.synthetic.ReportWorkspace.NullOrder;
import com.billing.integration.synthetic.ReportWorkspace.SortDirection;
import com.billing.integration.synthetic.ReportWorkspace.SortSpec;
import com.billing.trade.domain.BusinessPeriod;
import com.billing.trade.domain.FundAccount;
import com.billing.trade.domain.Goods;
import com.billing.trade.domain.Party;
import com.billing.trade.domain.Quantity;
import com.billing.trade.domain.Sku;
import com.billing.trade.domain.TradeAmount;
import com.billing.trade.domain.TradeDocumentSubtype;
import com.billing.trade.domain.TradeDocumentType;
import com.billing.trade.domain.Unit;
import com.billing.trade.domain.UnitPrice;
import com.billing.trade.domain.Warehouse;
import com.billing.trade.repository.TradeInventoryPermissionRepository;
import com.billing.trade.security.InventoryAction;
import com.billing.trade.security.TradeModule;
import com.billing.trade.security.TradeOperation;
import com.billing.trade.service.TradeDocumentCommands;
import com.billing.trade.service.TradeInventoryOperationService;
import com.billing.trade.service.TradeOpeningBalanceService;
import com.billing.trade.service.TradeOrderService;
import com.billing.trade.service.TradeReturnService;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * V4.6 报表与数据集质量收口：用真实业务流程（采购过账→应付→付款核销；销售过账→应收→
 * 收款/未分配；退货→质检→破损；多仓调拨）把 V4.5 中因夹具为空而 N/A 的六个数据集
 * 补齐为可验证，并对每个数据集执行 搜索/组合条件/多字段排序/分页/汇总/导出 的完整管线。
 *
 * <p>全部数据经由正式 Service/Repository 写入隔离 SQLite；不直接插入结果行；
 * 预期值由测试独立计算。
 */
class FormalIsolatedDatasetQualityTest {
    private static final LocalDate OPENING = LocalDate.of(2026, 1, 1);
    private static final LocalDate TODAY = LocalDate.now();

    @TempDir Path temp;

    private Database database;
    private AppServices family;
    private TradeServices trade;
    private FormalIsolatedReportAdapter adapter;
    private long operator;
    private long approver;
    private com.billing.security.AccessContext creatorSession;
    private com.billing.security.AccessContext approverSession;
    private long sku;
    private long unit;
    private long warehouse;
    private long warehouse2;
    private long qcWarehouse;
    private long customer;
    private long supplier;
    private long cash;
    private long equity;
    private long saleOne;
    private long purchaseDoc;

    @BeforeEach
    void setUp() {
        var paths = AppPaths.resolve(temp.resolve("prog"), temp.resolve("fallback"));
        database = Database.open(paths, AppVersion.SCHEMA_VERSION, AppVersion.VERSION);
        family = AppServices.create(database, paths, AppVersion.VERSION);
        var auth = family.authenticationService();
        long identity = auth.identities().getFirst().id();
        char[] secret = UUID.randomUUID().toString().toCharArray();
        try {
            auth.initializeCredential(identity, "PASSWORD", secret);
            creatorSession = auth.authenticate(identity, secret);
            family.securitySession().switchTo(creatorSession);
        } finally {
            Arrays.fill(secret, '\0');
        }
        long approverIdentity = family.familyCollaborationService().createMember(
                creatorSession, "数据集夹具审核员", com.billing.domain.FamilyRole.MEMBER);
        approverSession = login(approverIdentity);
        trade = TradeServices.create(database, family);
        operator = trade.operators().insert("OP1", "数据集夹具操作员", identity);
        approver = trade.operators().insert("OP2", "数据集夹具审核员", approverIdentity);
        for (var module : TradeModule.values()) {
            for (var operation : TradeOperation.values()) {
                trade.operators().grant(operator, module, operation, true);
                trade.operators().grant(approver, module, operation, true);
            }
        }
        // 开账期 + 本月 + 上月（销售/质检/调拨都发生在今天）。
        trade.periods().upsert(new BusinessPeriod(0, "2026-01",
                LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 31), "OPEN"));
        YearMonth current = YearMonth.from(TODAY);
        YearMonth previous = current.minusMonths(1);
        trade.periods().upsert(new BusinessPeriod(0, previous.toString(),
                previous.atDay(1), previous.atEndOfMonth(), "OPEN"));
        trade.periods().upsert(new BusinessPeriod(0, current.toString(),
                current.atDay(1), current.atEndOfMonth(), "OPEN"));

        unit = trade.masterData().insertUnit(new Unit(0, "PCS", "个", 0, "ACTIVE"));
        warehouse = trade.masterData().insertWarehouse(new Warehouse(0, "WH01", "主仓",
                null, null, null, true, "ACTIVE"));
        warehouse2 = trade.masterData().insertWarehouse(new Warehouse(0, "WH02", "分仓",
                null, null, null, false, "ACTIVE"));
        qcWarehouse = trade.masterData().insertWarehouse(new Warehouse(0, "WHQC", "质检仓",
                null, null, null, false, "ACTIVE"));
        long goods = trade.masterData().insertGoods(new Goods(0, "G001", "夹具商品", "GOODS",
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
        for (var action : InventoryAction.values()) {
            grants.setAction(operator, action, true);
            grants.setAction(approver, action, true);
        }
        for (var item : trade.masterData().listWarehouses()) {
            if ("SYS-TRANSIT".equals(item.code())) continue;
            for (var action : InventoryAction.values()) {
                grants.setWarehouse(operator, item.id(), action, true);
                grants.setWarehouse(approver, item.id(), action, true);
            }
        }

        trade.openingBalanceService().initialize(operator,
                new TradeOpeningBalanceService.Request(OPENING,
                        List.of(new TradeOpeningBalanceService.InventoryOpening(sku, unit, warehouse,
                                Quantity.of("30").toScaled(), 3_000_000)),
                        List.of(new TradeOpeningBalanceService.PartyOpening(customer, 50_000,
                                LocalDate.of(2026, 2, 15))),
                        List.of(new TradeOpeningBalanceService.PartyOpening(supplier, 30_000,
                                LocalDate.of(2026, 2, 20))),
                        List.of(new TradeOpeningBalanceService.FundOpening(cash, 20_000)),
                        equity, "数据集夹具期初"),
                UUID.randomUUID().toString());

        seedBusinessFlow();
        adapter = new FormalIsolatedReportAdapter(trade, operator, family.securitySession());
    }

    private com.billing.security.AccessContext login(long identity) {
        char[] secret = UUID.randomUUID().toString().toCharArray();
        try {
            family.authenticationService().initializeCredential(identity, "PASSWORD", secret);
            return family.authenticationService().authenticate(identity, secret);
        } finally {
            Arrays.fill(secret, '\0');
        }
    }

    private void asApprover() {
        family.securitySession().switchTo(approverSession);
    }

    private void asCreator() {
        family.securitySession().switchTo(creatorSession);
    }

    /** 真实业务流程夹具：采购→应付→付款核销；销售→应收→收款/未分配；退货→质检；多仓调拨。 */
    private void seedBusinessFlow() {
        // 采购过账：20 件 @5.00 → 应付 100.00；库存 30+20=50
        purchaseDoc = post(TradeDocumentType.PURCHASE, TradeDocumentSubtype.PURCHASE_RECEIPT,
                supplier, "5.00", "20", TODAY, null, null, "purchase-doc");

        // 销售过账 ×5（不同日期，形成 90 天内需求历史）：共 12 件 @10.00 → 库存 50-12=38
        saleOne = post(TradeDocumentType.SALE, TradeDocumentSubtype.SALE, customer, "10.00", "4",
                TODAY.minusDays(9), null, null, "sale-1");
        post(TradeDocumentType.SALE, TradeDocumentSubtype.SALE, customer, "10.00", "2",
                TODAY.minusDays(7), null, null, "sale-2");
        long saleThree = post(TradeDocumentType.SALE, TradeDocumentSubtype.SALE, customer,
                "10.00", "3", TODAY.minusDays(5), null, null, "sale-3");
        post(TradeDocumentType.SALE, TradeDocumentSubtype.SALE, customer, "10.00", "1",
                TODAY.minusDays(3), null, null, "sale-4");
        long saleFive = post(TradeDocumentType.SALE, TradeDocumentSubtype.SALE, customer,
                "10.00", "2", TODAY, null, null, "sale-5");

        // 退货：待检（质检仓）与破损（分仓）——处置由正式退货服务登记，库存进入处置仓
        long returnOne = trade.returnService().createSaleReturn(operator, saleFive, TODAY,
                "夹具待检退货", TradeReturnService.QualityDisposition.PENDING_INSPECTION, qcWarehouse,
                List.of(new TradeReturnService.ReturnLine(firstLineId(saleFive), Quantity.of("1"))),
                "return-1-key");
        trade.returnService().submit(returnOne, operator, "return-1-submit");
        asApprover();
        trade.returnService().approve(returnOne, approver, "return-1-approve");
        asCreator();
        trade.returnService().post(returnOne, operator, "return-1-post");
        long returnTwo = trade.returnService().createSaleReturn(operator, saleThree, TODAY,
                "夹具破损退货", TradeReturnService.QualityDisposition.DAMAGED, warehouse2,
                List.of(new TradeReturnService.ReturnLine(firstLineId(saleThree), Quantity.of("1"))),
                "return-2-key");
        trade.returnService().submit(returnTwo, operator, "return-2-submit");
        asApprover();
        trade.returnService().approve(returnTwo, approver, "return-2-approve");
        asCreator();
        trade.returnService().post(returnTwo, operator, "return-2-post");

        // 多仓调拨：主仓 →10 件 → 分仓；主仓 28（>20 产生富余），分仓 10+1 破损（<20 短缺）
        long transfer = trade.inventoryOperationService().createTransfer(operator, warehouse,
                warehouse2, TODAY, List.of(line("10", "1.00", null)), "调拨夹具", "transfer-key");
        trade.inventoryOperationService().submitTransfer(transfer, operator, "transfer-submit");
        asApprover();
        trade.inventoryOperationService().approveTransfer(transfer, approver, "transfer-approve");
        asCreator();
        long transferLine = trade.documents().lines(transfer).get(0).id();
        trade.inventoryOperationService().ship(transfer, operator,
                List.of(new TradeInventoryOperationService.MoveLine(transferLine, Quantity.of("10"))),
                "transfer-ship");
        trade.inventoryOperationService().receive(transfer, operator,
                List.of(new TradeInventoryOperationService.MoveLine(transferLine, Quantity.of("10"))),
                "transfer-receive");

        // 收款：30.00 部分核销首张销售应收（40.00）→ 核销明细；100.00 不分配 → 未分配
        long receiptOne = trade.settlementService().recordReceipt(operator, customer, cash,
                TradeAmount.ofYuan("30.00"), TODAY, "receipt-1");
        long receivableOne = trade.settlements().findReceivableByDocument(saleOne).orElseThrow().id();
        trade.settlementService().allocate(operator, receiptOne, receivableOne,
                TradeAmount.ofYuan("30.00"), "alloc-1");
        trade.settlementService().recordReceipt(operator, customer, cash,
                TradeAmount.ofYuan("100.00"), TODAY, "receipt-2");

        // 付款：25.00 其中 20.00 核销采购应付 → 部分核销 + 5.00 未分配
        long disbursement = trade.payableService().recordDisbursement(operator, supplier, cash,
                TradeAmount.ofYuan("25.00"), TODAY, "payment-1");
        long payable = trade.payables().findPayableByDocument(purchaseDoc).orElseThrow().id();
        trade.payableService().allocate(operator, disbursement, payable,
                TradeAmount.ofYuan("20.00"), "pay-alloc-1");
    }

    /** P5 大数据量：1005 张采购订单草稿（不同金额），订单集跨 21 页。 */
    private void seedLargeOrderVolume() {
        for (int i = 0; i < 1005; i++) {
            trade.orderService().create(operator, new TradeOrderService.Create(true, supplier,
                    warehouse, TODAY, List.of(line("1", (10 + i % 7) + ".00", "批量采购订单" + i))),
                    UUID.randomUUID().toString());
        }
    }

    private TradeDocumentCommands.Line line(String qty, String price, String description) {
        return new TradeDocumentCommands.Line(sku, unit, 1, 1, Quantity.of(qty),
                UnitPrice.of(price), 0, description == null ? "数据集夹具行" : description, null);
    }

    private long post(TradeDocumentType type, TradeDocumentSubtype subtype, long party,
                      String price, String qty, LocalDate date, Long sourceDoc, Long sourceLine,
                      String key) {
        long id = trade.documentService().createDraft(operator, new TradeDocumentCommands.Create(
                type, subtype, date, party, warehouse, sourceDoc, "数据集夹具",
                List.of(new TradeDocumentCommands.Line(sku, unit, 1, 1, Quantity.of(qty),
                        UnitPrice.of(price), 0, "数据集夹具行", sourceLine))), key + "-create");
        trade.documentService().submit(id, operator, key + "-submit");
        trade.documentService().approve(id, operator, key + "-approve");
        trade.documentService().post(id, operator, key + "-post");
        return id;
    }

    private long firstLineId(long documentId) {
        return trade.documents().lines(documentId).get(0).id();
    }

    @AfterEach
    void tearDown() {
        if (database != null) database.close();
    }

    // ---------- 断言辅助 ----------

    private ReportDefinition definition(String id) {
        return adapter.definitions().stream().filter(item -> item.id().equals(id))
                .findFirst().orElseThrow();
    }

    private static BigDecimal amount(String raw) {
        return new BigDecimal(raw.strip());
    }

    private static String column(ReportDefinition definition, String key) {
        return definition.fields().stream().filter(field -> field.key().equals(key))
                .findFirst().orElseThrow().label();
    }

    private static int indexOfLabel(ReportDefinition definition, String label) {
        for (int i = 0; i < definition.fields().size(); i++) {
            if (definition.fields().get(i).label().equals(label)) return i;
        }
        return -1;
    }

    /** 全量读取：按适配器单页上限翻页直至 total（BusinessQuery.all() 只是首页 50 行）。 */
    private List<List<String>> readAllRows(String datasetId) {
        var definition = definition(datasetId);
        var rows = new ArrayList<List<String>>();
        long total = -1;
        for (int page = 0; ; page++) {
            var result = adapter.run(datasetId, new BusinessQuery("", "", null,
                    new PageRequest(page, 200, "", false)));
            if (total < 0) total = result.total();
            rows.addAll(result.rows());
            if (rows.size() >= total || result.rows().isEmpty()) break;
        }
        assertEquals(total, rows.size(), "翻页读取必须覆盖全部授权行：" + definition.title());
        return rows;
    }

    /** 独立实现 CSV 单元格契约：公式触发字符前缀 '，含逗号/引号/换行时 RFC4180 引号包裹。 */
    private static String csvExpectedCell(String cell) {
        var safe = cell == null ? "" : cell;
        if (!safe.isEmpty() && "=+@\t\r".indexOf(safe.charAt(0)) >= 0) {
            safe = "'" + safe;
        }
        if (safe.indexOf(',') < 0 && safe.indexOf('"') < 0
                && safe.indexOf('\n') < 0 && safe.indexOf('\r') < 0) {
            return safe;
        }
        return '"' + safe.replace("\"", "\"\"") + '"';
    }

    private static String csvExpectedLine(List<String> row) {
        var joined = new StringBuilder();
        for (int i = 0; i < row.size(); i++) {
            if (i > 0) joined.append(',');
            joined.append(csvExpectedCell(row.get(i)));
        }
        return joined.toString();
    }

    /** 独立比较器：数值类型按 BigDecimal，其余按字符串。 */
    private static int compareCells(String left, String right, String type) {
        if ("MONEY".equals(type) || "INT".equals(type) || "DECIMAL".equals(type)) {
            try {
                return amount(left).compareTo(amount(right));
            } catch (NumberFormatException ignored) {
                // 走文本比较
            }
        }
        return left.compareTo(right);
    }

    private static List<List<String>> independentlySorted(List<List<String>> rows,
                                                          List<int[]> specs, List<String> types) {
        var sorted = new ArrayList<>(rows);
        Comparator<List<String>> comparator = null;
        for (var spec : specs) {
            int index = spec[0];
            boolean desc = spec[1] == 1;
            Comparator<List<String>> level = (a, b) -> {
                int result = compareCells(a.get(index), b.get(index), types.get(index));
                return desc ? -result : result;
            };
            comparator = comparator == null ? level : comparator.thenComparing(level);
        }
        sorted.sort(comparator);
        return sorted;
    }

    /**
     * 逐数据集完整管线：全量读取 → 搜索 → 组合条件 → 多字段排序+分页（无重复无遗漏）
     * → 汇总（独立求和）→ 导出（独立解析 CSV、逐行比对）。
     */
    private void assertFullPipeline(String datasetId) {
        var definition = definition(datasetId);
        var allRows = readAllRows(datasetId);
        var full = adapter.run(datasetId, BusinessQuery.all());
        assertTrue(full.total() >= 1, "夹具必须让数据集非空：" + datasetId);
        assertEquals(full.total(), allRows.size(), "全量读取必须与 total 一致：" + datasetId);

        // 搜索过滤（首个文本列的完整值）
        int textIndex = -1;
        for (int i = 0; i < definition.fields().size(); i++) {
            if (definition.fields().get(i).type().equals("TEXT")) { textIndex = i; break; }
        }
        if (textIndex >= 0) {
            String token = allRows.getFirst().get(textIndex);
            var filtered = adapter.run(datasetId, new BusinessQuery(token, "", null,
                    PageRequest.first(200)));
            assertTrue(filtered.total() >= 1, "搜索必须至少命中一行：" + datasetId);
            assertTrue(filtered.total() <= full.total(), "搜索不得扩大结果：" + datasetId);
        }

        // 组合条件（工作区层）：首个文本列 等于 首行值 + 结果非空
        var workspace = new ReportWorkspace(adapter);
        var labels = definition.fields().stream().map(FieldMeta::label).toList();
        var types = definition.fields().stream().map(FieldMeta::type).toList();
        var conditions = new ArrayList<ReportWorkspace.Condition>();
        List<List<String>> scopedRows = allRows;
        if (textIndex >= 0) {
            int condIndex = textIndex;
            String token = allRows.getFirst().get(condIndex);
            conditions.add(new ReportWorkspace.Condition(labels.get(condIndex), "等于", token));
            scopedRows = allRows.stream()
                    .filter(row -> row.get(condIndex).equals(token)).toList();
        }

        // 多字段排序：首个文本列 ASC + 首个可加总数值列 DESC（无数值列时仅一级）
        var sorts = new ArrayList<SortSpec>();
        int numericIndex = -1;
        for (int i = 0; i < definition.fields().size(); i++) {
            var field = definition.fields().get(i);
            if ((field.type().equals("MONEY") || field.type().equals("INT"))
                    && field.aggregation() == com.billing.integration.contract.Contracts
                    .Aggregation.SUM) {
                numericIndex = i;
                break;
            }
        }
        sorts.add(new SortSpec(labels.get(textIndex >= 0 ? textIndex : 0), SortDirection.ASC,
                NullOrder.NULLS_LAST));
        if (numericIndex >= 0 && numericIndex != textIndex) {
            sorts.add(new SortSpec(labels.get(numericIndex), SortDirection.DESC, NullOrder.NULLS_LAST));
        }
        var plan = new ReportWorkspace.Plan(datasetId, labels, conditions, false, "", false,
                sorts, "", true, true, 7, Map.of());
        var preview = workspace.preview(plan, 0);
        assertEquals(scopedRows.size(), preview.matchedRows(),
                "组合条件后的行数必须与独立过滤一致：" + datasetId);

        // 分页完整性：所有页行数之和 == 总数；最后一页行数正确；越界页为空
        int collected = 0;
        var collectedRows = new ArrayList<List<String>>();
        for (int page = 0; page < preview.pages(); page++) {
            var current = workspace.preview(plan, page);
            collected += current.pageRows().size();
            collectedRows.addAll(current.pageRows());
        }
        assertEquals(preview.matchedRows(), collected, "跨页行数之和必须等于总数：" + datasetId);
        var last = workspace.preview(plan, preview.pages() - 1);
        long expectedLast = preview.matchedRows() - 7L * (preview.pages() - 1);
        assertEquals((int) Math.min(7, expectedLast), last.pageRows().size(),
                "最后一页行数错误：" + datasetId);
        var beyond = workspace.preview(plan, preview.pages() + 3);
        assertEquals(preview.pages() - 1, beyond.page(), "越界页必须钳制到最后一页");

        // 排序正确性：与独立排序结果一致（同样先施加组合条件）
        var expectedRows = independentlySorted(scopedRows,
                sorts.stream().map(spec -> {
                    int index = indexOfLabel(definition,
                            definition.fields().stream()
                                    .filter(field -> field.key().equals(spec.field())
                                            || field.label().equals(spec.field()))
                                    .findFirst().orElseThrow().label());
                    return new int[]{index, spec.direction() == SortDirection.DESC ? 1 : 0};
                }).toList(), types);
        var expectedIds = expectedRows.stream().map(row -> String.join("｜", row)).toList();
        var actualIds = collectedRows.stream().map(row -> String.join("｜", row)).toList();
        assertEquals(expectedIds, actualIds, "排序+条件+分页组合结果必须与独立期望一致：" + datasetId);

        // 汇总：首个 SUM 列独立求和等于工作区合计；分组小计之和等于全表合计
        if (numericIndex >= 0) {
            int sumIndex = numericIndex;
            String key = definition.fields().get(sumIndex).key();
            var expectedSum = scopedRows.stream()
                    .map(row -> amount(row.get(sumIndex)))
                    .reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2);
            assertEquals(0, expectedSum.compareTo(preview.totals().get(key)),
                    "合计必须与独立求和一致：" + datasetId);
            var groupPreview = workspace.preview(plan, 0);
            var subtotalSum = groupPreview.groups().stream()
                    .map(ReportWorkspace.Group::subtotal)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            assertEquals(0, groupPreview.grandTotal().compareTo(subtotalSum),
                    "分组小计之和必须等于全表合计：" + datasetId);
        }

        // 导出：独立解析 CSV —— 表头、行数、逐行内容与预览一致
        var exportPlan = new ReportWorkspace.Plan(datasetId, labels, conditions, false, "", false,
                sorts, "", false, false, 7, Map.of());
        var csv = workspace.exportCsv(exportPlan);
        var lines = csv.lines().toList();
        assertEquals(String.join(",", labels), lines.getFirst(), "导出表头必须与字段契约一致：" + datasetId);
        assertEquals(collectedRows.size() + 1, lines.size(),
                "导出必须是完整结果而非当前页：" + datasetId);
        for (int i = 0; i < collectedRows.size(); i++) {
            assertEquals(csvExpectedLine(collectedRows.get(i)), lines.get(i + 1),
                    "导出行内容与顺序必须与预览一致：" + datasetId + " 行 " + i);
        }
    }

    // ---------- P3/P4：原 N/A 数据集补夹具并验证 ----------

    @Test
    void sixPreviouslyEmptyDatasetsArePopulatedByFormalBusinessFlow() {
        // funds-settlements：2 笔收款 + 1 笔付款
        var settlements = adapter.run("funds-settlements", BusinessQuery.all());
        assertEquals(3, settlements.total());
        assertTrue(settlements.rows().stream().anyMatch(row ->
                        row.get(1).equals("收款") && amount(row.get(2)).compareTo(amount("30.00")) == 0
                                && row.get(3).equals("客户甲")),
                "收款行必须来自正式收款服务：" + settlements.rows());
        assertTrue(settlements.rows().stream().anyMatch(row ->
                        row.get(1).equals("付款") && amount(row.get(2)).compareTo(amount("25.00")) == 0
                                && row.get(3).equals("供应商乙")),
                "付款行必须来自正式付款服务：" + settlements.rows());

        // funds-writeoff：应收部分核销 + 应付部分核销
        var writeoff = adapter.run("funds-writeoff", BusinessQuery.all());
        assertEquals(2, writeoff.total());
        assertTrue(writeoff.rows().stream().anyMatch(row ->
                row.get(2).equals("应收") && amount(row.get(3)).compareTo(amount("40.00")) == 0
                        && amount(row.get(4)).compareTo(amount("30.00")) == 0
                        && amount(row.get(5)).compareTo(amount("10.00")) == 0
                        && amount(row.get(6)).compareTo(amount("75.00")) == 0),
                "应收核销进度必须与独立计算一致：" + writeoff.rows());
        assertTrue(writeoff.rows().stream().anyMatch(row ->
                row.get(2).equals("应付") && amount(row.get(3)).compareTo(amount("100.00")) == 0
                        && amount(row.get(4)).compareTo(amount("20.00")) == 0
                        && amount(row.get(5)).compareTo(amount("80.00")) == 0
                        && amount(row.get(6)).compareTo(amount("20.00")) == 0),
                "应付核销进度必须与独立计算一致：" + writeoff.rows());

        // funds-unallocated：未分配收款 100.00 + 付款剩余 5.00
        var unallocated = adapter.run("funds-unallocated", BusinessQuery.all());
        assertEquals(2, unallocated.total());
        assertTrue(unallocated.rows().stream().anyMatch(row ->
                row.get(2).equals("收款") && amount(row.get(3)).compareTo(amount("100.00")) == 0
                        && amount(row.get(4)).compareTo(amount("100.00")) == 0));
        assertTrue(unallocated.rows().stream().anyMatch(row ->
                row.get(2).equals("付款") && amount(row.get(3)).compareTo(amount("25.00")) == 0
                        && amount(row.get(4)).compareTo(amount("5.00")) == 0));

        // inventory-anomaly：待检 1 件（质检仓）+ 破损 1 件（分仓）
        var anomaly = adapter.run("inventory-anomaly", BusinessQuery.all());
        assertTrue(anomaly.total() >= 2, "退货+质检必须产生异常行：" + anomaly.rows());
        assertTrue(anomaly.rows().stream().anyMatch(row -> row.get(3).equals("待检")
                        && row.get(0).equals("SKU001")),
                "待检异常行缺失：" + anomaly.rows());
        assertTrue(anomaly.rows().stream().anyMatch(row -> row.get(3).equals("质量隔离")
                        && row.get(4).contains("破损")),
                "破损异常行缺失：" + anomaly.rows());

        // transfer：主仓富余 → 短缺仓（分仓或质检仓，取决于算法对短缺仓的遍历顺序）
        var transfer = adapter.run("transfer", BusinessQuery.all());
        assertTrue(transfer.total() >= 1, "两仓库存失衡必须产生调拨建议：" + transfer.rows());
        assertEquals("SKU001", transfer.rows().getFirst().get(0));
        assertEquals("主仓", transfer.rows().getFirst().get(1), "调拨来源必须是富余的主仓");
        assertNotEquals(transfer.rows().getFirst().get(1), transfer.rows().getFirst().get(2),
                "来源仓与目标仓不得相同");
        assertTrue(Integer.parseInt(transfer.rows().getFirst().get(3)) > 0);

        // forecast-error：90 天窗口内有真实出库历史 → 至少 3 个模型的有效回测
        var error = adapter.run("forecast-error", BusinessQuery.all());
        assertTrue(error.total() >= 3, "有效需求历史必须产生回测行：" + error.rows());
        assertTrue(error.rows().stream().allMatch(row ->
                        amount(row.get(1)).compareTo(BigDecimal.ZERO) >= 0),
                "MAE 必须非负");
    }

    @Test
    void searchFilterAppliesToSixDatasets() {
        for (String id : List.of("funds-settlements", "funds-writeoff", "funds-unallocated",
                "inventory-anomaly", "transfer", "forecast-error")) {
            var definition = definition(id);
            var full = adapter.run(id, BusinessQuery.all());
            assertTrue(full.total() >= 1, id);
            int textIndex = -1;
            for (int i = 0; i < definition.fields().size(); i++) {
                if (definition.fields().get(i).type().equals("TEXT")) { textIndex = i; break; }
            }
            assertTrue(textIndex >= 0, "数据集必须有文本列可供搜索：" + id);
            String token = full.rows().getFirst().get(textIndex);
            assertNotNull(token);
            assertFalse(token.isBlank(), "搜索 token 不能为空：" + id);
            var filtered = adapter.run(id, new BusinessQuery(token, "", null,
                    PageRequest.first(200)));
            assertTrue(filtered.total() >= 1, "搜索必须命中：" + id + " token=" + token);
            assertTrue(filtered.total() <= full.total(), "搜索不得扩大结果：" + id);
        }
    }

    @Test
    void fullPipelineAppliesToAllTwentyFiveDatasets() {
        // 订单数据集需要真实订单事实（销售/采购各一张草稿）；只在本用例补种，避免影响 1005 行用例。
        trade.orderService().create(operator, new TradeOrderService.Create(false, customer,
                warehouse, TODAY, List.of(line("2", "10.00", "数据集订单-销售"))),
                UUID.randomUUID().toString());
        trade.orderService().create(operator, new TradeOrderService.Create(true, supplier,
                warehouse, TODAY, List.of(line("2", "5.00", "数据集订单-采购"))),
                UUID.randomUUID().toString());
        for (var definition : adapter.definitions()) {
            if (definition.availability() != com.billing.integration.contract.Contracts
                    .ReportAvailability.AVAILABLE) {
                continue;
            }
            assertFullPipeline(definition.id());
        }
    }

    @Test
    void fullPipelineAppliesToSixDatasets() {
        for (String id : List.of("funds-settlements", "funds-writeoff", "funds-unallocated",
                "inventory-anomaly", "transfer", "forecast-error")) {
            assertFullPipeline(id);
        }
    }

    @Test
    void settlementAmountsMatchFormalRepositoryExactly() {
        // 独立事实源：正式收付款仓储
        var expected = new ArrayList<BigDecimal>();
        for (var payment : trade.settlements().searchPayments(null, null, null, null, null, 0, 100_000)) {
            if (!"VOID".equals(payment.status())) {
                expected.add(BigDecimal.valueOf(payment.amountMinor(), 2));
            }
        }
        for (var item : trade.payables().searchDisbursements(null, null, null, null, null, 0, 100_000)) {
            if (!"VOID".equals(item.status())) {
                expected.add(BigDecimal.valueOf(item.amountMinor(), 2));
            }
        }
        var rows = adapter.run("funds-settlements", BusinessQuery.all()).rows();
        var actual = rows.stream().map(row -> amount(row.get(2))).sorted().toList();
        var expectedSorted = expected.stream().sorted().toList();
        assertEquals(expectedSorted, actual, "数据集金额必须与正式仓储逐笔一致");
        var workspace = new ReportWorkspace(adapter);
        var plan = new ReportWorkspace.Plan("funds-settlements",
                List.of("流水号", "类型", "金额", "说明"), List.of(), false, "", false, List.of(),
                "", true, true, 50, Map.of());
        var preview = workspace.preview(plan, 0);
        var expectedSum = expected.stream().reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2);
        assertEquals(0, expectedSum.compareTo(preview.totals().get("amount")),
                "金额合计必须等于独立求和");
    }

    @Test
    void exportNeverLeaksHiddenColumns() {
        var workspace = new ReportWorkspace(adapter);
        var plan = new ReportWorkspace.Plan("funds-settlements", List.of("流水号", "金额"),
                List.of(), false, "", false, List.of(), "", false, false, 50, Map.of());
        var csv = workspace.exportCsv(plan);
        var lines = csv.lines().toList();
        assertEquals("流水号,金额", lines.getFirst(), "导出只能包含选中的列");
        for (int i = 1; i < lines.size(); i++) {
            assertEquals(2, lines.get(i).split(",", -1).length,
                    "隐藏列不得通过导出泄露");
            assertFalse(lines.get(i).contains("客户甲") || lines.get(i).contains("供应商乙"),
                    "未选中的往来单位列不得出现在导出内容");
        }
    }

    // ---------- P5：大数据量（1005 行采购订单，21 页） ----------

    @Test
    void purchaseOrdersBeyondThousandRowsPaginateSortAndExportFully() {
        seedLargeOrderVolume();
        var full = adapter.run("purchase-orders", BusinessQuery.all());
        assertEquals(1005, full.total(), "1005 张采购订单草稿必须全部可读（无 200 截断）");

        // 分页：50/页 → 21 页；首/中/尾页行数；越界空页
        var page0 = adapter.run("purchase-orders", new BusinessQuery("", "", null,
                PageRequest.first(50)));
        assertEquals(50, page0.rows().size());
        assertEquals(1005, page0.total());
        var last = adapter.run("purchase-orders", new BusinessQuery("", "", null,
                new PageRequest(20, 50, "", false)));
        assertEquals(5, last.rows().size(), "最后一页必须恰好 5 行");
        var beyond = adapter.run("purchase-orders", new BusinessQuery("", "", null,
                new PageRequest(21, 50, "", false)));
        assertEquals(0, beyond.rows().size(), "越界页必须为空");
        assertEquals(1005, beyond.total());

        // 跨页无重复无遗漏
        var numbers = new ArrayList<String>();
        for (int page = 0; page < 21; page++) {
            adapter.run("purchase-orders", new BusinessQuery("", "", null,
                    new PageRequest(page, 50, "", false))).rows()
                    .forEach(row -> numbers.add(row.getFirst()));
        }
        assertEquals(1005, numbers.size());
        assertEquals(1005, numbers.stream().distinct().count(), "跨页不得重复或遗漏");

        // 搜索 + 导出（搜索 token 用正式服务可检索的单号）
        var numberToken = full.rows().getFirst().getFirst();
        var filtered = adapter.run("purchase-orders", new BusinessQuery(numberToken, "", null,
                PageRequest.first(200)));
        assertTrue(filtered.total() >= 1, "按单号搜索必须命中至少一行");
        assertTrue(filtered.total() <= 1005, "按单号搜索不得扩大结果");
        var csv = adapter.export("purchase-orders", BusinessQuery.all());
        assertEquals(1006, csv.lines().count(), "导出必须包含全部 1005 行 + 表头");

        // 现代报表层：多字段排序（金额 DESC → 单号 ASC）+ 分页 + 导出与独立期望一致
        var definition = definition("purchase-orders");
        var workspace = new ReportWorkspace(adapter);
        var plan = new ReportWorkspace.Plan("purchase-orders",
                List.of("单号", "往来单位", "仓库", "状态", "金额"), List.of(), false, "", false,
                List.of(new SortSpec("金额", SortDirection.DESC, NullOrder.NULLS_LAST),
                        new SortSpec("单号", SortDirection.ASC, NullOrder.NULLS_LAST)),
                "", false, false, 50, Map.of());
        var preview = workspace.preview(plan, 0);
        assertEquals(1005, preview.matchedRows());
        assertEquals(21, preview.pages());
        var pageRows = new ArrayList<List<String>>();
        for (int page = 0; page < preview.pages(); page++) {
            pageRows.addAll(workspace.preview(plan, page).pageRows());
        }
        var types = definition.fields().stream().map(FieldMeta::type).toList();
        var expected = independentlySorted(readAllRows("purchase-orders"),
                List.of(new int[]{4, 1}, new int[]{0, 0}), types);
        assertEquals(expected.stream().map(row -> String.join("｜", row)).toList(),
                pageRows.stream().map(row -> String.join("｜", row)).toList(),
                "1005 行多字段排序必须与独立期望逐行一致");
        var exportCsv = workspace.exportCsv(plan);
        var exportLines = exportCsv.lines().toList();
        assertEquals(1006, exportLines.size());
        assertEquals("单号,往来单位,仓库,状态,金额", exportLines.getFirst());
        // 首页金额必须降序（数值序）
        for (int i = 1; i < 10; i++) {
            assertTrue(amount(exportLines.get(i).split(",")[4])
                    .compareTo(amount(exportLines.get(i + 1).split(",")[4])) >= 0,
                    "导出必须保持金额降序");
        }
    }

    @Test
    void workspaceMultiSortAndTotalsHoldOnFormalFundsData() {
        var workspace = new ReportWorkspace(adapter);
        var plan = new ReportWorkspace.Plan("funds-writeoff",
                List.of("单据", "往来单位", "类型", "原始金额", "已核销", "未结金额", "核销进度"),
                List.of(), false, "", false,
                List.of(new SortSpec("类型", SortDirection.ASC, NullOrder.NULLS_LAST),
                        new SortSpec("已核销", SortDirection.DESC, NullOrder.NULLS_LAST)),
                "类型", true, true, 50, Map.of());
        var preview = workspace.preview(plan, 0);
        assertEquals(2, preview.matchedRows());
        assertEquals(2, preview.groups().size(), "按类型分组应产生应收/应付两组");
        var expectedSettled = amount("30.00").add(amount("20.00"));
        assertEquals(0, expectedSettled.compareTo(preview.totals().get("settled")),
                "已核销合计必须等于独立求和");
        for (var group : preview.groups()) {
            assertEquals(1, group.rows().size());
        }
    }
}
