package com.billing.trade;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.billing.app.AppServices;
import com.billing.app.AppVersion;
import com.billing.app.TradeServices;
import com.billing.db.Database;
import com.billing.security.AccessContext;
import com.billing.support.TempDb;
import com.billing.trade.domain.BusinessPeriod;
import com.billing.trade.repository.TradeInventoryLedgerRepository.Filter;
import com.billing.trade.repository.TradeInventoryLedgerRepository.OverviewPage;
import com.billing.trade.repository.TradeInventoryPermissionRepository;
import com.billing.trade.security.InventoryAction;
import java.lang.management.ManagementFactory;
import java.nio.file.Path;
import java.sql.PreparedStatement;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.scene.Scene;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * 1k/5k/10k SKU inventory ledger baseline. Measures the read model, service scoping,
 * SKU card, movement page, stocktake creation, transfer search, and a real JavaFX
 * table first-open/scroll pass. Tagged perf and excluded from the normal regression.
 */
@Tag("perf")
class InventoryPerformanceTest {

    @TempDir Path temp;

    @Test void inventoryScales() throws Exception {
        measure(1_000);
        measure(5_000);
        measure(10_000);
    }

    private void measure(int count) throws Exception {
        Path dir = temp.resolve("inventory-" + count);
        java.nio.file.Files.createDirectories(dir);
        try (Database database = TempDb.freshDatabase(dir)) {
            AppServices family = AppServices.create(database, TempDb.paths(dir), AppVersion.VERSION);
            var auth = family.authenticationService();
            long identity = auth.identities().get(0).id();
            char[] secret = UUID.randomUUID().toString().toCharArray();
            auth.initializeCredential(identity, "PASSWORD", secret);
            AccessContext session = auth.authenticate(identity, secret);
            java.util.Arrays.fill(secret, '\0');
            family.securitySession().switchTo(session);
            TradeServices trade = TradeServices.create(database, family);
            trade.periods().upsert(new BusinessPeriod(0, "2026-11",
                    LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30), "OPEN"));
            long operator = trade.operators().insert("PERF-INV", "库存性能", identity);
            for (var module : com.billing.trade.security.TradeModule.values()) {
                for (var operation : com.billing.trade.security.TradeOperation.values()) {
                    trade.operators().grant(operator, module, operation, true);
                }
            }
            seed(trade, database, count);
            grant(trade, database, operator);
            threadSleep();

            long heapBefore = ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed();
            var inventoryRepository = new com.billing.trade.repository.TradeInventoryLedgerRepository();
            long repoFirst = time(() -> trade.stock().read(connection ->
                    inventoryRepository.overviewPage(connection, Filter.empty(), 0, 20)));
            long repoMiddle = time(() -> trade.stock().read(connection ->
                    inventoryRepository.overviewPage(connection, Filter.empty(),
                            count / 2, 20)));
            long repoLast = time(() -> trade.stock().read(connection ->
                    inventoryRepository.overviewPage(connection, Filter.empty(),
                            Math.max(0, count * 3 - 20), 20)));
            long serviceFirst = time(() -> trade.inventoryLedgerService()
                    .overview(operator, Filter.empty(), 0, 20));
            long keyword = time(() -> trade.inventoryLedgerService().overview(operator,
                    new Filter("SKU-00042", null, null, null, null, null, null, null, true),
                    0, 20));
            long category = time(() -> trade.inventoryLedgerService().overview(operator,
                    new Filter(null, null, "C1", null, null, null, null, null, true), 0, 20));
            long warehouse = time(() -> trade.inventoryLedgerService().overview(operator,
                    new Filter(null, 100L, null, null, null, null, null, null, true), 0, 20));
            long combined = time(() -> trade.inventoryLedgerService().overview(operator,
                    new Filter("SKU", 100L, "C1", "IN_STOCK", 100_000L, 900_000L,
                            100_000L, 9_000_000L, true), 0, 50));
            long card = time(() -> trade.inventoryLedgerService().card(operator, 1));
            long ledger = time(() -> trade.inventoryLedgerService().ledger(operator, 1, 100,
                    null, null, null, null, null, 0, 20));
            long transfer = time(() -> trade.inventoryOperationService().search(operator,
                    com.billing.trade.domain.TradeDocumentType.TRANSFER, null, true, 0, 20));
            long stocktake = time(() -> {
                String key = "PERF-ST-" + UUID.randomUUID();
                return trade.inventoryOperationService().createStocktake(operator, 100,
                        LocalDate.now(), List.of(new com.billing.trade.service.TradeStocktakeService.Count(
                                1, 1, com.billing.trade.domain.Quantity.of("2"), "性能盘点")), key);
            });
            long heapAfter = ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed();
            long fx = fxMeasure(trade, operator);
            OverviewPage page = trade.inventoryLedgerService().overview(operator,
                    Filter.empty(), 0, 20);
            assertEquals(20, page.rows().size());
            assertTrue(repoFirst < 3_000, "总览首页超过 3s：" + repoFirst);
            assertTrue(repoLast < 3_000, "总览末页超过 3s：" + repoLast);
            assertTrue(serviceFirst < 3_000, "Service 首页超过 3s：" + serviceFirst);
            assertTrue(combined < 3_000, "组合查询超过 3s：" + combined);
            assertTrue(fx < 8_000, "JavaFX 首开/滚动超过 8s：" + fx);
            System.out.printf("PERF_INV skus=%d repoFirstMs=%d repoMiddleMs=%d repoLastMs=%d "
                            + "serviceFirstMs=%d keywordMs=%d categoryMs=%d warehouseMs=%d "
                            + "combinedMs=%d cardMs=%d ledgerMs=%d transferMs=%d stocktakeMs=%d "
                            + "fxMs=%d heapDeltaBytes=%d%n",
                    count, repoFirst, repoMiddle, repoLast, serviceFirst, keyword, category,
                    warehouse, combined, card, ledger, transfer, stocktake, fx,
                    heapAfter - heapBefore);
        }
    }

    private static long time(ThrowingSupplier action) throws Exception {
        long start = System.nanoTime();
        action.get();
        return (System.nanoTime() - start) / 1_000_000;
    }

    @FunctionalInterface private interface ThrowingSupplier { Object get() throws Exception; }

    private static void seed(TradeServices trade, Database database, int count) throws Exception {
        database.transactions().inTransaction(() -> {
            try (PreparedStatement unit = database.connections().writeConnection().prepareStatement(
                    "INSERT INTO biz_unit(id,code,name,decimal_places,status,created_at,updated_at) VALUES(1,'PCS','件',0,'ACTIVE','2026-11-01 00:00:00','2026-11-01 00:00:00')");
                 PreparedStatement wh = database.connections().writeConnection().prepareStatement(
                    "INSERT INTO biz_warehouse(id,code,name,is_default,status,created_at,updated_at) VALUES(?,?,?,0,'ACTIVE','2026-11-01 00:00:00','2026-11-01 00:00:00')");
                 PreparedStatement cat = database.connections().writeConnection().prepareStatement(
                    "INSERT INTO biz_goods_category(id,code,name,status,created_at,updated_at) VALUES(?,?,?,'ACTIVE','2026-11-01 00:00:00','2026-11-01 00:00:00')");
                 PreparedStatement goods = database.connections().writeConnection().prepareStatement(
                    "INSERT INTO biz_goods(id,code,name,goods_type,base_unit_id,tax_rate_bp,status,category_id,created_at,updated_at) VALUES(?,?,?,'GOODS',1,0,'ACTIVE',?, '2026-11-01 00:00:00','2026-11-01 00:00:00')");
                 PreparedStatement sku = database.connections().writeConnection().prepareStatement(
                    "INSERT INTO biz_sku(id,goods_id,sku_code,spec,base_unit_id,status,created_at,updated_at) VALUES(?,?,?,?,1,'ACTIVE','2026-11-01 00:00:00','2026-11-01 00:00:00')");
                 PreparedStatement balance = database.connections().writeConnection().prepareStatement(
                    "INSERT INTO biz_stock_balance(sku_id,warehouse_id,quantity_scaled,updated_at) VALUES(?,?,?,'2026-11-01 00:00:00')");
                 PreparedStatement pool = database.connections().writeConnection().prepareStatement(
                    "INSERT INTO biz_cost_pool(sku_id,warehouse_id,quantity_scaled,amount_minor,algorithm,algorithm_version,updated_at) VALUES(?,?,?,?,'MOVING_AVERAGE',1,'2026-11-01 00:00:00')")) {
                unit.executeUpdate();
                wh.setLong(1, 100); wh.setString(2, "PERF-A"); wh.setString(3, "性能主仓"); wh.executeUpdate();
                wh.setLong(1, 101); wh.setString(2, "PERF-B"); wh.setString(3, "性能分仓"); wh.executeUpdate();
                wh.setLong(1, 102); wh.setString(2, "PERF-C"); wh.setString(3, "性能三仓"); wh.executeUpdate();
                for (int c = 1; c <= 2; c++) {
                    cat.setLong(1, c); cat.setString(2, "C" + c); cat.setString(3, "分类" + c);
                    cat.executeUpdate();
                }
                for (int i = 1; i <= count; i++) {
                    goods.setLong(1, i);
                    goods.setString(2, String.format("G-%05d", i));
                    goods.setString(3, "性能商品" + i);
                    goods.setInt(4, i % 2 + 1);
                    goods.executeUpdate();
                    sku.setLong(1, i);
                    sku.setLong(2, i);
                    sku.setString(3, String.format("SKU-%05d", i));
                    sku.setString(4, "规格" + i);
                    sku.executeUpdate();
                    for (long warehouse : new long[]{100, 101, 102}) {
                        long quantity = ((i + (int) warehouse) % 100) * 10_000L;
                        balance.setLong(1, i); balance.setLong(2, warehouse);
                        balance.setLong(3, quantity); balance.executeUpdate();
                        pool.setLong(1, i); pool.setLong(2, warehouse);
                        pool.setLong(3, quantity); pool.setLong(4, quantity * 5 / 10_000);
                        pool.executeUpdate();
                    }
                }
            } catch (java.sql.SQLException e) {
                throw new IllegalStateException(e);
            }
            return null;
        });
        seedLedger(database);
    }

    private static void seedLedger(Database database) throws Exception {
        database.transactions().inTransaction(() -> {
            try (PreparedStatement event = database.connections().writeConnection().prepareStatement(
                    "INSERT INTO biz_business_event(event_id,event_type,aggregate_type,actor,occurred_at,status) VALUES(?,'perf','PERF','perf','2026-11-01 00:00:00','COMMITTED')");
                 PreparedStatement doc = database.connections().writeConnection().prepareStatement(
                    "INSERT INTO biz_document(id,document_no,document_type,document_subtype,status,document_date,operator_id,warehouse_id,total_amount_minor,total_quantity_scaled,created_at,updated_at) VALUES(?,?, 'PURCHASE','PURCHASE_RECEIPT','DRAFT','2026-11-01',1,100,0,10000,'2026-11-01 00:00:00','2026-11-01 00:00:00')");
                 PreparedStatement line = database.connections().writeConnection().prepareStatement(
                    "INSERT INTO biz_document_line(id,document_id,line_no,sku_id,unit_id,conversion_numerator,conversion_denominator,quantity_scaled,unit_price_scaled,amount_minor,created_at) VALUES(?,?,1,1,1,1,1,10000,0,0,'2026-11-01 00:00:00')");
                 PreparedStatement ledger = database.connections().writeConnection().prepareStatement(
                    "INSERT INTO biz_stock_ledger(document_id,document_line_id,sku_id,warehouse_id,direction,quantity_scaled,unit_cost_scaled,amount_minor,business_event_id,created_at) VALUES(?,?,1,100,'IN',10000,0,0,?,'2026-11-01 00:00:00')")) {
                for (int i = 0; i < 100; i++) {
                    String eventId = UUID.randomUUID().toString();
                    event.setString(1, eventId); event.executeUpdate();
                    long documentId = 10_000 + i;
                    long lineId = 20_000 + i;
                    doc.setLong(1, documentId); doc.setString(2, "PERF-DOC-" + i); doc.executeUpdate();
                    line.setLong(1, lineId); line.setLong(2, documentId); line.executeUpdate();
                    ledger.setLong(1, documentId); ledger.setLong(2, lineId);
                    ledger.setString(3, eventId); ledger.executeUpdate();
                }
            } catch (java.sql.SQLException e) {
                throw new IllegalStateException(e);
            }
            return null;
        });
    }

    private static void grant(TradeServices trade, Database database, long operator) {
        var permissions = new TradeInventoryPermissionRepository(database.connections());
        for (var action : InventoryAction.values()) {
            permissions.setAction(operator, action, true);
            for (long warehouse : new long[]{100, 101, 102}) {
                permissions.setWarehouse(operator, warehouse, action, true);
            }
        }
    }

    private static boolean fxStarted;

    private static long fxMeasure(TradeServices trade, long operator) throws Exception {
        AtomicReference<Long> result = new AtomicReference<>();
        CountDownLatch latch = new CountDownLatch(1);
        Runnable task = () -> {
            try {
                OverviewPage page = trade.inventoryLedgerService().overview(operator,
                        Filter.empty(), 0, 100);
                TableView<com.billing.trade.repository.TradeInventoryLedgerRepository.OverviewRow> table =
                        new TableView<>(FXCollections.observableArrayList(page.rows()));
                for (String title : new String[]{"SKU", "商品", "仓库", "账面", "可用", "状态"}) {
                    TableColumn<com.billing.trade.repository.TradeInventoryLedgerRepository.OverviewRow, String> column =
                            new TableColumn<>(title);
                    column.setCellValueFactory(data -> new javafx.beans.property.ReadOnlyStringWrapper(
                            switch (title) {
                                case "SKU" -> data.getValue().skuCode();
                                case "商品" -> data.getValue().goodsName();
                                case "仓库" -> data.getValue().warehouseCode();
                                case "账面" -> Long.toString(data.getValue().onHandScaled());
                                case "可用" -> Long.toString(data.getValue().availableScaled());
                                default -> data.getValue().status();
                            }));
                    table.getColumns().add(column);
                }
                Stage stage = new Stage();
                stage.setScene(new Scene(new StackPane(table), 1280, 720));
                long start = System.nanoTime();
                stage.show();
                table.applyCss();
                table.layout();
                table.scrollTo(table.getItems().size() - 1);
                table.layout();
                long elapsed = (System.nanoTime() - start) / 1_000_000;
                stage.hide();
                result.set(elapsed);
            } finally {
                latch.countDown();
            }
        };
        try {
            Platform.startup(task);
            fxStarted = true;
            Platform.setImplicitExit(false);
        } catch (IllegalStateException alreadyStarted) {
            Platform.runLater(task);
        }
        if (!latch.await(20, TimeUnit.SECONDS)) {
            throw new IllegalStateException("JavaFX 性能测量超时");
        }
        return result.get();
    }

    private static void threadSleep() throws InterruptedException {
        Thread.sleep(100);
    }
}
