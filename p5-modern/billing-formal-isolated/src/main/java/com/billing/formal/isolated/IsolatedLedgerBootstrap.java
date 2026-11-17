package com.billing.formal.isolated;

import com.billing.app.AppServices;
import com.billing.app.AppContext;
import com.billing.app.AppConfig;
import com.billing.app.AppPaths;
import com.billing.app.AppVersion;
import com.billing.app.TradeServices;
import com.billing.db.Database;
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
import com.billing.trade.security.TradeOperator;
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

/**
 * 开发/测试专用隔离账套：临时 SQLite + 正式服务 + 期初/订单。
 * 只接受显式目录，绝不打开默认 %LOCALAPPDATA%\Billing。
 */
public final class IsolatedLedgerBootstrap implements AutoCloseable {
    private static final LocalDate OPENING = LocalDate.of(2026, 1, 1);

    private final Database database;
    private final AppServices family;
    private final TradeServices trade;
    private final long operator;
    private final long sku;
    private final long unit;
    private final long warehouse;
    private final long customer;

    private IsolatedLedgerBootstrap(Database database, AppServices family, TradeServices trade,
                                    long operator, long sku, long unit, long warehouse,
                                    long customer) {
        this.database = database;
        this.family = family;
        this.trade = trade;
        this.operator = operator;
        this.sku = sku;
        this.unit = unit;
        this.warehouse = warehouse;
        this.customer = customer;
    }

    /** 在调用方指定目录下创建/打开隔离账套（应为 build/** 或临时目录）。 */
    public static IsolatedLedgerBootstrap open(Path home) {
        var paths = AppPaths.resolve(home.resolve("prog"), home.resolve("fallback"));
        var database = Database.open(paths, AppVersion.SCHEMA_VERSION, AppVersion.VERSION);
        var family = AppServices.create(database, paths, AppVersion.VERSION);
        AppContext.install(AppContext.normal(paths, AppConfig.empty(), null, database, family));
        var auth = family.authenticationService();
        var firstIdentity = auth.identities().getFirst();
        long identity = firstIdentity.id();
        char[] secret = UUID.randomUUID().toString().toCharArray();
        try {
            try {
                auth.initializeCredential(identity, "PASSWORD", secret);
            } catch (com.billing.infra.BusinessException alreadyInitialized) {
                // 开发沙箱重开同一隔离账套：清除旧凭据并重新初始化（仅隔离 SQLite；
                // 不涉及真实账本；随机口令不落盘、不出进程）。
                family.familySecurity().deleteCredential(identity);
                family.familySecurity().updateIdentity(identity, firstIdentity.role(),
                        firstIdentity.status(), true, java.time.LocalDateTime.now());
                auth.initializeCredential(identity, "PASSWORD", secret);
            }
            family.securitySession().switchTo(auth.authenticate(identity, secret));
        } finally {
            Arrays.fill(secret, '\0');
        }
        var trade = TradeServices.create(database, family);
        // 重开同一隔离账套时复用既有操作员（幂等），不重复插入。
        long operator = trade.operators().findByCode("OP1").map(TradeOperator::id)
                .orElseGet(() -> trade.operators().insert("OP1", "隔离适配操作员", identity));
        for (var module : TradeModule.values()) {
            for (var operation : TradeOperation.values()) {
                trade.operators().grant(operator, module, operation, true);
            }
        }
        // 幂等：已是既有沙箱（主数据存在）则跳过种子，仅复用既有 ID —— 支持关闭重启验收。
        boolean seeded = !trade.masterData().listUnits().isEmpty();
        long unit;
        long warehouse;
        long sku;
        long customer;
        if (seeded) {
            unit = trade.masterData().listUnits().stream().filter(u -> "PCS".equals(u.code()))
                    .findFirst().orElseThrow().id();
            warehouse = trade.masterData().listWarehouses().stream()
                    .filter(w -> "WH01".equals(w.code())).findFirst().orElseThrow().id();
            sku = trade.masterData().listSkus().stream().filter(s -> "SKU001".equals(s.skuCode()))
                    .findFirst().orElseThrow().id();
            customer = trade.masterData().listParties().stream()
                    .filter(p -> "CUS001".equals(p.code())).findFirst().orElseThrow().id();
        } else {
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
            long supplier = trade.masterData().insertParty(new Party(0, "SUP001", "供应商乙", null,
                    null, null, null, "ACTIVE"));
            trade.masterData().addPartyRole(supplier, "SUPPLIER");
            long cash = trade.masterData().insertFundAccount(new FundAccount(0, "CASH01", "现金",
                    "CASH", "CNY", true, "ACTIVE", null));
            long equity = trade.masterData().insertFundAccount(new FundAccount(0, "OPEN-EQ",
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
            trade.orderService().create(operator, new TradeOrderService.Create(false, customer,
                    warehouse, OPENING, List.of(new TradeDocumentCommands.Line(sku, unit, 1, 1,
                            Quantity.of("2"), UnitPrice.of("150"), 0, "销售订单行", null))),
                    UUID.randomUUID().toString());
            trade.orderService().create(operator, new TradeOrderService.Create(true, supplier,
                    warehouse, OPENING, List.of(new TradeDocumentCommands.Line(sku, unit, 1, 1,
                            Quantity.of("3"), UnitPrice.of("40"), 0, "采购订单行", null))),
                    UUID.randomUUID().toString());
        }
        return new IsolatedLedgerBootstrap(database, family, trade, operator, sku, unit, warehouse,
                customer);
    }

    public FormalIsolatedReportAdapter adapter() {
        return new FormalIsolatedReportAdapter(trade, operator, family.securitySession());
    }

    public TradeServices trade() {
        return trade;
    }

    public AppServices family() {
        return family;
    }

    /** 测试/验收用：底层数据库连接（只读用途如权限核查）。 */
    public Database database() {
        return database;
    }

    public long operatorId() {
        return operator;
    }

    /** 测试/验收用：再创建一张真实销售订单，观察数据集刷新。 */
    public long createSaleOrder() {
        return trade.orderService().create(operator, new TradeOrderService.Create(false,
                customer, warehouse, OPENING, List.of(new TradeDocumentCommands.Line(sku, unit, 1, 1,
                Quantity.of("1"), UnitPrice.of("88"), 0, "刷新验证订单", null))),
                UUID.randomUUID().toString());
    }

    @Override public void close() {
        database.close();
    }
}
