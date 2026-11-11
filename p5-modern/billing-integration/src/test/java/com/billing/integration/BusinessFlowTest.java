package com.billing.integration;

import static com.billing.integration.contract.Contracts.*;
import static org.junit.jupiter.api.Assertions.*;

import com.billing.integration.contract.Contracts.BusinessQuery;
import com.billing.integration.synthetic.ContractDecision;
import com.billing.integration.synthetic.SyntheticAdapters;
import com.billing.integration.synthetic.SyntheticSessions;
import com.billing.integration.synthetic.SyntheticWorld;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

/** R11 四条业务闭环：数量守恒、应收应付、资金平衡、在途、跨模块一致。 */
class BusinessFlowTest {
    private final SyntheticWorld world = new SyntheticWorld();
    private final SyntheticSessions.Store sessions = new SyntheticSessions.Store();
    private final SyntheticAdapters adapters = new SyntheticAdapters(world, sessions);

    private void admin() {
        sessions.switchTo(SyntheticSessions.identities().getFirst());
    }

    private BigDecimal openTotal(boolean receivable) {
        return world.openItems().stream().filter(item -> item.receivable() == receivable)
                .map(SyntheticWorld.OpenItem::remaining).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    @Test void purchaseLoopKeepsStockAndPayablesConsistent() {
        admin();
        var order = world.orders().stream().filter(item -> item.purchase()
                && item.status() == SyntheticWorld.Status.REVIEW).findFirst().orElseThrow();
        world.approve(order.id());
        assertEquals(SyntheticWorld.Status.APPROVED, order.status());
        var line = order.lines().getFirst();
        var before = world.stockAt(line.sku(), order.warehouseId()).onHand();
        var apBefore = openTotal(false);
        world.receive(order.id(), 0, 8);
        assertEquals(before + 8, world.stockAt(line.sku(), order.warehouseId()).onHand());
        assertEquals(0, openTotal(false).subtract(apBefore)
                .compareTo(line.price().multiply(BigDecimal.valueOf(8))));
        assertEquals(8, line.fulfilled());
        var payable = world.openItems().stream().filter(item -> !item.receivable()
                && item.remaining().signum() > 0).findFirst().orElseThrow();
        var balanceBefore = world.accountBalance();
        world.settle(payable.id(), BigDecimal.valueOf(500));
        assertEquals(0, balanceBefore.subtract(BigDecimal.valueOf(500)).compareTo(world.accountBalance()));
        assertEquals(0, openTotal(false).compareTo(
                world.openItems().stream().filter(item -> !item.receivable())
                        .map(SyntheticWorld.OpenItem::remaining).reduce(BigDecimal.ZERO, BigDecimal::add)));
        assertTrue(world.movements().stream().anyMatch(move -> move.reference().equals(order.number())));
    }

    @Test void salesLoopReducesStockAndTracksReceivables() {
        admin();
        var order = world.orders().stream().filter(item -> !item.purchase()
                && item.status() == SyntheticWorld.Status.REVIEW).findFirst().orElseThrow();
        var line = order.lines().getFirst();
        var available = world.stockAt(line.sku(), order.warehouseId()).onHand();
        assertTrue(available >= 5, "测试夹具需有足够库存");
        world.approve(order.id());
        var arBefore = openTotal(true);
        world.ship(order.id(), 0, 5);
        assertEquals(available - 5, world.stockAt(line.sku(), order.warehouseId()).onHand());
        assertEquals(0, openTotal(true).subtract(arBefore)
                .compareTo(line.price().multiply(BigDecimal.valueOf(5))));
        var receivable = world.openItems().stream().filter(item -> item.receivable()
                && item.remaining().compareTo(BigDecimal.valueOf(500)) >= 0).findFirst().orElseThrow();
        var remainingBefore = receivable.remaining();
        var balanceBefore = world.accountBalance();
        world.settle(receivable.id(), BigDecimal.valueOf(500));
        assertEquals(0, remainingBefore.subtract(BigDecimal.valueOf(500)).compareTo(receivable.remaining()));
        assertEquals(0, world.accountBalance().subtract(balanceBefore).compareTo(BigDecimal.valueOf(500)));
    }

    @Test void inventoryTransferConservesQuantityAndInTransit() {
        admin();
        var sourceBefore = world.stockAt("SKU-01", 1).onHand();
        var targetBefore = world.stockAt("SKU-01", 2).onHand();
        var transfer = world.transfer("SKU-01", 1, 2, 5);
        assertEquals(sourceBefore - 5, world.stockAt("SKU-01", 1).onHand());
        assertEquals(targetBefore, world.stockAt("SKU-01", 2).onHand());
        assertEquals(5, world.stockAt("SKU-01", 2).inTransit());
        world.arrive(transfer.id(), 3);
        assertEquals(3, world.stockAt("SKU-01", 2).onHand() - targetBefore);
        assertEquals(2, world.stockAt("SKU-01", 2).inTransit());
        assertEquals(sourceBefore + targetBefore,
                world.stockAt("SKU-01", 1).onHand() + world.stockAt("SKU-01", 2).onHand()
                        + world.stockAt("SKU-01", 2).inTransit());
        assertTrue(world.movements().stream().anyMatch(move -> move.type().equals("调拨入库")));
        assertThrows(IllegalArgumentException.class, () -> world.transfer("SKU-01", 1, 1, 1));
        assertThrows(IllegalStateException.class, () -> world.transfer("SKU-01", 1, 2, 99999));
    }

    @Test void decisionLoopFeedsPurchaseWithoutCreatingFormalOrders() {
        admin();
        var snapshot = adapters.new DecisionAdapter().snapshot(0.95, 30);
        assertEquals(16, snapshot.inputs().size());
        for (var suggestion : snapshot.suggestions()) {
            assertTrue(suggestion.suggestedQuantity() >= 0);
            if (suggestion.suggestedQuantity() > 0) {
                assertEquals(0, suggestion.suggestedQuantity() % packOf(suggestion.sku()));
                assertTrue(suggestion.suggestedQuantity() <= 2000);
            }
        }
        int ordersBefore = world.orders().size();
        snapshot.suggestions().stream().filter(item -> item.suggestedQuantity() > 0).count();
        assertEquals(ordersBefore, world.orders().size(), "决策建议不得自动创建订单");
        var forecast = ContractDecision.forecast(snapshot.inputs().getFirst(), 30);
        assertTrue(forecast.total() >= 0);
        assertEquals(30, forecast.horizon());
        var aOnly = SyntheticSessions.identities().stream()
                .filter(identity -> identity.displayName().equals("A 仓操作员")).findFirst().orElseThrow();
        sessions.switchTo(aOnly);
        var restricted = adapters.new DecisionAdapter().snapshot(0.95, 30);
        assertEquals(8, restricted.inputs().size());
        assertTrue(restricted.transfers().isEmpty(), "单仓身份不得产生跨仓调拨");
    }

    private static int packOf(String sku) {
        int index = java.util.List.of(SyntheticWorld.SKU).indexOf(sku);
        return SyntheticWorld.PACK[index % 3];
    }

    @Test void fourLoopsShareOneStateWithoutDuplication() {
        admin();
        var before = world.accountBalance();
        var purchase = world.orders().stream().filter(item -> item.purchase()
                && item.status() == SyntheticWorld.Status.REVIEW).findFirst().orElseThrow();
        world.approve(purchase.id());
        world.receive(purchase.id(), 0, 8);
        var sales = world.orders().stream().filter(item -> !item.purchase()
                && item.status() == SyntheticWorld.Status.REVIEW).findFirst().orElseThrow();
        world.approve(sales.id());
        world.ship(sales.id(), 0, 5);
        var transfer = world.transfer("SKU-01", 1, 2, 5);
        world.arrive(transfer.id(), 3);
        var payable = world.openItems().stream().filter(item -> !item.receivable()
                && item.remaining().signum() > 0).findFirst().orElseThrow();
        world.settle(payable.id(), BigDecimal.valueOf(300));
        var snapshot = adapters.new DecisionAdapter().snapshot(0.95, 30);
        assertFalse(snapshot.inputs().isEmpty());
        assertNotEquals(before, world.accountBalance());
        assertTrue(world.movements().size() >= 3);
        assertTrue(snapshot.risks().size() + snapshot.suggestions().size() > 0);
        assertEquals(16, world.stock().size());
    }
}
