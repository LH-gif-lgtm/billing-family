package com.billing.trade.service;

import com.billing.trade.repository.TradeOrderRepository;
import com.billing.trade.repository.TradePayableRepository;
import com.billing.trade.repository.TradeSettlementRepository;
import com.billing.trade.security.InventoryAction;
import com.billing.trade.security.TradeAccessDeniedException;
import com.billing.trade.security.TradeAuthorizationService;
import com.billing.trade.security.TradeModule;
import com.billing.trade.security.TradeOperation;
import com.billing.security.SecuritySession;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Workbench summaries are independent reads, each governed by the source's existing permission. */
public final class TradeWorkbenchReadService {
    private final TradeAuthorizationService authorization;
    private final SecuritySession sessions;
    private final TradeInventoryAccessService access;
    private final TradeInventoryLedgerService inventory;
    private final TradeOrderRepository orders;
    private final TradeSettlementRepository settlements;
    private final TradePayableRepository payables;

    public TradeWorkbenchReadService(TradeAuthorizationService authorization, SecuritySession sessions,
                                     TradeInventoryAccessService access, TradeInventoryLedgerService inventory,
                                     TradeOrderRepository orders, TradeSettlementRepository settlements,
                                     TradePayableRepository payables) {
        this.authorization = authorization;
        this.sessions = sessions;
        this.access = access;
        this.inventory = inventory;
        this.orders = orders;
        this.settlements = settlements;
        this.payables = payables;
    }

    public boolean canBrowse(long operatorId, TradeModule module) {
        try {
            authorization.requireBound(sessions, operatorId, module, TradeOperation.BROWSE);
            return true;
        } catch (TradeAccessDeniedException denied) {
            return false;
        }
    }

    public Summary summary(long operatorId) {
        return access.readStable(operatorId, () -> {
            boolean purchase = canBrowse(operatorId, TradeModule.PURCHASE);
            boolean sales = canBrowse(operatorId, TradeModule.SALES);
            boolean finance = canBrowse(operatorId, TradeModule.RECEIVABLE_PAYABLE);
            List<TradeOrderRepository.Order> recent = new ArrayList<>();
            if (purchase) recent.addAll(recent("PURCHASE"));
            if (sales) recent.addAll(recent("SALES"));
            List<TradeOrderRepository.Order> rows = recent.stream()
                    .sorted(Comparator.comparingLong(TradeOrderRepository.Order::id).reversed())
                    .limit(200).toList();
            Long quantity = null;
            if (access.can(operatorId, InventoryAction.OVERVIEW)
                    && !access.visibleWarehouseIds(operatorId, InventoryAction.OVERVIEW).isEmpty()) {
                quantity = inventory.totalQuantity(operatorId);
            }
            return new Summary(rows,
                    purchase ? rows.stream().filter(o -> "PURCHASE".equals(o.orderType())).count() : null,
                    sales ? rows.stream().filter(o -> "SALES".equals(o.orderType())).count() : null,
                    quantity, finance ? settlements.sumOpenReceivableBalance() : null,
                    finance ? payables.sumOpenPayableBalance() : null);
        });
    }

    private List<TradeOrderRepository.Order> recent(String type) {
        return orders.search(type, null, null, null, null, null, null, null, 0, 200);
    }

    public record Summary(List<TradeOrderRepository.Order> recentOrders, Long purchases, Long sales,
                          Long quantity, Long receivable, Long payable) {}
}
