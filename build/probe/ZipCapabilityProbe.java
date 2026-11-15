import com.billing.app.AppVersion;
import com.billing.app.TradeServices;
import com.billing.db.Database;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;

/**
 * ZIP 候选功能探针：对打包 jar 直接运行期初→凭证→账龄→毛利→冲销→重新建账闭环。
 * 仅依赖打包 jar 内的真实应用类；数据库引导复用应用自身的 AppPaths/Database/Migrator。
 */
public class ZipCapabilityProbe {

    public static void main(String[] args) throws Exception {
        Path temp = java.nio.file.Files.createTempDirectory("zip-probe-");
        var paths = com.billing.app.AppPaths.resolve(temp.resolve("prog"),
                temp.resolve("fallback"));
        Database database = Database.open(paths, AppVersion.SCHEMA_VERSION, AppVersion.VERSION);
        TradeServices trade = TradeServices.create(database);
        long operator = trade.operators().insert("OP1", "探针操作员", null);
        for (var module : com.billing.trade.security.TradeModule.values()) {
            for (var operation : com.billing.trade.security.TradeOperation.values()) {
                trade.operators().grant(operator, module, operation, true);
            }
        }
        trade.periods().upsert(new com.billing.trade.domain.BusinessPeriod(0, "2026-01",
                LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 31), "OPEN"));
        long unit = trade.masterData().insertUnit(new com.billing.trade.domain.Unit(0, "PCS",
                "个", 0, "ACTIVE"));
        long warehouse = trade.masterData().insertWarehouse(new com.billing.trade.domain.Warehouse(
                0, "WH01", "主仓", null, null, null, true, "ACTIVE"));
        long goods = trade.masterData().insertGoods(new com.billing.trade.domain.Goods(0, "G-P",
                "探针商品", "GOODS", unit, 0, "ACTIVE", null));
        long sku = trade.masterData().insertSku(new com.billing.trade.domain.Sku(0, goods,
                "SKU-P", "标准", unit, "ACTIVE"));
        trade.masterData().insertSkuUnit(sku, unit, 1, 1, true);
        long customer = trade.masterData().insertParty(new com.billing.trade.domain.Party(0,
                "CUS-P", "探针客户", null, null, null, null, "ACTIVE"));
        trade.masterData().addPartyRole(customer, "CUSTOMER");
        long supplier = trade.masterData().insertParty(new com.billing.trade.domain.Party(0,
                "SUP-P", "探针供应商", null, null, null, null, "ACTIVE"));
        trade.masterData().addPartyRole(supplier, "SUPPLIER");
        long cash = trade.masterData().insertFundAccount(new com.billing.trade.domain.FundAccount(
                0, "CASH-P", "现金", "CASH", "CNY", true, "ACTIVE", null));
        long equity = trade.masterData().insertFundAccount(new com.billing.trade.domain.FundAccount(
                0, "EQ-P", "期初权益", "OTHER", "CNY", false, "ACTIVE", null));

        // 1) 期初建账（库存 1000.00 / 应收 500.00 / 应付 300.00 / 资金 2000.00）。
        var result = trade.openingBalanceService().initialize(operator,
                new com.billing.trade.service.TradeOpeningBalanceService.Request(
                        LocalDate.of(2026, 1, 1),
                        List.of(new com.billing.trade.service.TradeOpeningBalanceService.InventoryOpening(
                                sku, unit, warehouse,
                                com.billing.trade.domain.Quantity.of("10").toScaled(), 100_000)),
                        List.of(new com.billing.trade.service.TradeOpeningBalanceService.PartyOpening(
                                customer, 50_000, LocalDate.of(2026, 2, 15))),
                        List.of(new com.billing.trade.service.TradeOpeningBalanceService.PartyOpening(
                                supplier, 30_000, LocalDate.of(2026, 2, 20))),
                        List.of(new com.billing.trade.service.TradeOpeningBalanceService.FundOpening(
                                cash, 200_000)),
                        equity, "ZIP 探针期初"),
                "zip-probe-opening");
        check("期初单据", result.inventoryDocumentId() > 0
                && result.receivableDocumentIds().size() == 1
                && result.payableDocumentIds().size() == 1
                && result.fundTransferIds().size() == 1);
        check("期初权益", result.computedEquityMinor() == 320_000);
        check("库存", trade.stock().balance(sku, warehouse) == 100_000);
        check("总账 3001", trade.voucherRepository().accountSignedBalance("3001") == -320_000);
        check("试算平衡", trialBalanced(trade, "2026-01"));

        // 2) 采购→销售→收付款真实业务闭环（打包 jar 内全链路）。
        trade.periods().upsert(new com.billing.trade.domain.BusinessPeriod(0, "2026-01",
                LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 31), "OPEN"));
        var purchaseLine = new com.billing.trade.service.TradeDocumentCommands.Line(sku, unit, 1, 1,
                com.billing.trade.domain.Quantity.of("5"),
                com.billing.trade.domain.UnitPrice.of("12.00"), 0, "探针采购", null);
        long purchase = trade.documentService().createDraft(operator,
                new com.billing.trade.service.TradeDocumentCommands.Create(
                        com.billing.trade.domain.TradeDocumentType.PURCHASE,
                        com.billing.trade.domain.TradeDocumentSubtype.PURCHASE_RECEIPT,
                        LocalDate.of(2026, 1, 2), supplier, warehouse, null, "探针采购",
                        List.of(purchaseLine)), "zip-probe-purchase");
        trade.documentService().submit(purchase, operator, "zip-probe-p-submit");
        trade.documentService().approve(purchase, operator, "zip-probe-p-approve");
        trade.documentService().post(purchase, operator, "zip-probe-p-post");
        System.out.println("[PROBE-DEBUG] after purchase stock=" + trade.stock().balance(sku, warehouse)
                + " purchaseDoc=" + trade.documents().find(purchase).map(d -> d.status() + "/" + d.lines().size()).orElse("missing"));
        check("采购入库", trade.stock().balance(sku, warehouse), 150_000);
        var saleLine = new com.billing.trade.service.TradeDocumentCommands.Line(sku, unit, 1, 1,
                com.billing.trade.domain.Quantity.of("4"),
                com.billing.trade.domain.UnitPrice.of("20.00"), 0, "探针销售", null);
        long sale = trade.documentService().createDraft(operator,
                new com.billing.trade.service.TradeDocumentCommands.Create(
                        com.billing.trade.domain.TradeDocumentType.SALE,
                        com.billing.trade.domain.TradeDocumentSubtype.SALE,
                        LocalDate.of(2026, 1, 3), customer, warehouse, null, "探针销售",
                        List.of(saleLine)), "zip-probe-sale");
        trade.documentService().submit(sale, operator, "zip-probe-s-submit");
        trade.documentService().approve(sale, operator, "zip-probe-s-approve");
        trade.documentService().post(sale, operator, "zip-probe-s-post");
        var pending = trade.voucherService().processAndPostPending(operator, 50);
        if (!pending.errors().isEmpty()) {
            throw new AssertionError("自动制证失败：" + String.join("; ", pending.errors()));
        }
        check("销售出库", trade.stock().balance(sku, warehouse), 110_000);
        long saleArId = trade.settlements().findReceivableByDocument(sale).orElseThrow().id();
        check("销售应收", trade.settlements().findReceivable(saleArId).orElseThrow()
                .balanceMinor() == 8_000);
        long paymentId = trade.settlementService().recordReceipt(operator, customer, cash,
                com.billing.trade.domain.TradeAmount.ofMinor(5_000), LocalDate.of(2026, 1, 4),
                "zip-probe-receipt");
        trade.settlementService().allocate(operator, paymentId, saleArId,
                com.billing.trade.domain.TradeAmount.ofMinor(5_000), "zip-probe-alloc");
        check("收款核销", trade.settlements().findReceivable(saleArId).orElseThrow()
                .balanceMinor() == 3_000);
        check("资金净额", trade.fundLedger().netForAccount(cash) == 205_000);
        check("闭环试算平衡", trialBalanced(trade, "2026-01"));

        // 3) 双口径账龄（应收+应付）：期初 500.00 + 销售 80.00 − 核销 50.00 = 530.00。
        var ar = trade.receivableAgingService().dualAging(operator, LocalDate.of(2026, 3, 10));
        check("应收账龄", ar.totalRemainingMinor() == 53_000
                && ar.overdueAging().missingDueDate() == 0);
        var ap = trade.payableAgingService().overdueAging(operator, LocalDate.of(2026, 3, 10));
        check("应付账龄", ap.totalRemainingMinor() == 36_000
                && ap.missingDueDate() == 0);

        // 3) 毛利（COST 权限未授 → 必须拒绝，fail-closed）。
        boolean denied = false;
        try {
            trade.grossProfitService().report(operator, LocalDate.of(2026, 1, 1),
                    LocalDate.of(2026, 1, 31));
        } catch (com.billing.trade.security.TradeAccessDeniedException expected) {
            denied = true;
        }
        check("毛利 COST 门禁", denied);

        // 4) 下游保护：期初之后已有业务 → 冲销必须被拒绝（fail-closed）。
        boolean downstreamRefused = false;
        try {
            trade.openingBalanceService().reverse(operator, LocalDate.of(2026, 1, 1),
                    "ZIP 探针冲销（应被拒）", "zip-probe-reverse-refused");
        } catch (com.billing.infra.BusinessException expected) {
            downstreamRefused = true;
        }
        check("冲销下游保护", downstreamRefused);
        database.close();

        // 5) 干净账本：冲销 → 归零 → 重新建账（无下游业务的完整冲销证明）。
        Path temp2 = java.nio.file.Files.createTempDirectory("zip-probe-clean-");
        var paths2 = com.billing.app.AppPaths.resolve(temp2.resolve("prog"),
                temp2.resolve("fallback"));
        Database database2 = Database.open(paths2, AppVersion.SCHEMA_VERSION, AppVersion.VERSION);
        TradeServices clean = TradeServices.create(database2);
        long operator2 = clean.operators().insert("OP2", "干净探针操作员", null);
        for (var module : com.billing.trade.security.TradeModule.values()) {
            for (var operation : com.billing.trade.security.TradeOperation.values()) {
                clean.operators().grant(operator2, module, operation, true);
            }
        }
        clean.periods().upsert(new com.billing.trade.domain.BusinessPeriod(0, "2026-01",
                LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 31), "OPEN"));
        long unit2 = clean.masterData().insertUnit(new com.billing.trade.domain.Unit(0, "PCS",
                "个", 0, "ACTIVE"));
        long warehouse2 = clean.masterData().insertWarehouse(new com.billing.trade.domain.Warehouse(
                0, "WH01", "主仓", null, null, null, true, "ACTIVE"));
        long goods2 = clean.masterData().insertGoods(new com.billing.trade.domain.Goods(0, "G-C",
                "干净探针商品", "GOODS", unit2, 0, "ACTIVE", null));
        long sku2 = clean.masterData().insertSku(new com.billing.trade.domain.Sku(0, goods2,
                "SKU-C", "标准", unit2, "ACTIVE"));
        clean.masterData().insertSkuUnit(sku2, unit2, 1, 1, true);
        long cash2 = clean.masterData().insertFundAccount(new com.billing.trade.domain.FundAccount(
                0, "CASH-C", "现金", "CASH", "CNY", true, "ACTIVE", null));
        long equity2 = clean.masterData().insertFundAccount(new com.billing.trade.domain.FundAccount(
                0, "EQ-C", "期初权益", "OTHER", "CNY", false, "ACTIVE", null));
        clean.openingBalanceService().initialize(operator2,
                new com.billing.trade.service.TradeOpeningBalanceService.Request(
                        LocalDate.of(2026, 1, 1),
                        List.of(new com.billing.trade.service.TradeOpeningBalanceService.InventoryOpening(
                                sku2, unit2, warehouse2,
                                com.billing.trade.domain.Quantity.of("10").toScaled(), 100_000)),
                        List.of(), List.of(),
                        List.of(new com.billing.trade.service.TradeOpeningBalanceService.FundOpening(
                                cash2, 200_000)),
                        equity2, "干净探针期初"),
                "zip-probe-clean-opening");
        var reversal = clean.openingBalanceService().reverse(operator2, LocalDate.of(2026, 1, 1),
                "ZIP 探针冲销", "zip-probe-reverse");
        check("冲销归零", reversal.reversedDocumentIds().size() == 1
                && clean.stock().balance(sku2, warehouse2) == 0
                && clean.voucherRepository().accountSignedBalance("3001") == 0
                && clean.fundLedger().netForAccount(cash2) == 0);
        var reinit = clean.openingBalanceService().initialize(operator2,
                new com.billing.trade.service.TradeOpeningBalanceService.Request(
                        LocalDate.of(2026, 1, 1),
                        List.of(new com.billing.trade.service.TradeOpeningBalanceService.InventoryOpening(
                                sku2, unit2, warehouse2,
                                com.billing.trade.domain.Quantity.of("10").toScaled(), 100_000)),
                        List.of(), List.of(),
                        List.of(new com.billing.trade.service.TradeOpeningBalanceService.FundOpening(
                                cash2, 200_000)),
                        equity2, "ZIP 探针重建"),
                "zip-probe-reinit");
        check("重新建账", reinit.inventoryDocumentId() > 0
                && clean.stock().balance(sku2, warehouse2) == 100_000);
        database2.close();
        System.out.println("ZIP_CAPABILITY_PROBE_PASS checks=" + checks);
    }

    private static int checks = 0;

    private static void check(String name, boolean condition) {
        checks++;
        if (!condition) {
            throw new AssertionError("探针失败：" + name);
        }
    }

    private static void check(String name, long actual, long expected) {
        checks++;
        if (actual != expected) {
            throw new AssertionError("探针失败：" + name + " 实际=" + actual + " 期望=" + expected);
        }
    }

    private static boolean trialBalanced(TradeServices trade, String periodKey) {
        long debit = 0;
        long credit = 0;
        for (var balance : trade.voucherRepository().trialBalance(periodKey)) {
            debit += balance.debitMinor();
            credit += balance.creditMinor();
        }
        return debit == credit && debit > 0;
    }
}
