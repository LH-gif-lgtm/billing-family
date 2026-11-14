package com.billing.trade.service;

import com.billing.db.TxManager;
import com.billing.infra.BusinessException;
import com.billing.infra.Formatters;
import com.billing.infra.Json;
import com.billing.trade.domain.TradeDocument;
import com.billing.trade.domain.TradeDocumentStatus;
import com.billing.trade.domain.TradeDocumentSubtype;
import com.billing.trade.repository.TradeAccountRepository;
import com.billing.trade.repository.TradeAccountingEventRepository;
import com.billing.trade.repository.TradeAccountingOperationEventRepository;
import com.billing.trade.repository.TradeAccountingSettingRepository;
import com.billing.trade.repository.TradeCostRepository;
import com.billing.trade.repository.TradeDocumentRepository;
import com.billing.trade.repository.TradeMasterDataRepository;
import com.billing.trade.repository.TradeVoucherFailureRepository;
import com.billing.trade.repository.TradeVoucherRepository;
import com.billing.trade.security.TradeAuthorizationService;
import com.billing.trade.security.TradeModule;
import com.billing.trade.security.TradeOperation;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * P3-C 自动制证：消费 PENDING 事件，生成 TEST_CHART_V1 平衡凭证。
 *
 * <p>文档行事件按单据聚合为一张凭证；资金/核销/退款/抵销/转账按 operation event 一事件一凭证。
 * 失败不伪造凭证，写失败表并保留事件 PENDING；可重试，期间结账前必须清零。
 */
public final class TradeVoucherService {

    private static final int RULE_VERSION = 1;

    private final TradeVoucherRepository vouchers;
    private final TradeVoucherFailureRepository failures;
    private final TradeAccountRepository accounts;
    private final TradeDocumentRepository documents;
    private final TradeCostRepository costs;
    private final TradeMasterDataRepository masterData;
    private final TradeAccountingEventRepository documentEvents;
    private final TradeAccountingOperationEventRepository operationEvents;
    private final TradeDocumentNumberService numbers;
    private final TxManager transactions;
    private final TradeAuthorizationService authorization;
    private final TradeAccountingSettingRepository settings;

    public TradeVoucherService(TradeVoucherRepository vouchers,
                               TradeVoucherFailureRepository failures,
                               TradeAccountRepository accounts,
                               TradeDocumentRepository documents,
                               TradeCostRepository costs,
                               TradeMasterDataRepository masterData,
                               TradeAccountingEventRepository documentEvents,
                               TradeAccountingOperationEventRepository operationEvents,
                               TradeDocumentNumberService numbers,
                               TxManager transactions,
                               TradeAuthorizationService authorization,
                               TradeAccountingSettingRepository settings) {
        this.vouchers = Objects.requireNonNull(vouchers);
        this.failures = Objects.requireNonNull(failures);
        this.accounts = Objects.requireNonNull(accounts);
        this.documents = Objects.requireNonNull(documents);
        this.costs = Objects.requireNonNull(costs);
        this.masterData = Objects.requireNonNull(masterData);
        this.documentEvents = Objects.requireNonNull(documentEvents);
        this.operationEvents = Objects.requireNonNull(operationEvents);
        this.numbers = Objects.requireNonNull(numbers);
        this.transactions = Objects.requireNonNull(transactions);
        this.authorization = Objects.requireNonNull(authorization);
        this.settings = Objects.requireNonNull(settings);
    }

    public Result processAndPostPending(long operatorId, int limit) {
        authorization.require(operatorId, TradeModule.RECEIVABLE_PAYABLE,
                TradeOperation.EXECUTE);
        int created = 0;
        int posted = 0;
        List<String> errors = new ArrayList<>();
        for (long documentId : documentEvents.pendingDocumentIds(limit)) {
            TradeDocument document = documents.find(documentId).orElse(null);
            if (document == null) {
                errors.add("单据不存在：" + documentId);
                continue;
            }
            try {
                int produced = document.status() == TradeDocumentStatus.VOIDED
                        ? createOrPostDocumentReversal(document, operatorId)
                        : createOrPostDocument(document, operatorId);
                if (produced > 0) {
                    created++;
                }
                posted++;
            } catch (RuntimeException e) {
                recordFailure("DOCUMENT", documentId, document.documentSubtype().name(),
                        documentRule(document.documentSubtype()), e.getMessage());
                errors.add("单据 " + documentId + "：" + e.getMessage());
            }
        }
        for (TradeAccountingOperationEventRepository.OperationEvent event
                : operationEvents.pending(limit)) {
            try {
                int produced = createOrPostOperation(event, operatorId);
                if (produced > 0) {
                    created++;
                }
                posted++;
            } catch (RuntimeException e) {
                recordFailure("OPERATION_EVENT", event.id(), event.eventType(),
                        operationRule(event.eventType()), e.getMessage());
                errors.add("业务事件 " + event.id() + "：" + e.getMessage());
            }
        }
        return new Result(created, posted, errors);
    }

    /** 手工过账已生成的 DRAFT 凭证，并同步事件状态。 */
    public void postVoucher(long operatorId, long voucherId) {
        authorization.require(operatorId, TradeModule.RECEIVABLE_PAYABLE,
                TradeOperation.EXECUTE);
        transactions.inTransaction(() -> {
            TradeVoucherRepository.Voucher voucher = vouchers.findById(voucherId)
                    .orElseThrow(() -> new BusinessException("凭证不存在。"));
            if ("POSTED".equals(voucher.status())) {
                markSourceReady(voucher);
                return null;
            }
            if (!"DRAFT".equals(voucher.status())) {
                throw new BusinessException("凭证状态不允许过账。");
            }
            requireBalanced(voucher);
            vouchers.markPosted(voucherId, operatorId);
            markSourceReady(voucher);
            return null;
        });
    }

    /**
     * 期初建账凭证：按给定分录直接生成并过账（不走审批工作流，保证期初单据与凭证状态一致）。
     *
     * <p>同源同规则唯一：重复调用返回既有凭证，不产生第二张。期初服务已做权限校验，
     * 此处不再重复鉴权；事务由调用方（期初服务）包裹，失败随期初事务一起回滚。
     */
    public long createOrPostOpeningVoucher(long operatorId, LocalDate date, String sourceType,
                                           long sourceId, String eventType, String ruleCode,
                                           String description, String businessEventId,
                                           List<Line> lines) {
        var existing = vouchers.findVoucherId(sourceType, sourceId, eventType, ruleCode,
                RULE_VERSION);
        if (existing.isPresent()) {
            TradeVoucherRepository.Voucher voucher = vouchers.findById(existing.get()).orElseThrow();
            if (!"POSTED".equals(voucher.status())) {
                throw new BusinessException("期初凭证已存在但未过账：" + voucher.voucherNo());
            }
            return existing.get();
        }
        long debit = lines.stream().filter(l -> "DEBIT".equals(l.side()))
                .mapToLong(Line::amountMinor).sum();
        long credit = lines.stream().filter(l -> "CREDIT".equals(l.side()))
                .mapToLong(Line::amountMinor).sum();
        if (debit != credit || debit == 0) {
            throw new BusinessException("期初凭证借贷不平衡或金额为 0。");
        }
        String no = numbers.next("VOUCHER", "PV", date);
        long voucherId = vouchers.insertVoucher(no, date, Formatters.monthKey(date), "DRAFT",
                sourceType, sourceId, eventType, ruleCode, RULE_VERSION, description,
                debit, credit, operatorId, businessEventId, null);
        vouchers.insertHistory(voucherId, "NONE", "DRAFT", "OPENING_CREATE", operatorId, null);
        int lineNo = 1;
        for (Line line : lines) {
            vouchers.insertLine(voucherId, lineNo++, account(line.accountCode()), line.side(),
                    line.amountMinor(), line.partyId(), line.fundAccountId(),
                    line.warehouseId(), line.description(), businessEventId);
        }
        vouchers.markPosted(voucherId, operatorId);
        vouchers.insertHistory(voucherId, "DRAFT", "POSTED", "OPENING_POST", operatorId, null);
        return voucherId;
    }

    /** 资金账户对应的总账现金/银行科目：CASH→1001，其余→1002。 */
    public String fundAccountGlCode(long fundAccountId) {
        return cashCode(fundAccountId);
    }

    /** 期初冲销事件类型；与期初建账事件区分，保证唯一键不冲突。 */
    public static final String OPENING_REVERSAL_EVENT_TYPE = "OPENING_BALANCE.reversal";

    /**
     * 期初冲销凭证：镜像原期初凭证借贷并过账，原凭证置 REVERSED。
     * 原凭证必须存在且已过账；同源同规则唯一，重复调用返回既有冲销凭证。
     */
    public long createOrPostOpeningReversalVoucher(long operatorId, LocalDate date,
                                                   String sourceType, long sourceId,
                                                   String originalRuleCode,
                                                   String reversalRuleCode,
                                                   String description, String businessEventId) {
        var existing = vouchers.findVoucherId(sourceType, sourceId, OPENING_REVERSAL_EVENT_TYPE,
                reversalRuleCode, RULE_VERSION);
        if (existing.isPresent()) {
            return existing.get();
        }
        long originalId = vouchers
                .findVoucherId(sourceType, sourceId, "OPENING_BALANCE", originalRuleCode,
                        RULE_VERSION)
                .orElseThrow(() -> new BusinessException("期初凭证缺失，禁止冲销。"));
        TradeVoucherRepository.Voucher original = vouchers.findById(originalId).orElseThrow();
        if (!"POSTED".equals(original.status())) {
            throw new BusinessException("期初凭证未过账，禁止冲销：" + original.voucherNo());
        }
        List<Line> reversed = new ArrayList<>();
        for (TradeVoucherRepository.VoucherLine line : vouchers.lines(originalId)) {
            reversed.add(new Line(line.accountCode(),
                    "DEBIT".equals(line.side()) ? "CREDIT" : "DEBIT", line.amountMinor(),
                    line.partyId(), line.fundAccountId(), line.warehouseId(),
                    "冲销：" + line.description()));
        }
        long debit = reversed.stream().filter(l -> "DEBIT".equals(l.side()))
                .mapToLong(Line::amountMinor).sum();
        long credit = reversed.stream().filter(l -> "CREDIT".equals(l.side()))
                .mapToLong(Line::amountMinor).sum();
        if (debit != credit || debit == 0) {
            throw new BusinessException("期初冲销凭证借贷不平衡或金额为 0。");
        }
        String no = numbers.next("VOUCHER", "PV", date);
        long voucherId = vouchers.insertVoucher(no, date, Formatters.monthKey(date), "DRAFT",
                sourceType, sourceId, OPENING_REVERSAL_EVENT_TYPE, reversalRuleCode,
                RULE_VERSION, description, debit, credit, operatorId, businessEventId,
                originalId);
        vouchers.insertHistory(voucherId, "NONE", "DRAFT", "OPENING_REVERSAL_CREATE",
                operatorId, null);
        int lineNo = 1;
        for (Line line : reversed) {
            vouchers.insertLine(voucherId, lineNo++, account(line.accountCode()), line.side(),
                    line.amountMinor(), line.partyId(), line.fundAccountId(),
                    line.warehouseId(), line.description(), businessEventId);
        }
        vouchers.markPosted(voucherId, operatorId);
        vouchers.insertHistory(voucherId, "DRAFT", "POSTED", "OPENING_REVERSAL_POST",
                operatorId, null);
        vouchers.markReversed(originalId, voucherId);
        return voucherId;
    }

    private int createOrPostDocument(TradeDocument document, long operatorId) {
        List<TradeCostRepository.Entry> entries = costs.entriesForDocument(document.id());
        Draft draft = documentDraft(document, entries);
        return createOrPost(draft, operatorId, "DOCUMENT", document.id(),
                document.documentSubtype().name());
    }

    /** 已撤销单据：先保证原凭证存在，再生成借贷互换的反向凭证。 */
    private int createOrPostDocumentReversal(TradeDocument document, long operatorId) {
        String originalEventType = document.documentSubtype().name();
        String originalRule = documentRule(document.documentSubtype());
        long originalId;
        var existingOriginal = vouchers.findVoucherId("DOCUMENT", document.id(),
                originalEventType, originalRule, RULE_VERSION);
        if (existingOriginal.isPresent()) {
            originalId = existingOriginal.get();
            vouchers.findById(originalId).ifPresent(voucher -> {
                if ("DRAFT".equals(voucher.status())) {
                    vouchers.markPosted(voucher.id(), operatorId);
                }
            });
        } else {
            List<TradeCostRepository.Entry> entries = costs.entriesForDocument(document.id());
            Draft original = documentDraft(document, entries);
            long created = createVoucher(original, operatorId, "DOCUMENT", document.id(),
                    originalEventType);
            originalId = created;
        }
        List<Line> reversed = new ArrayList<>();
        for (TradeVoucherRepository.VoucherLine line : vouchers.lines(originalId)) {
            reversed.add(new Line(line.accountCode(),
                    "DEBIT".equals(line.side()) ? "CREDIT" : "DEBIT", line.amountMinor(),
                    line.partyId(), line.fundAccountId(), line.warehouseId(),
                    "撤销：" + line.description()));
        }
        Draft draft = new Draft(document.documentDate(), "REV_" + originalRule,
                "撤销 " + document.documentNo(), document.businessEventId(), reversed,
                originalId);
        return createOrPost(draft, operatorId, "DOCUMENT_REVERSAL", document.id(),
                originalEventType + ".reversal");
    }

    private long createVoucher(Draft draft, long operatorId, String sourceType, long sourceId,
                               String eventType) {
        long debit = draft.lines().stream().filter(l -> "DEBIT".equals(l.side()))
                .mapToLong(Line::amountMinor).sum();
        long credit = draft.lines().stream().filter(l -> "CREDIT".equals(l.side()))
                .mapToLong(Line::amountMinor).sum();
        if (debit != credit || debit == 0) {
            throw new BusinessException("凭证借贷不平衡或金额为 0。");
        }
        String no = numbers.next("VOUCHER", "PV", draft.date());
        String workflowMode = workflowMode();
        long voucherId = vouchers.insertManualVoucher(no, draft.date(),
                Formatters.monthKey(draft.date()), "AUTO", workflowMode, sourceType, sourceId,
                eventType, draft.ruleCode(), RULE_VERSION, draft.description(), null, false,
                debit, credit, operatorId, draft.businessEventId(),
                draft.reversalOfVoucherId());
        vouchers.insertHistory(voucherId, "NONE", "DRAFT", "CREATE", operatorId, null);
        int lineNo = 1;
        for (Line line : draft.lines()) {
            TradeAccountRepository.Account account = account(line.accountCode());
            vouchers.insertLine(voucherId, lineNo++, account, line.side(),
                    line.amountMinor(), line.partyId(), line.fundAccountId(),
                    line.warehouseId(), line.description(), draft.businessEventId());
        }
        if ("DIRECT".equals(workflowMode)) {
            vouchers.markPosted(voucherId, operatorId);
            vouchers.insertHistory(voucherId, "DRAFT", "POSTED", "AUTO_POST", operatorId,
                    null);
        }
        return voucherId;
    }

    private String workflowMode() {
        return settings.get("voucher.workflow.mode").orElse("DIRECT");
    }

    private int createOrPostOperation(
            TradeAccountingOperationEventRepository.OperationEvent event, long operatorId) {
        Draft draft = operationDraft(event);
        return createOrPost(draft, operatorId, "OPERATION_EVENT", event.id(),
                event.eventType());
    }

    private int createOrPost(Draft draft, long operatorId, String sourceType, long sourceId,
                             String eventType) {
        final long[] result = {0};
        transactions.inTransaction(() -> {
            var existing = vouchers.findVoucherId(sourceType, sourceId, eventType,
                    draft.ruleCode(), RULE_VERSION);
            if (existing.isPresent()) {
                TradeVoucherRepository.Voucher voucher = vouchers.findById(existing.get())
                        .orElseThrow();
                if ("DRAFT".equals(voucher.status()) && "DIRECT".equals(workflowMode())) {
                    requireBalanced(voucher);
                    vouchers.markPosted(voucher.id(), operatorId);
                    vouchers.insertHistory(voucher.id(), "DRAFT", "POSTED", "AUTO_POST",
                            operatorId, null);
                    voucher = vouchers.findById(voucher.id()).orElseThrow();
                }
                if ("POSTED".equals(voucher.status())) {
                    failures.resolve(sourceType, sourceId, eventType, draft.ruleCode(),
                            RULE_VERSION);
                    markSourceReady(voucher);
                }
                return null;
            }
            long debit = draft.lines().stream().filter(l -> "DEBIT".equals(l.side()))
                    .mapToLong(Line::amountMinor).sum();
            long credit = draft.lines().stream().filter(l -> "CREDIT".equals(l.side()))
                    .mapToLong(Line::amountMinor).sum();
            if (debit != credit || debit == 0) {
                throw new BusinessException("凭证借贷不平衡或金额为 0。");
            }
            long voucherId = createVoucher(draft, operatorId, sourceType, sourceId, eventType);
            TradeVoucherRepository.Voucher voucher = vouchers.findById(voucherId).orElseThrow();
            if ("POSTED".equals(voucher.status())) {
                failures.resolve(sourceType, sourceId, eventType, draft.ruleCode(),
                        RULE_VERSION);
                markSourceReady(voucher);
            }
            result[0] = 1;
            return null;
        });
        return (int) result[0];
    }

    public void validateForPosting(long voucherId) {
        TradeVoucherRepository.Voucher voucher = vouchers.findById(voucherId)
                .orElseThrow(() -> new BusinessException("凭证不存在。"));
        requireBalanced(voucher);
    }

    public void markSourceReadyForVoucher(long voucherId) {
        TradeVoucherRepository.Voucher voucher = vouchers.findById(voucherId)
                .orElseThrow(() -> new BusinessException("凭证不存在。"));
        markSourceReady(voucher);
    }

    public void resolveFailureForVoucher(TradeVoucherRepository.Voucher voucher) {
        failures.resolve(voucher.sourceType(), voucher.sourceId(), voucher.eventType(),
                voucher.ruleCode(), voucher.ruleVersion());
    }

    private void markSourceReady(TradeVoucherRepository.Voucher voucher) {        if ("DOCUMENT".equals(voucher.sourceType())) {
            documentEvents.markJournalReady(voucher.sourceId());
        } else if ("OPERATION_EVENT".equals(voucher.sourceType())) {
            operationEvents.markJournalReady(voucher.sourceId());
        }
    }

    private void requireBalanced(TradeVoucherRepository.Voucher voucher) {
        List<TradeVoucherRepository.VoucherLine> lines = vouchers.lines(voucher.id());
        long debit = lines.stream().filter(l -> "DEBIT".equals(l.side()))
                .mapToLong(TradeVoucherRepository.VoucherLine::amountMinor).sum();
        long credit = lines.stream().filter(l -> "CREDIT".equals(l.side()))
                .mapToLong(TradeVoucherRepository.VoucherLine::amountMinor).sum();
        if (debit == 0 || debit != credit) {
            throw new BusinessException("凭证借贷不平衡。");
        }
    }

    // ============================ document rules ============================

    private Draft documentDraft(TradeDocument doc, List<TradeCostRepository.Entry> entries) {
        List<Line> lines = new ArrayList<>();
        long total = doc.totalAmountMinor();
        long in = entries.stream().filter(e -> "IN".equals(e.direction()))
                .mapToLong(TradeCostRepository.Entry::amountMinor).sum();
        long out = entries.stream().filter(e -> "OUT".equals(e.direction()))
                .mapToLong(TradeCostRepository.Entry::amountMinor).sum();
        Long warehouse = doc.warehouseId();
        Long party = doc.partyId();
        TradeDocumentSubtype subtype = doc.documentSubtype();
        String rule;
        String desc = subtype.name();
        switch (subtype) {
            case PURCHASE_RECEIPT -> {
                rule = "DOC_PURCHASE_V1";
                add(lines, "1201", "DEBIT", total, party, null, warehouse, desc, doc);
                add(lines, "2001", "CREDIT", total, party, null, warehouse, desc, doc);
            }
            case PURCHASE_RETURN -> {
                rule = "DOC_PURCHASE_RETURN_V1";
                if (out == 0) {
                    throw new BusinessException("采购退货没有成本分录。");
                }
                add(lines, "2001", "DEBIT", total, party, null, warehouse, desc, doc);
                add(lines, "1201", "CREDIT", out, party, null, warehouse, desc, doc);
                addVariance(lines, total, out, party, warehouse, desc, doc);
            }
            case SALE -> {
                rule = "DOC_SALE_V1";
                if (out == 0) {
                    throw new BusinessException("销售没有出库成本。");
                }
                add(lines, "1101", "DEBIT", total, party, null, warehouse, desc, doc);
                add(lines, "4001", "CREDIT", total, party, null, warehouse, desc, doc);
                add(lines, "5001", "DEBIT", out, party, null, warehouse, desc, doc);
                add(lines, "1201", "CREDIT", out, party, null, warehouse, desc, doc);
            }
            case SALE_RETURN -> {
                rule = "DOC_SALE_RETURN_V1";
                if (in == 0) {
                    throw new BusinessException("销售退货没有入库成本。");
                }
                add(lines, "4101", "DEBIT", total, party, null, warehouse, desc, doc);
                add(lines, "1101", "CREDIT", total, party, null, warehouse, desc, doc);
                add(lines, "1201", "DEBIT", in, party, null, warehouse, desc, doc);
                add(lines, "5001", "CREDIT", in, party, null, warehouse, desc, doc);
            }
            case TRANSFER_SAME_PRICE, TRANSFER_DIFFERENT_PRICE -> {
                rule = "DOC_TRANSFER_V1";
                if (in == 0 || out == 0) {
                    throw new BusinessException("调拨缺少出库或入库成本。");
                }
                for (TradeCostRepository.Entry entry : entries) {
                    add(lines, "1201", "IN".equals(entry.direction()) ? "DEBIT" : "CREDIT",
                            entry.amountMinor(), null, null, entry.warehouseId(), desc, doc);
                }
                addVariance(lines, in, out, null, null, desc, doc);
            }
            case STOCKTAKE -> {
                rule = "DOC_STOCKTAKE_V1";
                if (in == 0 && out == 0) {
                    throw new BusinessException("盘点没有成本差异。");
                }
                if (in > 0) {
                    add(lines, "1201", "DEBIT", in, null, null, warehouse, desc, doc);
                    add(lines, "5102", "CREDIT", in, null, null, warehouse, desc, doc);
                }
                if (out > 0) {
                    add(lines, "5101", "DEBIT", out, null, null, warehouse, desc, doc);
                    add(lines, "1201", "CREDIT", out, null, null, warehouse, desc, doc);
                }
            }
            case DAMAGE, MATERIAL_ISSUE, MATERIAL_RETURN, OTHER_ISSUE -> {
                rule = "DOC_EXPENSE_V1";
                if (out == 0) {
                    throw new BusinessException("费用/报损单据没有出库成本。");
                }
                add(lines, "5201", "DEBIT", out, party, null, warehouse, desc, doc);
                add(lines, "1201", "CREDIT", out, party, null, warehouse, desc, doc);
            }
            case OTHER_RECEIPT -> {
                rule = "DOC_OTHER_IN_V1";
                if (in == 0) {
                    throw new BusinessException("其他收货没有入库成本。");
                }
                add(lines, "1201", "DEBIT", in, party, null, warehouse, desc, doc);
                add(lines, "4201", "CREDIT", in, party, null, warehouse, desc, doc);
            }
            default -> throw new BusinessException("该单据类型没有自动制证规则：" + subtype);
        }
        return new Draft(doc.documentDate(), rule, desc, doc.businessEventId(), lines, null);
    }

    private void addVariance(List<Line> lines, long left, long right, Long party, Long warehouse,
                             String desc, TradeDocument doc) {
        long diff = left - right;
        if (diff > 0) {
            add(lines, "5301", "CREDIT", diff, party, null, warehouse, desc, doc);
        } else if (diff < 0) {
            add(lines, "5301", "DEBIT", -diff, party, null, warehouse, desc, doc);
        }
    }

    private static void add(List<Line> lines, String account, String side, long amount,
                            Long party, Long fund, Long warehouse, String desc,
                            TradeDocument doc) {
        if (amount > 0) {
            lines.add(new Line(account, side, amount, party, fund, warehouse, desc));
        }
    }

    // ============================ operation rules ============================

    private Draft operationDraft(
            TradeAccountingOperationEventRepository.OperationEvent event) {
        List<Line> lines = new ArrayList<>();
        long amount = event.amountMinor();
        Long party = event.partyId();
        Long fund = event.fundAccountId();
        String desc = event.eventType();
        String rule = operationRule(event.eventType());
        Map<String, Object> payload = parsePayload(event.payload());
        switch (event.eventType()) {
            case "FUND_RECEIPT" -> {
                add(lines, cashCode(fund), "DEBIT", amount, party, fund, null, desc, null);
                add(lines, "2101", "CREDIT", amount, party, null, null, desc, null);
            }
            case "FUND_DISBURSEMENT" -> {
                add(lines, "1301", "DEBIT", amount, party, null, null, desc, null);
                add(lines, cashCode(fund), "CREDIT", amount, party, fund, null, desc, null);
            }
            case "RECEIVABLE_ALLOCATION" -> {
                add(lines, "2101", "DEBIT", amount, party, null, null, desc, null);
                add(lines, "1101", "CREDIT", amount, party, null, null, desc, null);
            }
            case "PAYABLE_ALLOCATION" -> {
                add(lines, "2001", "DEBIT", amount, party, null, null, desc, null);
                add(lines, "1301", "CREDIT", amount, party, null, null, desc, null);
            }
            case "RECEIVABLE_ALLOCATION_REVERSAL" -> {
                add(lines, "1101", "DEBIT", amount, party, null, null, desc, null);
                add(lines, "2101", "CREDIT", amount, party, null, null, desc, null);
            }
            case "PAYABLE_ALLOCATION_REVERSAL" -> {
                add(lines, "1301", "DEBIT", amount, party, null, null, desc, null);
                add(lines, "2001", "CREDIT", amount, party, null, null, desc, null);
            }
            case "AR_AP_OFFSET" -> {
                add(lines, "2001", "DEBIT", amount, party, null, null, desc, null);
                add(lines, "1101", "CREDIT", amount, party, null, null, desc, null);
            }
            case "INTERNAL_FUND_TRANSFER" -> {
                Long from = longValue(payload.get("fromAccountId"));
                Long to = longValue(payload.get("toAccountId"));
                add(lines, cashCode(to), "DEBIT", amount, null, to, null, desc, null);
                add(lines, cashCode(from), "CREDIT", amount, null, from, null, desc, null);
            }
            case "REFUND_EXECUTED" -> {
                if ("OUT".equals(event.direction())) {
                    add(lines, "1101", "DEBIT", amount, party, null, null, desc, null);
                    add(lines, cashCode(fund), "CREDIT", amount, party, fund, null, desc, null);
                } else {
                    add(lines, cashCode(fund), "DEBIT", amount, party, fund, null, desc, null);
                    add(lines, "2001", "CREDIT", amount, party, null, null, desc, null);
                }
            }
            case "FUND_REVERSAL_RECEIPT" -> {
                add(lines, "2101", "DEBIT", amount, party, null, null, desc, null);
                add(lines, cashCode(fund), "CREDIT", amount, party, fund, null, desc, null);
            }
            case "FUND_REVERSAL_DISBURSEMENT" -> {
                add(lines, cashCode(fund), "DEBIT", amount, party, fund, null, desc, null);
                add(lines, "1301", "CREDIT", amount, party, null, null, desc, null);
            }
            case "REFUND_REVERSAL" -> {
                if ("IN".equals(event.direction())) {
                    add(lines, cashCode(fund), "DEBIT", amount, party, fund, null, desc, null);
                    add(lines, "1101", "CREDIT", amount, party, null, null, desc, null);
                } else {
                    add(lines, "2001", "DEBIT", amount, party, null, null, desc, null);
                    add(lines, cashCode(fund), "CREDIT", amount, party, fund, null, desc, null);
                }
            }
            case "COST_ADJUSTMENT" -> {
                long signed = longValue(payload.get("signedAmountMinor"));
                if (signed > 0) {
                    add(lines, "1201", "DEBIT", signed, null, null,
                            longValue(payload.get("warehouseId")), desc, null);
                    add(lines, "5301", "CREDIT", signed, null, null,
                            longValue(payload.get("warehouseId")), desc, null);
                } else if (signed < 0) {
                    add(lines, "5301", "DEBIT", -signed, null, null,
                            longValue(payload.get("warehouseId")), desc, null);
                    add(lines, "1201", "CREDIT", -signed, null, null,
                            longValue(payload.get("warehouseId")), desc, null);
                } else {
                    throw new BusinessException("成本调整金额为 0。");
                }
            }
            default -> throw new BusinessException("该业务事件没有自动制证规则：" + event.eventType());
        }
        return new Draft(event.createdAt().toLocalDate(), rule, desc, event.parentEventId(),
                lines, null);
    }

    private static String documentRule(TradeDocumentSubtype subtype) {
        return switch (subtype) {
            case PURCHASE_RECEIPT -> "DOC_PURCHASE_V1";
            case PURCHASE_RETURN -> "DOC_PURCHASE_RETURN_V1";
            case SALE -> "DOC_SALE_V1";
            case SALE_RETURN -> "DOC_SALE_RETURN_V1";
            case TRANSFER_SAME_PRICE, TRANSFER_DIFFERENT_PRICE -> "DOC_TRANSFER_V1";
            case STOCKTAKE -> "DOC_STOCKTAKE_V1";
            case DAMAGE, MATERIAL_ISSUE, MATERIAL_RETURN, OTHER_ISSUE -> "DOC_EXPENSE_V1";
            case OTHER_RECEIPT -> "DOC_OTHER_IN_V1";
            default -> "DOC_UNSUPPORTED_V1";
        };
    }

    private static String operationRule(String eventType) {
        return switch (eventType) {
            case "FUND_RECEIPT" -> "OP_RECEIPT_V1";
            case "FUND_DISBURSEMENT" -> "OP_DISBURSEMENT_V1";
            case "RECEIVABLE_ALLOCATION" -> "OP_AR_ALLOC_V1";
            case "PAYABLE_ALLOCATION" -> "OP_AP_ALLOC_V1";
            case "AR_AP_OFFSET" -> "OP_OFFSET_V1";
            case "INTERNAL_FUND_TRANSFER" -> "OP_FUND_TRANSFER_V1";
            case "REFUND_EXECUTED", "REFUND_REVERSAL" -> "OP_REFUND_V1";
            case "FUND_REVERSAL_RECEIPT", "FUND_REVERSAL_DISBURSEMENT" -> "OP_REVERSAL_V1";
            case "RECEIVABLE_ALLOCATION_REVERSAL", "PAYABLE_ALLOCATION_REVERSAL" ->
                    "OP_ALLOC_REVERSAL_V1";
            case "COST_ADJUSTMENT" -> "OP_COST_ADJUST_V1";
            default -> "OP_UNSUPPORTED_V1";
        };
    }

    private TradeAccountRepository.Account account(String code) {
        return accounts.findByCode(code)
                .orElseThrow(() -> new BusinessException("缺少会计科目：" + code));
    }

    private String cashCode(Long fundAccountId) {
        if (fundAccountId == null) {
            throw new BusinessException("资金业务缺少资金账户。");
        }
        String type = masterData.findFundAccountById(fundAccountId)
                .orElseThrow(() -> new BusinessException("资金账户不存在：" + fundAccountId))
                .accountType();
        return "CASH".equals(type) ? "1001" : "1002";
    }

    private void recordFailure(String sourceType, long sourceId, String eventType, String rule,
                               String error) {
        transactions.inTransaction(() -> {
            failures.recordFailure(sourceType, sourceId, eventType, rule, RULE_VERSION,
                    error == null ? "未知制证错误" : error);
            return null;
        });
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> parsePayload(String json) {
        if (json == null || json.isBlank()) {
            return Map.of();
        }
        return Json.fromJson(json, Map.class);
    }

    private static Long longValue(Object value) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        return null;
    }

    /** 凭证草稿行：科目代码 + 借贷方向 + 金额 + 往来/资金/仓追溯维度。 */
    public record Line(String accountCode, String side, long amountMinor, Long partyId,
                       Long fundAccountId, Long warehouseId, String description) {
    }

    private record Draft(LocalDate date, String ruleCode, String description,
                         String businessEventId, List<Line> lines,
                         Long reversalOfVoucherId) {
    }

    public record Result(int created, int posted, List<String> errors) {
        public boolean hasErrors() {
            return !errors.isEmpty();
        }
    }
}
