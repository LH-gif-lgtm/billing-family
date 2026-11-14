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

        // 2) 双口径账龄（应收+应付）。
        var ar = trade.receivableAgingService().dualAging(operator, LocalDate.of(2026, 3, 10));
        check("应收账龄", ar.totalRemainingMinor() == 50_000
                && ar.overdueAging().missingDueDate() == 0);
        var ap = trade.payableAgingService().overdueAging(operator, LocalDate.of(2026, 3, 10));
        check("应付账龄", ap.totalRemainingMinor() == 30_000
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

        // 4) 冲销 → 归零 → 重新建账。
        var reversal = trade.openingBalanceService().reverse(operator, LocalDate.of(2026, 1, 1),
                "ZIP 探针冲销", "zip-probe-reverse");
        check("冲销单据", reversal.reversedDocumentIds().size() == 3
                && trade.stock().balance(sku, warehouse) == 0
                && trade.voucherRepository().accountSignedBalance("3001") == 0);
        var reinit = trade.openingBalanceService().initialize(operator,
                new com.billing.trade.service.TradeOpeningBalanceService.Request(
                        LocalDate.of(2026, 1, 1),
                        List.of(new com.billing.trade.service.TradeOpeningBalanceService.InventoryOpening(
                                sku, unit, warehouse,
                                com.billing.trade.domain.Quantity.of("10").toScaled(), 100_000)),
                        List.of(), List.of(),
                        List.of(new com.billing.trade.service.TradeOpeningBalanceService.FundOpening(
                                cash, 200_000)),
                        equity, "ZIP 探针重建"),
                "zip-probe-reinit");
        check("重新建账", reinit.inventoryDocumentId() != result.inventoryDocumentId()
                && trade.stock().balance(sku, warehouse) == 100_000);
        database.close();
        System.out.println("ZIP_CAPABILITY_PROBE_PASS checks=" + checks);
    }

    private static int checks = 0;

    private static void check(String name, boolean condition) {
        checks++;
        if (!condition) {
            throw new AssertionError("探针失败：" + name);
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
