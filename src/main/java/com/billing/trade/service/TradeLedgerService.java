package com.billing.trade.service;

import com.billing.db.TxManager;
import com.billing.infra.BusinessException;
import com.billing.platform.event.BusinessEventId;
import com.billing.trade.audit.TradeAuditService;
import com.billing.trade.domain.BusinessPeriod;
import com.billing.trade.repository.TradeFundLedgerRepository;
import com.billing.trade.repository.TradeMasterDataRepository;
import com.billing.trade.repository.TradePayableRepository;
import com.billing.trade.repository.TradePeriodCloseRepository;
import com.billing.trade.repository.TradePeriodRepository;
import com.billing.trade.repository.TradeSettlementRepository;
import com.billing.trade.repository.TradeVoucherFailureRepository;
import com.billing.trade.repository.TradeVoucherRepository;
import com.billing.trade.security.TradeAuthorizationService;
import com.billing.trade.security.TradeModule;
import com.billing.trade.security.TradeOperation;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * P3-D 总账查询、试算平衡、期间关闭/反结账。
 *
 * <p>结账前强制处理待制证事件，并检查借贷平衡、成本对账、AR/AP/资金账户与总账差异；
 * 任何无法解释差异阻断结账，不通过修改汇总余额掩盖。
 */
public final class TradeLedgerService {

    private final TradeVoucherRepository vouchers;
    private final TradeVoucherFailureRepository failures;
    private final TradeVoucherService voucherService;
    private final TradePeriodRepository periods;
    private final TradePeriodCloseRepository periodClose;
    private final TradeSettlementRepository receivables;
    private final TradePayableRepository payables;
    private final TradeFundLedgerRepository fundLedger;
    private final TradeMasterDataRepository masterData;
    private final TradeCostReconciliationService costReconciliation;
    private final TradeAuthorizationService authorization;
    private final TradeAuditService audit;
    private final TxManager transactions;
    private final TradeReadAccess reads;
    private final TradeInventoryAccessService inventoryAccess;

    public TradeLedgerService(TradeVoucherRepository vouchers,
                              TradeVoucherFailureRepository failures,
                              TradeVoucherService voucherService,
                              TradePeriodRepository periods,
                              TradePeriodCloseRepository periodClose,
                              TradeSettlementRepository receivables,
                              TradePayableRepository payables,
                              TradeFundLedgerRepository fundLedger,
                              TradeMasterDataRepository masterData,
                              TradeCostReconciliationService costReconciliation,
                              TradeAuthorizationService authorization,
                              TradeAuditService audit, TxManager transactions, TradeReadAccess reads,
                              TradeInventoryAccessService inventoryAccess) {
        this.vouchers = Objects.requireNonNull(vouchers);
        this.failures = Objects.requireNonNull(failures);
        this.voucherService = Objects.requireNonNull(voucherService);
        this.periods = Objects.requireNonNull(periods);
        this.periodClose = Objects.requireNonNull(periodClose);
        this.receivables = Objects.requireNonNull(receivables);
        this.payables = Objects.requireNonNull(payables);
        this.fundLedger = Objects.requireNonNull(fundLedger);
        this.masterData = Objects.requireNonNull(masterData);
        this.costReconciliation = Objects.requireNonNull(costReconciliation);
        this.authorization = Objects.requireNonNull(authorization);
        this.audit = Objects.requireNonNull(audit);
        this.transactions = Objects.requireNonNull(transactions);
        this.reads = Objects.requireNonNull(reads);
        this.inventoryAccess = inventoryAccess;
    }

    public List<TradeVoucherRepository.AccountBalance> trialBalance(String periodKey) {
        return reads.read(reads.operatorId(), TradeModule.REPORT_FINANCE,
                () -> vouchers.trialBalance(periodKey));
    }

    public List<TradeVoucherRepository.LedgerLine> ledger(String accountCode,
                                                          java.time.LocalDate from,
                                                          java.time.LocalDate to) {
        return reads.read(reads.operatorId(), TradeModule.REPORT_FINANCE,
                () -> vouchers.ledgerLines(accountCode, from, to));
    }

    public List<String> reconciliationIssues() {
        long operator = reads.operatorId();
        return reads.read(operator, TradeModule.REPORT_FINANCE, () -> {
            reads.require(operator, TradeModule.RECEIVABLE_PAYABLE);
            reads.require(operator, TradeModule.FUND);
            inventoryAccess.requireGlobalCostScope(operator);
            return storedReconciliationIssues();
        });
    }

    private List<String> storedReconciliationIssues() {
        List<String> issues = new ArrayList<>();
        long arGl = vouchers.accountSignedBalance("1101");
        long arSub = receivables.sumOpenReceivableBalance();
        if (arGl != arSub) {
            issues.add("应收账款总账 " + arGl + " ≠ 子账 " + arSub);
        }
        long apGl = -vouchers.accountSignedBalance("2001");
        long apSub = payables.sumOpenPayableBalance();
        if (apGl != apSub) {
            issues.add("应付账款总账 " + apGl + " ≠ 子账 " + apSub);
        }
        long advanceCustomerGl = -vouchers.accountSignedBalance("2101");
        long advanceCustomerSub = receivables.sumUnallocatedReceipts();
        if (advanceCustomerGl != advanceCustomerSub) {
            issues.add("预收账款总账 " + advanceCustomerGl + " ≠ 未分配收款 " + advanceCustomerSub);
        }
        long advanceSupplierGl = vouchers.accountSignedBalance("1301");
        long advanceSupplierSub = payables.sumUnallocatedDisbursements();
        if (advanceSupplierGl != advanceSupplierSub) {
            issues.add("预付账款总账 " + advanceSupplierGl + " ≠ 未分配付款 " + advanceSupplierSub);
        }
        for (var account : masterData.fundAccounts()) {
            long gl = vouchers.fundAccountSignedBalance(account.id());
            long sub = fundLedger.netForAccount(account.id());
            if (gl != sub) {
                issues.add("资金账户 " + account.code() + " 总账 " + gl + " ≠ 流水 " + sub);
            }
        }
        for (var issue : costReconciliation.reconcile()) {
            issues.add("成本对账 " + issue.code() + "：" + issue.message());
        }
        return issues;
    }

    public CloseResult closePeriod(long operatorId, String periodKey) {
        authorization.require(operatorId, TradeModule.FUND, TradeOperation.EXECUTE);
        return transactions.inTransaction(() -> {
            BusinessPeriod period = periods.find(periodKey)
                    .orElseThrow(() -> new BusinessException("业务期间不存在：" + periodKey));
            if (!"OPEN".equals(period.status())) {
                throw new BusinessException("只有 OPEN 期间可以结账。");
            }
            var voucherResult = voucherService.processAndPostPending(operatorId, 1000);
            if (voucherResult.hasErrors()) {
                throw new BusinessException("自动制证失败，禁止结账："
                        + String.join("；", voucherResult.errors()));
            }
            List<String> blockers = new ArrayList<>();
            if (periodClose.pendingDocumentEvents() > 0) {
                blockers.add("待制证单据事件 " + periodClose.pendingDocumentEvents());
            }
            if (periodClose.pendingOperationEvents() > 0) {
                blockers.add("待制证业务事件 " + periodClose.pendingOperationEvents());
            }
            if (periodClose.pendingCosts() > 0) {
                blockers.add("待成本记录 " + periodClose.pendingCosts());
            }
            if (failures.countOpen() > 0) {
                blockers.add("未解决制证失败 " + failures.countOpen());
            }
            var trial = vouchers.trialBalance(periodKey);
            long debit = trial.stream().mapToLong(TradeVoucherRepository.AccountBalance::debitMinor)
                    .sum();
            long credit = trial.stream().mapToLong(TradeVoucherRepository.AccountBalance::creditMinor)
                    .sum();
            if (debit != credit) {
                blockers.add("试算不平衡：借 " + debit + " / 贷 " + credit);
            }
            blockers.addAll(storedReconciliationIssues());
            if (!blockers.isEmpty()) {
                throw new BusinessException("结账被阻断：" + String.join("；", blockers));
            }
            String actor = "operator:" + operatorId;
            BusinessEventId eventId = audit.beginEvent(actor, "period.close", "trade.accounting",
                    "PERIOD", periodKey, null, null, Map.of("periodKey", periodKey));
            periods.setStatus(periodKey, "CLOSED");
            periodClose.markClosed(periodKey, operatorId);
            audit.recordAuditForEvent(eventId, actor, "period.close", "trade.accounting",
                    "PERIOD", periodKey, null, null, "SUCCESS", null,
                    Map.of("periodKey", periodKey));
            return new CloseResult(periodKey, debit, credit, trial.size());
        });
    }

    public void reopenPeriod(long operatorId, String periodKey, String reason) {
        if (reason == null || reason.isBlank()) {
            throw new BusinessException("反结账必须填写原因。");
        }
        authorization.require(operatorId, TradeModule.FUND, TradeOperation.VOID);
        transactions.inTransaction(() -> {
            BusinessPeriod period = periods.find(periodKey)
                    .orElseThrow(() -> new BusinessException("业务期间不存在：" + periodKey));
            if (!"CLOSED".equals(period.status())) {
                throw new BusinessException("只有 CLOSED 期间可以反结账。");
            }
            if (periodClose.hasLaterClosed(periodKey)) {
                throw new BusinessException("后续期间已结账，禁止反结账。");
            }
            String actor = "operator:" + operatorId;
            BusinessEventId eventId = audit.beginEvent(actor, "period.reopen", "trade.accounting",
                    "PERIOD", periodKey, null, null, Map.of("periodKey", periodKey,
                            "reason", reason));
            periods.setStatus(periodKey, "OPEN");
            periodClose.markReopened(periodKey, operatorId, reason);
            audit.recordAuditForEvent(eventId, actor, "period.reopen", "trade.accounting",
                    "PERIOD", periodKey, null, null, "SUCCESS", reason,
                    Map.of("periodKey", periodKey));
            return null;
        });
    }

    public record CloseResult(String periodKey, long debitMinor, long creditMinor,
                              int accountCount) {
    }
}
