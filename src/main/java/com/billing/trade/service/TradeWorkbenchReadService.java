package com.billing.trade.service;

import com.billing.trade.repository.TradeOrderRepository;
import com.billing.trade.repository.TradeFundLedgerRepository;
import com.billing.trade.repository.TradeMasterDataRepository;
import com.billing.trade.repository.TradeVoucherRepository;
import com.billing.trade.repository.TradePayableRepository;
import com.billing.trade.repository.TradeSettlementRepository;
import com.billing.trade.security.InventoryAction;
import com.billing.trade.security.TradeAccessDeniedException;
import com.billing.trade.security.TradeAuthorizationService;
import com.billing.trade.security.TradeModule;
import com.billing.trade.security.TradeOperation;
import com.billing.security.SecuritySession;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Workbench summaries are independent reads, each governed by the source's existing permission. */
public final class TradeWorkbenchReadService {
    private final TradeAuthorizationService authorization;
    private final SecuritySession sessions;
    private final TradeInventoryAccessService access;
    private final TradeInventoryLedgerService inventory;
    private final TradeOrderService orders;
    private final TradeSettlementRepository settlements;
    private final TradePayableRepository payables;
    private final TradeReadAccess reads;
    private final TradeMasterDataRepository master;
    private final TradeFundLedgerRepository funds;
    private final TradeVoucherRepository vouchers;

    public TradeWorkbenchReadService(TradeAuthorizationService authorization, SecuritySession sessions,
                                     TradeInventoryAccessService access, TradeInventoryLedgerService inventory,
                                     TradeOrderService orders, TradeSettlementRepository settlements,
                                     TradePayableRepository payables, TradeReadAccess reads,
                                     TradeMasterDataRepository master, TradeFundLedgerRepository funds,
                                     TradeVoucherRepository vouchers) {
        this.authorization = authorization;
        this.sessions = sessions;
        this.access = access;
        this.inventory = inventory;
        this.orders = orders;
        this.settlements = settlements;
        this.payables = payables;
        this.reads = reads;
        this.master = master;
        this.funds = funds;
        this.vouchers = vouchers;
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

    public List<com.billing.trade.domain.FundAccount> fundAccounts() {
        return read(TradeModule.FUND, master::fundAccounts);
    }

    public long fundNet(Long accountId) {
        return read(TradeModule.FUND, () -> accountId == null ? funds.netAll()
                : funds.netForAccount(accountId));
    }

    public List<TradeFundLedgerRepository.FundEntry> fundEntries(Long accountId, String type,
                                                                 LocalDate from, LocalDate to,
                                                                 int offset, int limit) {
        return read(TradeModule.FUND, () -> funds.listEntries(accountId, type, from, to, offset, limit));
    }

    public long currentOperatorId() {
        return reads.operatorId();
    }

    public boolean canBrowse(TradeModule module) {
        return canBrowse(reads.operatorId(), module);
    }

    public List<TradePayableRepository.Payable> recentPayables(int limit) {
        return read(TradeModule.RECEIVABLE_PAYABLE, () -> payables.listAll(limit));
    }

    public TradeSettlementRepository.ReceivableTotals receivableTotals() {
        return read(TradeModule.RECEIVABLE_PAYABLE, settlements::receivableTotals);
    }

    public TradePayableRepository.PayableTotals payableTotals() {
        return read(TradeModule.RECEIVABLE_PAYABLE, payables::payableTotals);
    }

    public long unallocatedReceipts() {
        return read(TradeModule.RECEIVABLE_PAYABLE, settlements::sumUnallocatedReceipts);
    }

    public long unallocatedPayments() {
        return read(TradeModule.RECEIVABLE_PAYABLE, payables::sumUnallocatedDisbursements);
    }

    public List<TradeVoucherRepository.Voucher> postedVouchers(int limit) {
        return read(TradeModule.REPORT_FINANCE, () -> vouchers.findByStatus("POSTED", limit));
    }

    public List<TradeVoucherRepository.VoucherLine> postedVoucherLines(long voucherId) {
        return read(TradeModule.REPORT_FINANCE, () -> {
            var voucher = vouchers.findById(voucherId)
                    .filter(v -> "POSTED".equals(v.status()))
                    .orElseThrow(() -> new TradeAccessDeniedException("该凭证不可见。"));
            return List.copyOf(vouchers.lines(voucher.id()));
        });
    }

    private <T> T read(TradeModule module, java.util.function.Supplier<T> query) {
        return reads.read(reads.operatorId(), module, query);
    }

    public record Summary(List<TradeOrderRepository.Order> recentOrders, Long purchases, Long sales,
                          Long quantity, Long receivable, Long payable) {}
}
