package com.billing.trade.service;

import com.billing.db.TxManager;
import com.billing.infra.BusinessException;
import com.billing.infra.Formatters;
import com.billing.platform.event.BusinessEventId;
import com.billing.platform.idempotency.IdempotencyKey;
import com.billing.platform.idempotency.IdempotencyRequest;
import com.billing.platform.idempotency.IdempotencyService;
import com.billing.trade.audit.TradeAuditService;
import com.billing.trade.repository.TradeAccountRepository;
import com.billing.trade.repository.TradeAccountingSettingRepository;
import com.billing.trade.repository.TradePeriodRepository;
import com.billing.trade.repository.TradeVoucherRepository;
import com.billing.trade.security.TradeAuthorizationService;
import com.billing.trade.security.TradeModule;
import com.billing.trade.security.TradeOperation;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * F2 手工/期初/调整凭证。只写总账，不修改库存数量、银行实际余额或已核销业务事实；
 * 控制科目需原因和额外授权，结账对账会暴露差异。
 */
public final class TradeManualVoucherService {

    private static final Set<String> CONTROL_ACCOUNTS = Set.of(
            "1001", "1002", "1101", "1201", "1301", "2001", "2101");

    private final TradeVoucherRepository vouchers;
    private final TradeAccountRepository accounts;
    private final TradePeriodRepository periods;
    private final TradeDocumentNumberService numbers;
    private final IdempotencyService idempotency;
    private final TradeAuthorizationService authorization;
    private final TradeAuditService audit;
    private final TradeAccountingSettingRepository settings;
    private final TradeVoucherWorkflowService workflow;
    private final TxManager transactions;

    public TradeManualVoucherService(TradeVoucherRepository vouchers,
                                     TradeAccountRepository accounts,
                                     TradePeriodRepository periods,
                                     TradeDocumentNumberService numbers,
                                     IdempotencyService idempotency,
                                     TradeAuthorizationService authorization,
                                     TradeAuditService audit,
                                     TradeAccountingSettingRepository settings,
                                     TradeVoucherWorkflowService workflow,
                                     TxManager transactions) {
        this.vouchers = Objects.requireNonNull(vouchers);
        this.accounts = Objects.requireNonNull(accounts);
        this.periods = Objects.requireNonNull(periods);
        this.numbers = Objects.requireNonNull(numbers);
        this.idempotency = Objects.requireNonNull(idempotency);
        this.authorization = Objects.requireNonNull(authorization);
        this.audit = Objects.requireNonNull(audit);
        this.settings = Objects.requireNonNull(settings);
        this.workflow = Objects.requireNonNull(workflow);
        this.transactions = Objects.requireNonNull(transactions);
    }

    public record Line(String accountCode, String side, long amountMinor, Long partyId,
                       Long fundAccountId, Long warehouseId, String description) {
    }

    public long create(long operatorId, LocalDate date, String description,
                       String voucherType, String reason, List<Line> lines,
                       String idempotencyKey) {
        authorization.require(operatorId, TradeModule.RECEIVABLE_PAYABLE,
                TradeOperation.EXECUTE);
        if (date == null) {
            throw new BusinessException("凭证日期不能为空。");
        }
        if (!periods.isOpen(date)) {
            throw new BusinessException("凭证日期所在期间未开放。");
        }
        String type = normalizeType(voucherType);
        if ("ADJUSTMENT".equals(type) && (reason == null || reason.isBlank())) {
            throw new BusinessException("调整凭证必须填写原因。");
        }
        Validated validated = validate(lines);
        if (validated.controlAccountUsed()) {
            if (reason == null || reason.isBlank()) {
                throw new BusinessException("手工凭证涉及控制科目，必须填写原因。");
            }
            authorization.require(operatorId, TradeModule.FUND, TradeOperation.EXECUTE);
        }
        IdempotencyRequest request = IdempotencyRequest.of(
                IdempotencyKey.of("trade.voucher.manual.create", idempotencyKey),
                "voucher.manual.create",
                "date=" + date + ";type=" + type + ";desc=" + description
                        + ";reason=" + reason + ";lines=" + fingerprint(lines));
        var result = idempotency.execute(request, () -> {
            String no = numbers.next("MANUAL_VOUCHER", "MV", date);
            long sourceId = Long.parseLong(no.substring(no.lastIndexOf('-') + 1));
            String workflowMode = settings.get("voucher.workflow.mode").orElse("DIRECT");
            long id = vouchers.insertManualVoucher(no, date, Formatters.monthKey(date),
                    type, workflowMode, "MANUAL_" + Formatters.monthKey(date), sourceId,
                    "MANUAL", "MANUAL_VOUCHER_V1", 1, description, reason,
                    validated.controlAccountUsed(), validated.debit(), validated.credit(),
                    operatorId, auditEvent(operatorId, "voucher.manual.create", no, date),
                    null);
            vouchers.insertHistory(id, "NONE", "DRAFT", "CREATE", operatorId, reason);
            insertLines(id, lines);
            if ("DIRECT".equals(workflowMode)) {
                workflow.post(operatorId, id);
            }
            audit(operatorId, "voucher.manual.create", id, "SUCCESS", reason);
            return "manual:" + id;
        });
        return Long.parseLong(result.resultReference().substring("manual:".length()));
    }

    public void updateDraft(long operatorId, long voucherId, String description,
                            String reason, List<Line> lines) {
        authorization.require(operatorId, TradeModule.RECEIVABLE_PAYABLE,
                TradeOperation.EXECUTE);
        Validated validated = validate(lines);
        transactions.inTransaction(() -> {
            TradeVoucherRepository.Voucher voucher = vouchers.findById(voucherId)
                    .orElseThrow(() -> new BusinessException("凭证不存在。"));
            if (!"DRAFT".equals(voucher.status())) {
                throw new BusinessException("只有草稿凭证可以修改。");
            }
            if (voucher.operatorId() != operatorId) {
                throw new BusinessException("只有制单人可以修改草稿凭证。");
            }
            if (!"MANUAL".equals(voucher.voucherType())
                    && !"OPENING".equals(voucher.voucherType())
                    && !"ADJUSTMENT".equals(voucher.voucherType())) {
                throw new BusinessException("自动凭证不能手工修改。");
            }
            if (!periods.isOpen(voucher.voucherDate())) {
                throw new BusinessException("凭证期间已关闭。");
            }
            if (validated.controlAccountUsed()) {
                if (reason == null || reason.isBlank()) {
                    throw new BusinessException("涉及控制科目必须填写原因。");
                }
                authorization.require(operatorId, TradeModule.FUND, TradeOperation.EXECUTE);
            }
            vouchers.updateDraftHeader(voucherId, operatorId, description, reason,
                    validated.controlAccountUsed());
            vouchers.deleteLines(voucherId);
            insertLines(voucherId, lines);
            vouchers.updateDraftTotals(voucherId, validated.debit(), validated.credit());
            vouchers.insertHistory(voucherId, "DRAFT", "DRAFT", "EDIT", operatorId, reason);
            audit(operatorId, "voucher.manual.edit", voucherId, "SUCCESS", reason);
            return null;
        });
    }

    public void attach(long operatorId, long voucherId, String fileName, String mimeType,
                       Long byteSize, String storageRef) {
        authorization.require(operatorId, TradeModule.RECEIVABLE_PAYABLE,
                TradeOperation.EXECUTE);
        if (fileName == null || fileName.isBlank() || storageRef == null
                || storageRef.isBlank()) {
            throw new BusinessException("附件文件名和存储引用不能为空。");
        }
        vouchers.findById(voucherId)
                .orElseThrow(() -> new BusinessException("凭证不存在。"));
        vouchers.insertAttachment(voucherId, fileName, mimeType, byteSize, storageRef);
        audit(operatorId, "voucher.attachment.add", voucherId, "SUCCESS", fileName);
    }

    public List<TradeVoucherRepository.Attachment> attachments(long voucherId) {
        return vouchers.attachments(voucherId);
    }

    private Validated validate(List<Line> lines) {
        if (lines == null || lines.isEmpty()) {
            throw new BusinessException("凭证至少需要一条分录。");
        }
        long debit = 0;
        long credit = 0;
        boolean control = false;
        for (Line line : lines) {
            if (line.amountMinor() <= 0) {
                throw new BusinessException("凭证分录金额必须大于 0。");
            }
            if (!"DEBIT".equals(line.side()) && !"CREDIT".equals(line.side())) {
                throw new BusinessException("凭证分录方向只能是 DEBIT/CREDIT。");
            }
            accounts.findByCode(line.accountCode())
                    .orElseThrow(() -> new BusinessException("会计科目不存在或已停用："
                            + line.accountCode()));
            if ("DEBIT".equals(line.side())) {
                debit += line.amountMinor();
            } else {
                credit += line.amountMinor();
            }
            control |= CONTROL_ACCOUNTS.contains(line.accountCode());
        }
        if (debit != credit || debit == 0) {
            throw new BusinessException("凭证借贷不平衡或金额为 0。");
        }
        return new Validated(debit, credit, control);
    }

    private void insertLines(long voucherId, List<Line> lines) {
        int lineNo = 1;
        for (Line line : lines) {
            TradeAccountRepository.Account account = accounts.findByCode(line.accountCode())
                    .orElseThrow(() -> new BusinessException("会计科目不存在："
                            + line.accountCode()));
            vouchers.insertLine(voucherId, lineNo++, account, line.side(),
                    line.amountMinor(), line.partyId(), line.fundAccountId(),
                    line.warehouseId(), line.description(), null);
        }
    }

    private String auditEvent(long operatorId, String action, String no, LocalDate date) {
        var eventId = audit.beginEvent("operator:" + operatorId, action, "trade.accounting",
                "VOUCHER", no, null, null,
                Map.of("voucherNo", no, "date", date.toString()));
        return eventId.value();
    }

    private void audit(long operatorId, String action, long voucherId, String result,
                       String reason) {
        String actor = "operator:" + operatorId;
        BusinessEventId eventId = audit.beginEvent(actor, action, "trade.accounting",
                "VOUCHER", Long.toString(voucherId), null, null,
                Map.of("voucherId", voucherId));
        audit.recordAuditForEvent(eventId, actor, action, "trade.accounting", "VOUCHER",
                Long.toString(voucherId), null, null, result, reason,
                Map.of("voucherId", voucherId));
    }

    private static String normalizeType(String type) {
        if (type == null || type.isBlank() || "NORMAL".equalsIgnoreCase(type)
                || "MANUAL".equalsIgnoreCase(type)) {
            return "MANUAL";
        }
        if ("OPENING".equalsIgnoreCase(type)) {
            return "OPENING";
        }
        if ("ADJUSTMENT".equalsIgnoreCase(type)) {
            return "ADJUSTMENT";
        }
        throw new BusinessException("凭证类型只能是 NORMAL/OPENING/ADJUSTMENT。");
    }

    private static String fingerprint(List<Line> lines) {
        StringBuilder builder = new StringBuilder();
        for (Line line : lines) {
            builder.append(line.accountCode()).append(':').append(line.side()).append(':')
                    .append(line.amountMinor()).append(':').append(line.partyId()).append(':')
                    .append(line.fundAccountId()).append(':').append(line.warehouseId())
                    .append(';');
        }
        return builder.toString();
    }

    private record Validated(long debit, long credit, boolean controlAccountUsed) {
    }
}
