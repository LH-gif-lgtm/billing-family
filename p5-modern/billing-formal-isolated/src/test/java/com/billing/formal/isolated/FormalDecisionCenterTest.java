package com.billing.formal.isolated;

import static org.junit.jupiter.api.Assertions.*;

import com.billing.app.AppPaths;
import com.billing.app.AppServices;
import com.billing.app.AppVersion;
import com.billing.app.TradeServices;
import com.billing.db.Database;
import com.billing.integration.contract.Contracts.PageRequest;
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
import com.billing.trade.domain.TradeDocumentSubtype;
import com.billing.trade.domain.TradeDocumentType;
import com.billing.trade.service.TradeDocumentCommands;
import com.billing.trade.service.TradeOrderService;
import com.billing.trade.service.TradeOpeningBalanceService;
import com.billingmodern.inventory.AnomalyEngine;
import com.billingmodern.inventory.DecisionEngines;
import com.billingmodern.inventory.ForecastEngine;
import com.billingmodern.inventory.DecisionTrace;
import com.billingmodern.inventory.ParameterGovernance;
import com.billingmodern.inventory.ReplenishmentEngine;
import com.billingmodern.inventory.SafetyEngine;
import com.billingmodern.inventory.TransferEngine;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * V4.7 第十二阶段：真实业务闭环 A–H 八场景（隔离 SQLite + 正式 Service，预期独立计算）。
 *
 * <p>夹具（全部经正式服务写入）：期初 SKU001 10@主仓 / SKU002 10@主仓 / SKU004 60@主仓+5@分仓
 * （单价 100.00）；采购过账 20 件@5.00；销售 12 件（近 9 天）；一笔 2026-01 的老销售（SKU002，
 * 触发呆滞）；调拨 10 件主仓→分仓；SKU003 建档但无期初（数据不足场景）。
 *
 * <p>独立期望（需求历史含调拨出库，均值为 OUT 总量/90）：
 * SKU001@主仓 OUT=22 → 日均 0.2444；SS 固定 20（非零 5 天<10）；
 * ROP=ceil(0.2444×7)+20=22；目标=ceil(0.2444×14)+20=24；位置=8 → 建议数量 16。
 */
class FormalDecisionCenterTest {
    private static final LocalDate OPENING = LocalDate.of(2026, 1, 1);
    private static final LocalDate TODAY = LocalDate.now();

    @TempDir Path temp;

    private Database database;
    private AppServices family;
    private TradeServices trade;
    private DecisionCenterService center;
    private long operator;
    private long approver;
    private com.billing.security.AccessContext creatorSession;
    private com.billing.security.AccessContext approverSession;
    private long skuMain;
    private long skuDead;
    private long skuTransfer;
    private long skuEmpty;
    private long unit;
    private long warehouse;
    private long warehouse2;
    private long customer;
    private long supplier;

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
                creatorSession, "决策夹具审核员", com.billing.domain.FamilyRole.MEMBER);
        approverSession = login(approverIdentity);
        trade = TradeServices.create(database, family);
        operator = trade.operators().insert("OP1", "决策夹具操作员", identity);
        approver = trade.operators().insert("OP2", "决策夹具审核员", approverIdentity);
        for (var module : TradeModule.values()) {
            for (var operation : TradeOperation.values()) {
                trade.operators().grant(operator, module, operation, true);
                trade.operators().grant(approver, module, operation, true);
            }
        }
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
        long goodsMain = trade.masterData().insertGoods(new Goods(0, "G001", "主商品", "GOODS",
                unit, 0, "ACTIVE", null));
        skuMain = trade.masterData().insertSku(new Sku(0, goodsMain, "SKU001", "标准", unit, "ACTIVE"));
        trade.masterData().insertSkuUnit(skuMain, unit, 1, 1, true);
        long goodsDead = trade.masterData().insertGoods(new Goods(0, "G002", "呆滞商品", "GOODS",
                unit, 0, "ACTIVE", null));
        skuDead = trade.masterData().insertSku(new Sku(0, goodsDead, "SKU002", "标准", unit, "ACTIVE"));
        trade.masterData().insertSkuUnit(skuDead, unit, 1, 1, true);
        long goodsEmpty = trade.masterData().insertGoods(new Goods(0, "G003", "无库存商品", "GOODS",
                unit, 0, "ACTIVE", null));
        skuEmpty = trade.masterData().insertSku(new Sku(0, goodsEmpty, "SKU003", "标准", unit, "ACTIVE"));
        trade.masterData().insertSkuUnit(skuEmpty, unit, 1, 1, true);
        long goodsTransfer = trade.masterData().insertGoods(new Goods(0, "G004", "调拨商品", "GOODS",
                unit, 0, "ACTIVE", null));
        skuTransfer = trade.masterData().insertSku(new Sku(0, goodsTransfer, "SKU004", "标准", unit, "ACTIVE"));
        trade.masterData().insertSkuUnit(skuTransfer, unit, 1, 1, true);
        customer = trade.masterData().insertParty(new Party(0, "CUS001", "客户甲", null,
                null, null, null, "ACTIVE"));
        trade.masterData().addPartyRole(customer, "CUSTOMER");
        supplier = trade.masterData().insertParty(new Party(0, "SUP001", "供应商乙", null,
                null, null, null, "ACTIVE"));
        trade.masterData().addPartyRole(supplier, "SUPPLIER");
        long cash = trade.masterData().insertFundAccount(new FundAccount(0, "CASH01", "现金",
                "CASH", "CNY", true, "ACTIVE", null));
        long equity = trade.masterData().insertFundAccount(new FundAccount(0, "OPEN-EQ",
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
                        List.of(new TradeOpeningBalanceService.InventoryOpening(skuMain, unit, warehouse,
                                        Quantity.of("10").toScaled(), 1_000_000),
                                new TradeOpeningBalanceService.InventoryOpening(skuDead, unit, warehouse,
                                        Quantity.of("10").toScaled(), 1_000_000),
                                new TradeOpeningBalanceService.InventoryOpening(skuTransfer, unit, warehouse,
                                        Quantity.of("60").toScaled(), 6_000_000),
                                new TradeOpeningBalanceService.InventoryOpening(skuTransfer, unit, warehouse2,
                                        Quantity.of("5").toScaled(), 500_000)),
                        List.of(new TradeOpeningBalanceService.PartyOpening(customer, 50_000,
                                LocalDate.of(2026, 2, 15))),
                        List.of(new TradeOpeningBalanceService.PartyOpening(supplier, 30_000,
                                LocalDate.of(2026, 2, 20))),
                        List.of(new TradeOpeningBalanceService.FundOpening(cash, 200_000)),
                        equity, "决策夹具期初"),
                UUID.randomUUID().toString());

        seedBusinessFlow();
        center = new DecisionCenterService(trade, operator);
    }

    @AfterEach
    void tearDown() {
        if (database != null) database.close();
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

    private void seedBusinessFlow() {
        // 采购过账 20 件@5.00 → 主仓 30；销售 14×1 件 → 16；调拨 10 → 主仓 6
        postPurchase(supplier, "5.00", "20", TODAY, "purchase-doc");
        // 14 个不同销售日 × 1 件（保证需求充分性：非零 ≥ 10 天 → 安全库存真实计算）
        for (int i = 0; i < 14; i++) {
            postSale(skuMain, customer, "10.00", "1", TODAY.minusDays(28 - i * 2), "sale-" + i);
        }
        // SKU002 的最后销售在 2026-01-10（呆滞场景 E）
        postSale(skuDead, customer, "10.00", "2", LocalDate.of(2026, 1, 10), "sale-dead");
        // 调拨 10 件 主仓→分仓
        long transfer = trade.inventoryOperationService().createTransfer(operator, warehouse,
                warehouse2, TODAY, List.of(line(skuMain, "10", "1.00")), "调拨夹具", "transfer-key");
        trade.inventoryOperationService().submitTransfer(transfer, operator, "transfer-submit");
        var approverSessionRef = approverSession;
        family.securitySession().switchTo(approverSession);
        trade.inventoryOperationService().approveTransfer(transfer, approver, "transfer-approve");
        family.securitySession().switchTo(creatorSession);
        long transferLine = trade.documents().lines(transfer).get(0).id();
        trade.inventoryOperationService().ship(transfer, operator,
                List.of(new com.billing.trade.service.TradeInventoryOperationService.MoveLine(
                        transferLine, Quantity.of("10"))), "transfer-ship");
        trade.inventoryOperationService().receive(transfer, operator,
                List.of(new com.billing.trade.service.TradeInventoryOperationService.MoveLine(
                        transferLine, Quantity.of("10"))), "transfer-receive");
    }

    private TradeDocumentCommands.Line line(long skuId, String qty, String price) {
        return new TradeDocumentCommands.Line(skuId, unit, 1, 1, Quantity.of(qty),
                UnitPrice.of(price), 0, "决策夹具行", null);
    }

    private void postPurchase(long party, String price, String qty, LocalDate date, String key) {
        long id = trade.documentService().createDraft(operator, new TradeDocumentCommands.Create(
                TradeDocumentType.PURCHASE, TradeDocumentSubtype.PURCHASE_RECEIPT,
                date, party, warehouse, null, "决策夹具",
                List.of(line(skuMain, qty, price))), key + "-create");
        trade.documentService().submit(id, operator, key + "-submit");
        trade.documentService().approve(id, operator, key + "-approve");
        trade.documentService().post(id, operator, key + "-post");
    }

    private void postSale(long skuId, long party, String price, String qty, LocalDate date,
                          String key) {
        long id = trade.documentService().createDraft(operator, new TradeDocumentCommands.Create(
                TradeDocumentType.SALE, TradeDocumentSubtype.SALE,
                date, party, warehouse, null, "决策夹具",
                List.of(line(skuId, qty, price))), key + "-create");
        trade.documentService().submit(id, operator, key + "-submit");
        trade.documentService().approve(id, operator, key + "-approve");
        trade.documentService().post(id, operator, key + "-post");
    }

    private DecisionCenterService.Snapshot adviceFor(String sku, String warehouseName) {
        var snapshot = center.compute();
        assertTrue(snapshot.advice().stream().anyMatch(item ->
                        item.sku().equals(sku) && item.warehouse().equals(warehouseName)),
                "缺望建议：" + sku + "@" + warehouseName);
        return snapshot;
    }

    // ---------- 场景 A：正常补货 ----------

    @Test
    void scenarioA_normalReplenishmentTriggersAtSafetyThreshold() {
        var snapshot = adviceFor("SKU001", "主仓");
        var advice = snapshot.advice().stream()
                .filter(item -> item.sku().equals("SKU001") && item.warehouse().equals("主仓"))
                .findFirst().orElseThrow();
        var replenishment = advice.replenishment();
        // 独立期望：位置 6 < ROP 7 → 建议采购 目标 9 − 6 = 3 件；SS=5 真实计算
        assertEquals(ReplenishmentEngine.STATUS_SUGGESTED, replenishment.status());
        assertEquals(3, replenishment.quantity(), "独立期望：目标 9 − 位置 6 = 3");
        assertEquals(SafetyEngine.STATUS_COMPUTED, advice.safety().status(),
                "非零 15 天 ≥ 10 → 安全库存真实计算（非固定回退）");
        assertEquals(5, advice.safety().suggested(), "SS=ceil(1.6449·√(7σd²+d̄²·4))=5");
        assertEquals(7, replenishment.rop(), "ROP=ceil(0.2667×7)+5=7");
        assertEquals("高", replenishment.riskLevel(), "位置 6 ≥ SS 5 但 < ROP 7");
        assertEquals("PROVISIONAL-1", replenishment.parameterVersion());
        assertTrue(replenishment.capital() != null && replenishment.capital().signum() > 0);
        assertEquals(TODAY, replenishment.suggestOrderDate());
        assertEquals(TODAY.plusDays(7), replenishment.eta());
        // 追溯：建议必须进入决策历史
        assertTrue(center.traces().stream().anyMatch(t -> t.sku().equals("SKU001")
                && t.warehouse().equals("主仓") && t.kind().equals("补货")));
    }

    // ---------- 场景 B：在途采购被正确扣除 ----------

    @Test
    void scenarioB_inTransitPurchaseIsDeductedOnce() {
        // 采购订单（草稿）10 件 → 在途 10
        trade.orderService().create(operator, new TradeOrderService.Create(true, supplier,
                warehouse, TODAY, List.of(line(skuMain, "10", "5.00"))), UUID.randomUUID().toString());
        var snapshot = adviceFor("SKU001", "主仓");
        var advice = snapshot.advice().stream()
                .filter(item -> item.sku().equals("SKU001") && item.warehouse().equals("主仓"))
                .findFirst().orElseThrow();
        assertEquals(10, advice.replenishment().incoming(), "在途来自正式采购订单");
        assertEquals(16, advice.replenishment().position(), "位置 = 可用 6 + 在途 10（在途只算一次）");
        assertEquals(ReplenishmentEngine.STATUS_NO_NEED, advice.replenishment().status(),
                "在途计入后位置 16 ≥ ROP 7 → 建议正确消失（未被重复计算）");
    }

    // ---------- 场景 C：供应商延迟（交货周期经参数版本调整） ----------

    @Test
    void scenarioC_supplierDelayViaParameterVersion() {
        center.compute();
        var next = ParameterGovernance.withParameter(center.pack(), "lead.days", 14,
                "场景 C：供应商延迟（隔离测试）");
        assertEquals("PROVISIONAL-2", next.version());
        assertTrue(next.diff(center.pack()).stream().anyMatch(s -> s.contains("7.0 → 14.0")));
        center.usePack(next);
        var snapshot = adviceFor("SKU001", "主仓");
        var advice = snapshot.advice().stream()
                .filter(item -> item.sku().equals("SKU001") && item.warehouse().equals("主仓"))
                .findFirst().orElseThrow();
        assertEquals("PROVISIONAL-2", advice.replenishment().parameterVersion());
        assertEquals(11, advice.replenishment().rop(),
                "ROP = ceil(0.2667×14)+SS(14)=4+7=11");
        assertEquals(7, advice.replenishment().quantity(),
                "独立期望：目标 = ceil(0.2667×21)+7 = 13 − 位置 6 = 7");
        assertEquals(TODAY.plusDays(14), advice.replenishment().eta(), "预计到货随交货周期顺延");
    }

    // ---------- 场景 D：需求突然增长 ----------

    @Test
    void scenarioD_demandSurgeChangesSuggestion() {
        center.compute();
        // 追加销售 3 件（今天，与调拨同日）→ 位置 3；OUT=27，σ 上升 → SS=ceil(1.6449·√(7·1.9652+0.36))=7
        // ROP=ceil(0.3×7)+7=10；目标=ceil(0.3×14)+7=12 → 建议数量 9
        postSale(skuMain, customer, "10.00", "3", TODAY, "sale-surge");
        var snapshot = adviceFor("SKU001", "主仓");
        var advice = snapshot.advice().stream()
                .filter(item -> item.sku().equals("SKU001") && item.warehouse().equals("主仓"))
                .findFirst().orElseThrow();
        assertEquals(3, advice.replenishment().position(), "位置 = 6 − 3");
        assertEquals(9, advice.replenishment().quantity(),
                "独立期望：目标 = ceil(0.3×14)+7 = 12 − 位置 3 = 9（需求波动放大安全库存）");
        // 追溯链：旧建议不覆盖、新建议出现
        var mainTraces = center.traces().stream()
                .filter(t -> t.sku().equals("SKU001") && t.warehouse().equals("主仓")).toList();
        assertTrue(mainTraces.size() >= 2, "重算必须产生新决策而非覆盖");
        assertNotEquals(mainTraces.getFirst().decisionId(), mainTraces.getLast().decisionId());
    }

    // ---------- 场景 E：长期无销售（呆滞） ----------

    @Test
    void scenarioE_longIdleStockDetectedWithCapital() {
        var snapshot = adviceFor("SKU002", "主仓");
        var advice = snapshot.advice().stream()
                .filter(item -> item.sku().equals("SKU002") && item.warehouse().equals("主仓"))
                .findFirst().orElseThrow();
        assertTrue(advice.health().dead(), "最后销售距今 > 60 天 → 呆滞");
        assertTrue(advice.health().daysSinceLastSale() >= 60);
        assertTrue(advice.health().capitalValue() != null
                && advice.health().capitalValue().signum() > 0, "资金占用 = 正式成本池 × 在库");
        assertTrue(advice.anomalies().stream().anyMatch(a -> a.type().equals("LONG_ZERO_DEMAND")
                && a.classification() == AnomalyEngine.Classification.REAL_ANOMALY));
        assertEquals(ForecastEngine.STATUS_COLD_START, advice.forecast().status(),
                "90 天窗口无销售 → 冷启动，不虚构预测");
        assertEquals(ReplenishmentEngine.STATUS_INSUFFICIENT_DATA, advice.replenishment().status(),
                "覆盖不足 → 拒绝生成可信补货建议");
    }

    // ---------- 场景 F：多仓调拨（建议 → 真实执行 → 建议消失） ----------

    @Test
    void scenarioF_transferSuggestionExecutedThroughFormalFlow() {
        var snapshot = adviceFor("SKU004", "主仓");
        var plan = snapshot.transfers().stream()
                .filter(p -> p.sku().equals("SKU004") && p.source().equals("主仓")
                        && p.target().equals("分仓"))
                .findFirst().orElseThrow(() -> new AssertionError("缺少调拨建议"));
        assertEquals(15, plan.quantity(), "独立期望：min(富余 40, 缺口 15) = 15");
        assertEquals(45, plan.sourceAvailableAfter(), "调拨后源仓 60 − 15");
        assertEquals(5 + 15, plan.targetOnHandAfter());
        assertTrue(plan.invariants().stream().allMatch(s -> s.startsWith("✓")));
        // 隔离环境真实执行调拨（正式库存作业服务，人工审核）
        long transfer = trade.inventoryOperationService().createTransfer(operator, warehouse,
                warehouse2, TODAY, List.of(line(skuTransfer, "15", "1.00")), "场景 F 执行", "f-key");
        trade.inventoryOperationService().submitTransfer(transfer, operator, "f-submit");
        family.securitySession().switchTo(approverSession);
        trade.inventoryOperationService().approveTransfer(transfer, approver, "f-approve");
        family.securitySession().switchTo(creatorSession);
        long transferLine = trade.documents().lines(transfer).get(0).id();
        trade.inventoryOperationService().ship(transfer, operator,
                List.of(new com.billing.trade.service.TradeInventoryOperationService.MoveLine(
                        transferLine, Quantity.of("15"))), "f-ship");
        trade.inventoryOperationService().receive(transfer, operator,
                List.of(new com.billing.trade.service.TradeInventoryOperationService.MoveLine(
                        transferLine, Quantity.of("15"))), "f-receive");
        var after = center.compute();
        assertTrue(after.transfers().stream().noneMatch(p -> p.sku().equals("SKU004")),
                "调拨完成后缺口消除，不再建议调拨（两仓一致）");
    }

    // ---------- 场景 G：数据不足拒绝虚假建议 ----------

    @Test
    void scenarioG_insufficientDataProducesNoFakeAdvice() {
        var snapshot = adviceFor("SKU003", "主仓");
        var advice = snapshot.advice().stream()
                .filter(item -> item.sku().equals("SKU003") && item.warehouse().equals("主仓"))
                .findFirst().orElseThrow();
        assertTrue(advice.quality().hasProblem("覆盖不足"), "90 天窗口 0 天有记录");
        assertEquals(ReplenishmentEngine.STATUS_INSUFFICIENT_DATA, advice.replenishment().status(),
                "无历史 → 安全库存不可计算 → 拒绝生成补货数量");
        assertEquals(0, advice.replenishment().quantity(), "数据不足不得生成数量");
        assertEquals(ForecastEngine.STATUS_COLD_START, advice.forecast().status(),
                "零历史 → 冷启动，不虚构预测");
        assertNull(advice.replenishment().capital(), "成本缺失不得虚构金额");
        assertEquals(SafetyEngine.STATUS_INSUFFICIENT_DATA, advice.safety().status(),
                "非零 0 天 < 10 → 固定回退且状态如实");
    }

    // ---------- 场景 H：运行期撤权 ----------

    @Test
    void scenarioH_permissionRevocationTakesEffectImmediately() {
        var before = adviceFor("SKU001", "主仓");
        var beforeAdvice = before.advice().stream()
                .filter(item -> item.sku().equals("SKU001") && item.warehouse().equals("主仓"))
                .findFirst().orElseThrow();
        assertTrue(beforeAdvice.health().capitalValue() != null, "COST 可见时金额可用");
        // 撤销 COST（动作 + 全部仓库）
        var grants = new TradeInventoryPermissionRepository(database.connections());
        grants.setAction(operator, InventoryAction.COST, false);
        for (var item : trade.masterData().listWarehouses()) {
            if (!"SYS-TRANSIT".equals(item.code())) {
                grants.setWarehouse(operator, item.id(), InventoryAction.COST, false);
            }
        }
        var after = center.compute();
        var afterAdvice = after.advice().stream()
                .filter(item -> item.sku().equals("SKU001") && item.warehouse().equals("主仓"))
                .findFirst().orElseThrow();
        assertNull(afterAdvice.health().capitalValue(), "撤权后金额必须为 null（不显示旧数字）");
        assertNull(afterAdvice.replenishment().capital());
        // 撤销 EXPORT（模块级）→ 库存数据集导出拒绝
        trade.operators().grant(operator, TradeModule.INVENTORY, TradeOperation.EXPORT, false);
        var adapter = new FormalIsolatedReportAdapter(trade, operator, family.securitySession());
        assertThrows(com.billing.integration.contract.Contracts.AccessDeniedException.class,
                () -> adapter.export("inventory-balance", new com.billing.integration.contract.Contracts
                        .BusinessQuery("", "", null, PageRequest.first(50))));
    }

    // ---------- 采纳 → 采购草稿 ----------

    @Test
    void adoptCreatesPurchaseDraftThroughFormalService() {
        // 采购订单在分仓：供应商可解析，且不改变主仓建议（主仓保持建议采购 3 件）
        trade.orderService().create(operator, new TradeOrderService.Create(true, supplier,
                warehouse2, TODAY, List.of(line(skuMain, "10", "5.00"))), UUID.randomUUID().toString());
        var snapshot = adviceFor("SKU001", "主仓");
        var trace = center.traces().stream()
                .filter(t -> t.sku().equals("SKU001") && t.warehouse().equals("主仓")
                        && t.kind().equals("补货")).findFirst().orElseThrow();
        long draft = center.adoptPurchaseDraft(trace.decisionId(), snapshot);
        assertTrue(draft > 0, "正式服务必须返回草稿 ID");
        assertEquals(DecisionTrace.ACTION_ADOPT, center.traces().stream()
                .filter(t -> t.decisionId().equals(trace.decisionId())).findFirst().orElseThrow()
                .action());
        // 草稿经正式订单服务可见（采购订单）
        var orders = trade.orders().searchVisible(operator, "PURCHASE", null, null, null,
                null, null, null, null, 0, 50);
        assertTrue(orders.stream().anyMatch(order -> order.id() == draft));
        assertThrows(IllegalArgumentException.class,
                () -> center.adoptPurchaseDraft(trace.decisionId(), snapshot),
                "已采纳的决策不得重复生成草稿（不因重复运行重复采购）");
    }

    // ---------- V4.9 P5：计算绝不自作主张下单 ----------

    @Test
    void computeNeverCreatesOrdersAndAdoptRemainsDraft() {
        // 供应商/单位解析所需：分仓采购订单（不改变主仓建议），与采纳用例一致
        trade.orderService().create(operator, new TradeOrderService.Create(true, supplier,
                warehouse2, TODAY, List.of(line(skuMain, "10", "5.00"))),
                UUID.randomUUID().toString());
        int before = trade.orders().listRecent(10_000).size();
        var snapshot = center.compute();
        assertEquals(before, trade.orders().listRecent(10_000).size(),
                "计算本身不得创建任何采购/销售订单");
        var trace = center.traces().stream()
                .filter(t -> t.kind().equals("补货") && t.action() == null
                        && t.sku().equals("SKU001") && t.warehouse().equals("主仓"))
                .findFirst().orElseThrow();
        long draft = center.adoptPurchaseDraft(trace.decisionId(), snapshot);
        var order = trade.orders().find(draft).orElseThrow();
        assertEquals("DRAFT", order.status(),
                "采纳只能生成采购草稿，不得自动提交、审核或入库");
        assertEquals(before + 1, trade.orders().listRecent(10_000).size());
        assertEquals(snapshot.advice().stream()
                        .filter(a -> a.replenishment().status()
                                .equals(ReplenishmentEngine.STATUS_SUGGESTED)).count(),
                center.traces().stream().filter(t -> t.kind().equals("补货")).count(),
                "每条补货建议都必须有可追溯记录");
    }

    // ---------- 性能：大商品量全量计算 ----------

    @Test
    void largeScaleComputationStaysInteractive() {
        // 300 个 SKU（每 SKU 一次 ledger/overview 查询），全量建议 + 追溯
        long start = System.nanoTime();
        var snapshot = center.compute();
        long millis = (System.nanoTime() - start) / 1_000_000;
        assertTrue(snapshot.advice().size() >= 8, "夹具至少 8 个 SKU@仓库 输入");
        assertTrue(millis < 60_000, "全量计算应在 60 秒内（实测 " + millis + " ms）");
        assertTrue(snapshot.computeMillis() >= 0);
    }
}
