package com.billing.trade.service;

import com.billing.db.TxManager;
import com.billing.infra.BusinessException;
import com.billing.security.AccessContext;
import com.billing.security.SecuritySession;
import com.billing.trade.repository.TradeCostRepository;
import com.billing.trade.repository.TradeVoucherRepository;
import com.billing.trade.security.InventoryAction;
import com.billing.trade.security.TradeAccessDeniedException;
import com.billing.trade.security.TradeAuthorizationService;
import com.billing.trade.security.TradeModule;
import com.billing.trade.security.TradeOperation;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * P3-E 通用财务报表（TEST_POLICY）。不是法定报表，不处理税务/准则差异。
 */
public final class TradeFinancialReportService {

    private final TradeLedgerService ledger;
    private final TradeVoucherRepository vouchers;
    private final TradeCostRepository costs;
    private final TradeAuthorizationService authorization;
    private final SecuritySession sessions;
    private final TradeInventoryAccessService inventoryAccess;
    private final TxManager transactions;

    public TradeFinancialReportService(TradeLedgerService ledger,
                                       TradeVoucherRepository vouchers,
                                       TradeCostRepository costs,
                                       TradeAuthorizationService authorization,
                                       SecuritySession sessions,
                                       TradeInventoryAccessService inventoryAccess,
                                       TxManager transactions) {
        this.ledger = Objects.requireNonNull(ledger);
        this.vouchers = Objects.requireNonNull(vouchers);
        this.costs = Objects.requireNonNull(costs);
        this.authorization = Objects.requireNonNull(authorization);
        this.sessions = sessions;
        this.inventoryAccess = inventoryAccess;
        this.transactions = Objects.requireNonNull(transactions);
    }

    public TrialBalanceReport trialBalance(long operatorId, String periodKey) {
        return readAuthorized(operatorId, () -> {
            List<TradeVoucherRepository.AccountBalance> rows = ledger.trialBalance(periodKey);
            long debit = rows.stream().mapToLong(TradeVoucherRepository.AccountBalance::debitMinor)
                    .sum();
            long credit = rows.stream().mapToLong(TradeVoucherRepository.AccountBalance::creditMinor)
                    .sum();
            return new TrialBalanceReport(periodKey, rows, debit, credit, debit == credit);
        });
    }

    public IncomeStatement incomeStatement(long operatorId, LocalDate from, LocalDate to) {
        return readAuthorized(operatorId, () -> {
            List<TradeVoucherRepository.AccountBalance> balances =
                    vouchers.accountBalances(from, to);
            long revenue = 0;
            long expense = 0;
            List<TradeVoucherRepository.AccountBalance> rows = new ArrayList<>();
            for (var row : balances) {
                if ("REVENUE".equals(row.accountType())) {
                    revenue += row.creditMinor() - row.debitMinor();
                    rows.add(row);
                } else if ("EXPENSE".equals(row.accountType())) {
                    expense += row.debitMinor() - row.creditMinor();
                    rows.add(row);
                }
            }
            return new IncomeStatement(from, to, revenue, expense, revenue - expense, rows);
        });
    }

    public BalanceSheet balanceSheet(long operatorId, LocalDate asOf) {
        return readAuthorized(operatorId, () -> {
            List<TradeVoucherRepository.AccountBalance> balances =
                    vouchers.accountBalances(LocalDate.of(1900, 1, 1), asOf);
            long assets = 0;
            long liabilities = 0;
            long equity = 0;
            long revenue = 0;
            long expense = 0;
            List<TradeVoucherRepository.AccountBalance> rows = new ArrayList<>();
            for (var row : balances) {
                switch (row.accountType()) {
                    case "ASSET" -> assets += row.debitMinor() - row.creditMinor();
                    case "LIABILITY" -> liabilities += row.creditMinor() - row.debitMinor();
                    case "EQUITY" -> equity += row.creditMinor() - row.debitMinor();
                    case "REVENUE" -> revenue += row.creditMinor() - row.debitMinor();
                    case "EXPENSE" -> expense += row.debitMinor() - row.creditMinor();
                    default -> throw new BusinessException("未知科目类型：" + row.accountType());
                }
                rows.add(row);
            }
            long earnings = revenue - expense;
            long right = liabilities + equity + earnings;
            return new BalanceSheet(asOf, assets, liabilities, equity, earnings, right,
                    assets == right, rows);
        });
    }

    /** 现金/银行净变动；经营管理口径，不是法定现金流量表。 */
    public CashFlow cashFlow(long operatorId, LocalDate from, LocalDate to) {
        return readAuthorized(operatorId, () -> new CashFlow(from, to, vouchers.cashNet(from, to),
                "TEST_POLICY：仅现金/银行净变动，不是法定现金流量表"));
    }

    public List<InventoryValuation> inventoryValuation(long operatorId) {
        return readCostAuthorized(operatorId, () -> {
            List<InventoryValuation> result = new ArrayList<>();
            for (TradeCostRepository.Pool pool : costs.costPoolsForOperator(operatorId)) {
                result.add(new InventoryValuation(pool.skuId(), pool.warehouseId(),
                        pool.quantityScaled(), pool.amountMinor(), pool.algorithm()));
            }
            return List.copyOf(result);
        });
    }

    public List<TradeCostRepository.Entry> recentCostEntries(long operatorId, int limit) {
        return readCostAuthorized(operatorId,
                () -> costs.recentCostEntriesForOperator(operatorId, limit));
    }

    public List<TradeCostRepository.Entry> costEntriesForDocument(long operatorId, long documentId) {
        return readCostAuthorized(operatorId,
                () -> costs.costEntriesForOperatorDocument(operatorId, documentId));
    }

    public List<TradeCostRepository.Layer> costLayers(long operatorId, long skuId, long warehouseId) {
        return readCostAuthorized(operatorId, () -> {
            inventoryAccess.require(operatorId, InventoryAction.COST, warehouseId);
            return List.copyOf(costs.openLayers(skuId, warehouseId));
        });
    }

    private <T> T readCostAuthorized(long operatorId, Supplier<T> query) {
        return readAuthorized(operatorId, () -> {
            if (inventoryAccess == null) {
                throw new TradeAccessDeniedException("库存成本需要有效的家庭登录会话。");
            }
            // COST is independent of both inventory browsing and EXPORT grants.
            if (inventoryAccess.visibleWarehouseIds(operatorId, InventoryAction.COST).isEmpty()) {
                throw new TradeAccessDeniedException("当前身份没有获准查看成本的仓库。");
            }
            return query.get();
        });
    }

    private <T> T readAuthorized(long operatorId, Supplier<T> query) {
        long generation = sessions == null ? -1 : sessions.generation();
        long permissionGeneration = sessions == null ? -1 : sessions.permissionGeneration();
        AccessContext expected = authorization.requireBound(sessions, operatorId,
                TradeModule.RECEIVABLE_PAYABLE, TradeOperation.BROWSE);
        return transactions.inTransaction(() -> {
            authorization.requireUnchangedSession(sessions, operatorId, expected, generation);
            authorization.requireBound(sessions, operatorId,
                    TradeModule.RECEIVABLE_PAYABLE, TradeOperation.BROWSE);
            T result = query.get();
            authorization.requireUnchangedSession(sessions, operatorId, expected, generation);
            if (sessions.permissionGeneration() != permissionGeneration) {
                throw new TradeAccessDeniedException("报表读取期间授权已变化，请重新查询。");
            }
            authorization.requireBound(sessions, operatorId,
                    TradeModule.RECEIVABLE_PAYABLE, TradeOperation.BROWSE);
            return result;
        });
    }

    public record TrialBalanceReport(String periodKey,
                                     List<TradeVoucherRepository.AccountBalance> rows,
                                     long totalDebitMinor, long totalCreditMinor,
                                     boolean balanced) {
    }

    public record IncomeStatement(LocalDate from, LocalDate to, long revenueMinor,
                                  long expenseMinor, long netProfitMinor,
                                  List<TradeVoucherRepository.AccountBalance> rows) {
    }

    public record BalanceSheet(LocalDate asOf, long assetsMinor, long liabilitiesMinor,
                               long equityMinor, long currentEarningsMinor,
                               long liabilitiesAndEquityMinor, boolean balanced,
                               List<TradeVoucherRepository.AccountBalance> rows) {
    }

    public record CashFlow(LocalDate from, LocalDate to, long cashNetMinor, String note) {
    }

    public record InventoryValuation(long skuId, long warehouseId, long quantityScaled,
                                     long amountMinor, String algorithm) {
    }
}
