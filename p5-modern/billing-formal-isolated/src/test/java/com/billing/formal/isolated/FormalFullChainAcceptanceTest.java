package com.billing.formal.isolated;

import static org.junit.jupiter.api.Assertions.*;

import com.billing.app.AppPaths;
import com.billing.app.AppServices;
import com.billing.app.AppVersion;
import com.billing.app.TradeServices;
import com.billing.db.Database;
import com.billing.trade.domain.BusinessPeriod;
import com.billing.trade.domain.FundAccount;
import com.billing.trade.domain.Goods;
import com.billing.trade.domain.Party;
import com.billing.trade.domain.Quantity;
import com.billing.trade.domain.Sku;
import com.billing.trade.domain.TradeAmount;
import com.billing.trade.domain.TradeDocument;
import com.billing.trade.domain.TradeDocumentSubtype;
import com.billing.trade.domain.TradeDocumentType;
import com.billing.trade.domain.Unit;
import com.billing.trade.domain.UnitPrice;
import com.billing.trade.domain.Warehouse;
import com.billing.trade.repository.TradeCostRepository;
import com.billing.trade.repository.TradeInventoryPermissionRepository;
import com.billing.trade.security.InventoryAction;
import com.billing.trade.security.TradeModule;
import com.billing.trade.security.TradeOperation;
import com.billing.trade.service.TradeDocumentCommands;
import com.billing.trade.service.TradeOpeningBalanceService;
import com.billing.trade.service.TradeReturnService;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * V4.9 P0/P1：从零隔离账套执行完整业务链，并用独立金向量逐项核对。
 *
 * <p>规则：
 * <ul>
 *   <li>全部写入只经正式 Service/Repository；不直接插入业务结果行；</li>
 *   <li>预期值由本测试的独立算式给出（BigDecimal/整数分），不调用生产算法；</li>
 *   <li>金额一律以“分”比较，不做 double 转换；</li>
 *   <li>每个用例使用独立临时目录，绝不访问真实账本。</li>
 * </ul>
 */
class FormalFullChainAcceptanceTest {

    private static final LocalDate OPENING = LocalDate.of(2026, 1, 1);
    private static final LocalDate TODAY = LocalDate.of(2026, 11, 17);
    private static final String PERIOD = "2026-11";
    private static final long Q = 10_000L; // 数量缩放 1e4

    @TempDir Path temp;

    private Path home;
    private Database database;
    private AppServices family;
    private TradeServices trade;
    private long operator;
    private long approver;
    private com.billing.security.AccessContext creatorSession;
    private com.billing.security.AccessContext approverSession;
    private long sku;
    private long unit;
    private long warehouse;
    private long customer;
    private long supplier;
    private long cash;
    private long equity;

    // ------------------------------------------------------------------
    // fixture
    // ------------------------------------------------------------------

    private void openLedger() {
        home = temp.resolve("ledger");
        var paths = AppPaths.resolve(home.resolve("prog"), home.resolve("fallback"));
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
                creatorSession, "V49 审核员", com.billing.domain.FamilyRole.MEMBER);
        var approverSession = login(approverIdentity);
        trade = TradeServices.create(database, family);

        // 期间：期初 + 本月
        trade.periods().upsert(new BusinessPeriod(0, "2026-01",
                LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 31), "OPEN"));
        YearMonth current = YearMonth.from(TODAY);
        trade.periods().upsert(new BusinessPeriod(0, current.toString(),
                current.atDay(1), current.atEndOfMonth(), "OPEN"));

        unit = trade.masterData().insertUnit(new Unit(0, "PCS", "个", 0, "ACTIVE"));
        warehouse = trade.masterData().insertWarehouse(new Warehouse(0, "WH01", "主仓",
                null, null, null, true, "ACTIVE"));
        long goods = trade.masterData().insertGoods(new Goods(0, "G001", "验收商品", "GOODS",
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
        equity = trade.masterData().insertFundAccount(new FundAccount(0, "OPEN-EQ", "期初权益",
                "OTHER", "CNY", false, "ACTIVE", null));

        operator = trade.operators().insert("OP1", "V49 操作员", identity);
        approver = trade.operators().insert("OP2", "V49 审核员", approverIdentity);
        for (var module : TradeModule.values()) {
            for (var op : TradeOperation.values()) {
                trade.operators().grant(operator, module, op, true);
                trade.operators().grant(approver, module, op, true);
            }
        }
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
        this.approverSession = approverSession;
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

    /** 期初：10 件 @10.00；应收 500.00；应付 300.00；现金 1000.00。 */
    private void initializeOpening() {
        trade.openingBalanceService().initialize(operator,
                new TradeOpeningBalanceService.Request(OPENING,
                        List.of(new TradeOpeningBalanceService.InventoryOpening(sku, unit, warehouse,
                                Quantity.of("10").toScaled(), 10_000)),
                        List.of(new TradeOpeningBalanceService.PartyOpening(customer, 50_000,
                                LocalDate.of(2026, 2, 15))),
                        List.of(new TradeOpeningBalanceService.PartyOpening(supplier, 30_000,
                                LocalDate.of(2026, 2, 20))),
                        List.of(new TradeOpeningBalanceService.FundOpening(cash, 100_000)),
                        equity, "V49 独立金向量期初"),
                UUID.randomUUID().toString());
    }

    private long post(TradeDocumentType type, TradeDocumentSubtype subtype, long party,
                      String price, String qty, String key) {
        long id = trade.documentService().createDraft(operator, new TradeDocumentCommands.Create(
                type, subtype, TODAY, party, warehouse, null, "V49 验收单据",
                List.of(new TradeDocumentCommands.Line(sku, unit, 1, 1, Quantity.of(qty),
                        UnitPrice.of(price), 0, "V49 验收行", null))), key + "-create");
        trade.documentService().submit(id, operator, key + "-submit");
        trade.documentService().approve(id, operator, key + "-approve");
        trade.documentService().post(id, operator, key + "-post");
        return id;
    }

    private long saleReturn(long saleId, String qty, String key) {
        long id = trade.returnService().createSaleReturn(operator, saleId, TODAY,
                "V49 销售退货", List.of(new TradeReturnService.ReturnLine(
                        trade.documents().lines(saleId).getFirst().id(), Quantity.of(qty))), key);
        trade.returnService().submit(id, operator, key + "-submit");
        family.securitySession().switchTo(approverSession);
        try {
            trade.returnService().approve(id, approver, key + "-approve");
        } finally {
            family.securitySession().switchTo(creatorSession);
        }
        trade.returnService().post(id, operator, key + "-post");
        return id;
    }

    private long purchaseReturn(long purchaseId, String qty, String key) {
        long id = trade.returnService().createPurchaseReturn(operator, purchaseId, TODAY,
                "V49 采购退货", List.of(new TradeReturnService.ReturnLine(
                        trade.documents().lines(purchaseId).getFirst().id(), Quantity.of(qty))), key);
        trade.returnService().submit(id, operator, key + "-submit");
        family.securitySession().switchTo(approverSession);
        try {
            trade.returnService().approve(id, approver, key + "-approve");
        } finally {
            family.securitySession().switchTo(creatorSession);
        }
        trade.returnService().post(id, operator, key + "-post");
        return id;
    }

    private void processVouchers() {
        var result = trade.voucherService().processAndPostPending(operator, 200);
        assertFalse(result.hasErrors(), String.join("\n", result.errors()));
    }

    private long stockScaled() {
        return trade.stock().balance(sku, warehouse);
    }

    private long stockLedgerNet() {
        return trade.stock().ledgerNet(sku, warehouse);
    }

    private long poolAmount() {
        return trade.costService().pool(sku, warehouse).orElseThrow().amountMinor();
    }

    private long arBalance() {
        return trade.settlements().sumOpenReceivableBalance();
    }

    private long apBalance() {
        return trade.payables().sumOpenPayableBalance();
    }

    private long fundBalance() {
        return trade.fundLedger().netForAccount(cash);
    }

    private void assertTrialBalanced(String periodKey, long expectedDebit, long expectedCredit) {
        var trial = trade.financialReportService().trialBalance(operator, periodKey);
        assertTrue(trial.balanced(), "试算必须平衡：" + periodKey);
        assertEquals(expectedDebit, trial.totalDebitMinor());
        assertEquals(expectedCredit, trial.totalCreditMinor());
    }

    @AfterEach
    void tearDown() {
        if (database != null) {
            database.close();
        }
    }

    // ------------------------------------------------------------------
    // P0: 采购/销售/收付款完整链 + 独立金向量
    // ------------------------------------------------------------------

    @Test
    @DisplayName("P0/P1 采购→应付→付款核销；销售→应收→成本→毛利；凭证与报表金向量精确一致")
    void purchaseAndSalesChainProduceExactGoldVector() {
        openLedger();
        initializeOpening();

        // 采购 10 件 @20.00 = 200.00
        long purchase = post(TradeDocumentType.PURCHASE, TradeDocumentSubtype.PURCHASE_RECEIPT,
                supplier, "20.00", "10", "p0-purchase");
        // 销售 4 件 @50.00 = 200.00
        long sale = post(TradeDocumentType.SALE, TradeDocumentSubtype.SALE,
                customer, "50.00", "4", "p0-sale");

        // 独立金向量（整数分，MAVG）
        assertEquals(10_000 + 20_000 - 6_000, poolAmount(), "成本池 = 期初 + 采购 - 销售成本");
        assertEquals(10_000 + 20_000, poolAmount() + 6_000);
        assertEquals(16 * Q, stockScaled(), "库存数量 = 10 + 10 - 4");
        assertEquals(stockScaled(), stockLedgerNet(), "账面数量必须等于库存流水净额");
        assertEquals(50_000 + 20_000, arBalance(), "应收 = 期初 500 + 销售 200");
        assertEquals(30_000 + 20_000, apBalance(), "应付 = 期初 300 + 采购 200");

        // 收款 200.00 核销销售应收；付款 200.00 核销采购应付
        long receipt = trade.settlementService().recordReceipt(operator, customer, cash,
                TradeAmount.ofYuan("200.00"), TODAY, "p0-receipt");
        long receivable = trade.settlements().findReceivableByDocument(sale).orElseThrow().id();
        trade.settlementService().allocate(operator, receipt, receivable,
                TradeAmount.ofYuan("200.00"), "p0-receipt-alloc");
        long disbursement = trade.payableService().recordDisbursement(operator, supplier, cash,
                TradeAmount.ofYuan("200.00"), TODAY, "p0-payment");
        long payable = trade.payables().findPayableByDocument(purchase).orElseThrow().id();
        trade.payableService().allocate(operator, disbursement, payable,
                TradeAmount.ofYuan("200.00"), "p0-payment-alloc");

        assertEquals(50_000, arBalance(), "销售应收已全部核销，仅剩期初应收");
        assertEquals(30_000, apBalance(), "采购应付已全部核销，仅剩期初应付");

        processVouchers();

        assertEquals(100_000, fundBalance(), "资金 = 期初 1000 + 收款 200 - 付款 200");

        // 凭证不变量：期内借贷平衡；科目余额与金向量一致
        // 采购 200 + 销售 200 + 成本 60 + 收款 200 + 收款核销 200 + 付款 200 + 付款核销 200
        assertTrialBalanced(PERIOD, 20_000 + 20_000 + 6_000 + 20_000 + 20_000 + 20_000 + 20_000,
                20_000 + 20_000 + 6_000 + 20_000 + 20_000 + 20_000 + 20_000);
        assertEquals(24_000, trade.voucherRepository().accountSignedBalance("1201"),
                "存货科目 = 期初 100 + 采购 200 - 销售成本 60");
        assertEquals(50_000, trade.voucherRepository().accountSignedBalance("1101"),
                "应收科目 = 期初 500（销售已收款）");
        assertEquals(-30_000, trade.voucherRepository().accountSignedBalance("2001"),
                "应付科目 = 期初 300（采购已付款）");
        assertEquals(0, trade.voucherRepository().accountSignedBalance("2101"),
                "客户预收在收款并核销后归零");
        assertEquals(0, trade.voucherRepository().accountSignedBalance("1301"),
                "预付在付款并核销后归零");
        assertEquals(-20_000, trade.voucherRepository().accountSignedBalance("4001"),
                "收入为贷方余额（signed = 借 - 贷）");
        assertEquals(6_000, trade.voucherRepository().accountSignedBalance("5001"));
        assertEquals(100_000, trade.voucherRepository().fundAccountSignedBalance(cash));

        // 财务报表：利润表与毛利报表使用独立预期
        var income = trade.financialReportService().incomeStatement(operator,
                TODAY.withDayOfMonth(1), TODAY.withDayOfMonth(TODAY.lengthOfMonth()));
        assertEquals(20_000, income.revenueMinor());
        assertEquals(6_000, income.expenseMinor());
        assertEquals(14_000, income.netProfitMinor());

        var gross = trade.grossProfitService().report(operator,
                TODAY.withDayOfMonth(1), TODAY.withDayOfMonth(TODAY.lengthOfMonth()));
        assertEquals(20_000, gross.netSalesMinor());
        assertEquals(0, gross.returnsMinor());
        assertEquals(6_000, gross.salesCostMinor());
        assertEquals(14_000, gross.grossProfitMinor());

        var balance = trade.financialReportService().balanceSheet(operator, TODAY);
        assertTrue(balance.balanced(), "资产负债表必须平衡");

        // 幂等：再次处理无新增凭证
        long before = trade.voucherRepository().countByPeriod(PERIOD);
        processVouchers();
        assertEquals(before, trade.voucherRepository().countByPeriod(PERIOD),
                "重复处理不得重复生成凭证");
    }

    // ------------------------------------------------------------------
    // P0: 退货/冲销 + 重启持久化
    // ------------------------------------------------------------------

    @Test
    @DisplayName("P0/P1 销售退货/采购退货/收款冲销精确回滚，关闭重启后事实不变")
    void returnsAndReversalThenRestartKeepExactFacts() {
        openLedger();
        initializeOpening();
        long purchase = post(TradeDocumentType.PURCHASE, TradeDocumentSubtype.PURCHASE_RECEIPT,
                supplier, "20.00", "10", "r-purchase");
        long sale = post(TradeDocumentType.SALE, TradeDocumentSubtype.SALE,
                customer, "50.00", "4", "r-sale");

        // 销售退货 1 件：收入 -50.00，成本回滚 -15.00，库存 16+1 = 17
        long saleReturnId = saleReturn(sale, "1", "r-sale-return");
        assertEquals(17 * Q, stockScaled());
        assertEquals(25_500, poolAmount(), "成本池 = 240.00 + 15.00");
        // 应收：期初 500 + 销售 200 - 退货 50 = 650.00
        assertEquals(65_000, arBalance());

        // 采购退货 2 件：应付 -40.00，库存 17-2 = 15，成本池 -40.00
        purchaseReturn(purchase, "2", "r-purchase-return");
        assertEquals(15 * Q, stockScaled());
        assertEquals(21_500, poolAmount(), "成本池 = 255.00 - 40.00");
        assertEquals(30_000 + 20_000 - 4_000, apBalance());

        // 收款 150.00 核销销售净应收（200 - 50）→ 销售应收清零
        long receipt = trade.settlementService().recordReceipt(operator, customer, cash,
                TradeAmount.ofYuan("150.00"), TODAY, "r-receipt");
        long receivable = trade.settlements().findReceivableByDocument(sale).orElseThrow().id();
        trade.settlementService().allocate(operator, receipt, receivable,
                TradeAmount.ofYuan("150.00"), "r-receipt-alloc");
        assertEquals(65_000 - 15_000, arBalance());

        // 收款冲销：应收回到 650.00，资金回到 1000.00，原收款不可重复冲销
        trade.reversalService().reverseReceipt(operator, receipt, "V49 冲销验收",
                UUID.randomUUID().toString());
        assertEquals(65_000, arBalance(), "冲销后应收必须精确恢复");
        assertEquals(100_000, fundBalance(), "冲销后资金必须精确恢复");
        assertThrows(com.billing.infra.BusinessException.class,
                () -> trade.reversalService().reverseReceipt(operator, receipt, "重复冲销",
                        UUID.randomUUID().toString()),
                "同一收款不得重复冲销");

        processVouchers();

        // 净额：销售 200 - 退货 50 = 150；成本 60 - 15 = 45；毛利 105
        var gross = trade.grossProfitService().report(operator,
                TODAY.withDayOfMonth(1), TODAY.withDayOfMonth(TODAY.lengthOfMonth()));
        assertEquals(20_000, gross.netSalesMinor());
        assertEquals(5_000, gross.returnsMinor());
        assertEquals(4_500, gross.salesCostMinor());
        assertEquals(10_500, gross.grossProfitMinor());

        long vouchersBeforeRestart = trade.voucherRepository().countByPeriod(PERIOD);
        long stockBefore = stockScaled();
        long poolBefore = poolAmount();
        long arBefore = arBalance();
        long apBefore = apBalance();
        long fundBefore = fundBalance();

        // 关闭并重启同一隔离账套（凭据只在本进程内随机生成）
        database.close();
        database = null;
        var paths = AppPaths.resolve(home.resolve("prog"), home.resolve("fallback"));
        database = Database.open(paths, AppVersion.SCHEMA_VERSION, AppVersion.VERSION);
        family = AppServices.create(database, paths, AppVersion.VERSION);
        var auth = family.authenticationService();
        var firstIdentity = auth.identities().getFirst();
        long identity = firstIdentity.id();
        char[] secret = UUID.randomUUID().toString().toCharArray();
        try {
            try {
                auth.initializeCredential(identity, "PASSWORD", secret);
            } catch (com.billing.infra.BusinessException already) {
                family.familySecurity().deleteCredential(identity);
                family.familySecurity().updateIdentity(identity, firstIdentity.role(),
                        firstIdentity.status(), true, java.time.LocalDateTime.now());
                auth.initializeCredential(identity, "PASSWORD", secret);
            }
            family.securitySession().switchTo(auth.authenticate(identity, secret));
        } finally {
            Arrays.fill(secret, '\0');
        }
        trade = TradeServices.create(database, family);
        // 重开后操作员从库中取回（不改写）
        operator = trade.operators().findByCode("OP1").orElseThrow().id();
        approver = trade.operators().findByCode("OP2").orElseThrow().id();

        assertEquals(stockBefore, stockScaled(), "重启后库存数量一致");
        assertEquals(poolBefore, poolAmount(), "重启后成本池一致");
        assertEquals(arBefore, arBalance(), "重启后应收一致");
        assertEquals(apBefore, apBalance(), "重启后应付一致");
        assertEquals(fundBefore, fundBalance(), "重启后资金一致");
        assertEquals(vouchersBeforeRestart, trade.voucherRepository().countByPeriod(PERIOD),
                "重启后凭证数量一致");
        // 采购 200 + 销售 260 + 销售退货 65 + 采购退货 40
        // + 收款 150 + 收款核销 150 + 收款冲销 150 + 核销冲销 150
        assertTrialBalanced(PERIOD,
                20_000 + 20_000 + 6_000 + 5_000 + 1_500 + 4_000
                        + 15_000 + 15_000 + 15_000 + 15_000,
                20_000 + 20_000 + 6_000 + 5_000 + 1_500 + 4_000
                        + 15_000 + 15_000 + 15_000 + 15_000);
        // 明细可重新读取
        assertEquals(TradeDocumentSubtype.SALE_RETURN,
                trade.documents().find(saleReturnId).orElseThrow().documentSubtype());
        assertTrue(trade.documents().find(purchase).isPresent());
    }

    // ------------------------------------------------------------------
    // P0: 期初冲销与重建
    // ------------------------------------------------------------------

    @Test
    @DisplayName("P0 期初冲销全额反向，随后重建期初仍平衡")
    void openingReversalThenRebuildStaysBalanced() {
        openLedger();
        initializeOpening();
        assertEquals(10 * Q, stockScaled());
        assertEquals(10_000, poolAmount());
        assertEquals(50_000, arBalance());
        assertEquals(30_000, apBalance());
        assertEquals(100_000, fundBalance());

        var reversal = trade.openingBalanceService().reverse(operator, OPENING,
                "V49 期初冲销", UUID.randomUUID().toString());
        assertFalse(reversal.reversedDocumentIds().isEmpty());
        assertEquals(0, stockScaled(), "冲销后期初库存归零");
        assertEquals(0, poolAmount(), "冲销后成本池归零");
        assertEquals(0, arBalance(), "冲销后应收归零");
        assertEquals(0, apBalance(), "冲销后应付归零");
        assertEquals(0, fundBalance(), "冲销后资金归零");
        assertEquals(0, trade.voucherRepository().accountSignedBalance("1201"));
        assertEquals(0, trade.voucherRepository().accountSignedBalance("1101"));
        assertEquals(0, trade.voucherRepository().accountSignedBalance("2101"));

        // 重建期初：5 件 @20.00，现金 500.00，应收 250.00，应付 150.00
        trade.openingBalanceService().initialize(operator,
                new TradeOpeningBalanceService.Request(OPENING,
                        List.of(new TradeOpeningBalanceService.InventoryOpening(sku, unit, warehouse,
                                Quantity.of("5").toScaled(), 10_000)),
                        List.of(new TradeOpeningBalanceService.PartyOpening(customer, 25_000,
                                LocalDate.of(2026, 2, 15))),
                        List.of(new TradeOpeningBalanceService.PartyOpening(supplier, 15_000,
                                LocalDate.of(2026, 2, 20))),
                        List.of(new TradeOpeningBalanceService.FundOpening(cash, 50_000)),
                        equity, "V49 重建期初"),
                UUID.randomUUID().toString());
        assertEquals(5 * Q, stockScaled());
        assertEquals(10_000, poolAmount());
        assertEquals(25_000, arBalance());
        assertEquals(15_000, apBalance());
        assertEquals(50_000, fundBalance());
        var trial = trade.financialReportService().trialBalance(operator, "2026-01");
        assertTrue(trial.balanced(), "重建期初所在期间试算必须平衡");
    }
}
