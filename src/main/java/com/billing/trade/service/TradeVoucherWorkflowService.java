package com.billing.trade.service;

import com.billing.db.TxManager;
import com.billing.infra.BusinessException;
import com.billing.platform.event.BusinessEventId;
import com.billing.trade.audit.TradeAuditService;
import com.billing.trade.repository.TradeAccountRepository;
import com.billing.trade.repository.TradePeriodRepository;
import com.billing.trade.repository.TradeVoucherRepository;
import com.billing.trade.security.TradeAuthorizationService;
import com.billing.trade.security.TradeModule;
import com.billing.trade.security.TradeOperation;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** F1 凭证生命周期：草稿、提交、审核、过账、退回/撤回、冲销。 */
public final class TradeVoucherWorkflowService {

    private final TradeVoucherRepository vouchers;
    private final TradeAccountRepository accounts;
    private final TradePeriodRepository periods;
    private final TradeVoucherService voucherService;
    private final TradeAuthorizationService authorization;
    private final TradeAuditService audit;
    private final TxManager transactions;

    public TradeVoucherWorkflowService(TradeVoucherRepository vouchers,
                                       TradeAccountRepository accounts,
                                       TradePeriodRepository periods,
                                       TradeVoucherService voucherService,
                                       TradeAuthorizationService authorization,
                                       TradeAuditService audit,
                                       TxManager transactions) {
        this.vouchers = Objects.requireNonNull(vouchers);
        this.accounts = Objects.requireNonNull(accounts);
        this.periods = Objects.requireNonNull(periods);
        this.voucherService = Objects.requireNonNull(voucherService);
        this.authorization = Objects.requireNonNull(authorization);
        this.audit = Objects.requireNonNull(audit);
        this.transactions = Objects.requireNonNull(transactions);
    }

    public void submit(long operatorId, long voucherId) {
        authorization.require(operatorId, TradeModule.RECEIVABLE_PAYABLE,
                TradeOperation.EXECUTE);
        transactions.inTransaction(() -> {
            TradeVoucherRepository.Voucher voucher = require(voucherId);
            requireStatus(voucher, "DRAFT");
            vouchers.markSubmitted(voucherId, operatorId);
            vouchers.insertHistory(voucherId, "DRAFT", "PENDING_APPROVAL", "SUBMIT",
                    operatorId, null);
            audit(operatorId, "voucher.submit", voucherId, "SUBMIT", null);
            return null;
        });
    }

    public void approve(long operatorId, long voucherId, String comment) {
        authorization.require(operatorId, TradeModule.RECEIVABLE_PAYABLE,
                TradeOperation.EXECUTE);
        transactions.inTransaction(() -> {
            TradeVoucherRepository.Voucher voucher = require(voucherId);
            requireStatus(voucher, "PENDING_APPROVAL");
            if ("SEPARATION".equals(voucher.workflowMode())
                    && voucher.operatorId() == operatorId) {
                throw new BusinessException("职责分离模式：制单人不能审核自己的凭证。");
            }
            vouchers.markApproved(voucherId, operatorId);
            vouchers.insertHistory(voucherId, "PENDING_APPROVAL", "APPROVED", "APPROVE",
                    operatorId, comment);
            audit(operatorId, "voucher.approve", voucherId, "APPROVE", comment);
            return null;
        });
    }

    public void reject(long operatorId, long voucherId, String reason) {
        requireReason(reason);
        authorization.require(operatorId, TradeModule.RECEIVABLE_PAYABLE,
                TradeOperation.EXECUTE);
        transactions.inTransaction(() -> {
            TradeVoucherRepository.Voucher voucher = require(voucherId);
            requireStatus(voucher, "PENDING_APPROVAL");
            vouchers.markRejected(voucherId, operatorId, reason);
            vouchers.insertHistory(voucherId, "PENDING_APPROVAL", "REJECTED", "REJECT",
                    operatorId, reason);
            audit(operatorId, "voucher.reject", voucherId, "REJECT", reason);
            return null;
        });
    }

    public void returnToDraft(long operatorId, long voucherId, String reason) {
        requireReason(reason);
        authorization.require(operatorId, TradeModule.RECEIVABLE_PAYABLE,
                TradeOperation.EXECUTE);
        transactions.inTransaction(() -> {
            TradeVoucherRepository.Voucher voucher = require(voucherId);
            if (!"PENDING_APPROVAL".equals(voucher.status())
                    && !"REJECTED".equals(voucher.status())) {
                throw new BusinessException("只有待审核或已退回凭证可以退回草稿。");
            }
            String from = voucher.status();
            vouchers.markReturnedToDraft(voucherId);
            vouchers.insertHistory(voucherId, from, "DRAFT", "RETURN", operatorId, reason);
            audit(operatorId, "voucher.return", voucherId, "RETURN", reason);
            return null;
        });
    }

    public void withdraw(long operatorId, long voucherId, String reason) {
        requireReason(reason);
        authorization.require(operatorId, TradeModule.RECEIVABLE_PAYABLE,
                TradeOperation.EXECUTE);
        transactions.inTransaction(() -> {
            TradeVoucherRepository.Voucher voucher = require(voucherId);
            requireStatus(voucher, "PENDING_APPROVAL");
            if (voucher.operatorId() != operatorId) {
                throw new BusinessException("只有制单人可以撤回自己提交的凭证。");
            }
            vouchers.markReturnedToDraft(voucherId);
            vouchers.insertHistory(voucherId, "PENDING_APPROVAL", "DRAFT", "WITHDRAW",
                    operatorId, reason);
            audit(operatorId, "voucher.withdraw", voucherId, "WITHDRAW", reason);
            return null;
        });
    }

    public void post(long operatorId, long voucherId) {
        authorization.require(operatorId, TradeModule.RECEIVABLE_PAYABLE,
                TradeOperation.EXECUTE);
        transactions.inTransaction(() -> {
            TradeVoucherRepository.Voucher voucher = require(voucherId);
            if ("POSTED".equals(voucher.status())) {
                return null;
            }
            if ("DRAFT".equals(voucher.status())
                    && "SEPARATION".equals(voucher.workflowMode())) {
                throw new BusinessException("职责分离模式：凭证必须先审核通过。");
            }
            if (!"DRAFT".equals(voucher.status()) && !"APPROVED".equals(voucher.status())) {
                throw new BusinessException("只有草稿或已审核凭证可以过账。");
            }
            if (!periods.isOpen(voucher.voucherDate())) {
                throw new BusinessException("凭证日期所在期间未开放，禁止过账。");
            }
            voucherService.validateForPosting(voucherId);
            String from = voucher.status();
            vouchers.markPosted(voucherId, operatorId);
            vouchers.insertHistory(voucherId, from, "POSTED", "POST", operatorId, null);
            voucherService.resolveFailureForVoucher(voucher);
            voucherService.markSourceReadyForVoucher(voucherId);
            if (voucher.reversalOfVoucherId() != null) {
                TradeVoucherRepository.Voucher original = require(
                        voucher.reversalOfVoucherId());
                if ("POSTED".equals(original.status())) {
                    vouchers.markReversed(original.id(), voucherId);
                    vouchers.insertHistory(original.id(), "POSTED", "REVERSED", "REVERSE",
                            operatorId, voucher.reason());
                }
            }
            audit(operatorId, "voucher.post", voucherId, "POST", null);
            return null;
        });
    }

    /** 冲销已过账凭证：生成借贷互换的新凭证；原凭证在反向凭证过账后才标记 REVERSED。 */
    public long reverse(long operatorId, long voucherId, String reason) {
        requireReason(reason);
        authorization.require(operatorId, TradeModule.RECEIVABLE_PAYABLE,
                TradeOperation.EXECUTE);
        return transactions.inTransaction(() -> {
            TradeVoucherRepository.Voucher original = require(voucherId);
            requireStatus(original, "POSTED");
            if (!periods.isOpen(original.voucherDate())) {
                throw new BusinessException("原凭证期间已关闭，禁止冲销；请使用当前期间更正凭证。");
            }
            var existing = vouchers.findVoucherId("VOUCHER_REVERSAL", voucherId,
                    original.eventType() + ".reversal", "REV_" + original.ruleCode(), 1);
            if (existing.isPresent()) {
                return existing.get();
            }
            List<TradeVoucherRepository.VoucherLine> lines = vouchers.lines(voucherId);
            if (lines.isEmpty()) {
                throw new BusinessException("原凭证没有分录，不能冲销。");
            }
            long debit = lines.stream().filter(l -> "CREDIT".equals(l.side()))
                    .mapToLong(TradeVoucherRepository.VoucherLine::amountMinor).sum();
            long credit = lines.stream().filter(l -> "DEBIT".equals(l.side()))
                    .mapToLong(TradeVoucherRepository.VoucherLine::amountMinor).sum();
            String no = "RV-" + original.voucherNo();
            long reversalId = vouchers.insertManualVoucher(no, original.voucherDate(),
                    original.periodKey(), "ADJUSTMENT", original.workflowMode(),
                    "VOUCHER_REVERSAL", voucherId, original.eventType() + ".reversal",
                    "REV_" + original.ruleCode(), 1, "冲销 " + original.voucherNo(),
                    reason, original.controlAccountUsed(), debit, credit, operatorId,
                    original.businessEventId(), voucherId);
            vouchers.insertHistory(reversalId, "NONE", "DRAFT", "CREATE", operatorId, reason);
            int lineNo = 1;
            for (TradeVoucherRepository.VoucherLine line : lines) {
                TradeAccountRepository.Account account = accounts.findByCode(line.accountCode())
                        .orElseThrow(() -> new BusinessException("缺少会计科目："
                                + line.accountCode()));
                vouchers.insertLine(reversalId, lineNo++, account,
                        "DEBIT".equals(line.side()) ? "CREDIT" : "DEBIT",
                        line.amountMinor(), line.partyId(), line.fundAccountId(),
                        line.warehouseId(), "冲销：" + line.description(),
                        original.businessEventId());
            }
            audit(operatorId, "voucher.reverse", reversalId, "REVERSE_CREATE", reason);
            if ("DIRECT".equals(original.workflowMode())) {
                post(operatorId, reversalId);
            }
            return reversalId;
        });
    }

    public List<TradeVoucherRepository.StatusHistory> history(long voucherId) {
        return vouchers.history(voucherId);
    }

    public List<TradeVoucherRepository.Voucher> pendingApproval(int limit) {
        return vouchers.findByStatus("PENDING_APPROVAL", limit);
    }

    private TradeVoucherRepository.Voucher require(long voucherId) {
        return vouchers.findById(voucherId)
                .orElseThrow(() -> new BusinessException("凭证不存在：" + voucherId));
    }

    private static void requireStatus(TradeVoucherRepository.Voucher voucher, String status) {
        if (!status.equals(voucher.status())) {
            throw new BusinessException("凭证状态不是 " + status + "，当前：" + voucher.status());
        }
    }

    private static void requireReason(String reason) {
        if (reason == null || reason.isBlank()) {
            throw new BusinessException("该操作必须填写原因。");
        }
    }

    private void audit(long operatorId, String action, long voucherId, String result,
                       String reason) {
        String actor = "operator:" + operatorId;
        BusinessEventId eventId = audit.beginEvent(actor, action, "trade.accounting",
                "VOUCHER", Long.toString(voucherId), null, null,
                Map.of("voucherId", voucherId));
        audit.recordAuditForEvent(eventId, actor, action, "trade.accounting",
                "VOUCHER", Long.toString(voucherId), null, null, "SUCCESS", reason,
                Map.of("voucherId", voucherId));
    }
}
