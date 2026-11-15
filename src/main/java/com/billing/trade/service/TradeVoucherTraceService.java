package com.billing.trade.service;

import com.billing.infra.BusinessException;
import com.billing.trade.domain.TradeDocument;
import com.billing.trade.repository.TradeAccountingOperationEventRepository;
import com.billing.trade.repository.TradeDocumentRepository;
import com.billing.trade.repository.TradeFundTransferRepository;
import com.billing.trade.repository.TradeVoucherRepository;
import com.billing.trade.security.TradeAuthorizationService;
import com.billing.trade.security.TradeModule;
import com.billing.trade.security.TradeOperation;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * D3 凭证溯源：财务结果 → 底层业务来源的只读追溯。
 *
 * <p>从凭证解析其业务来源（单据/资金转账/非单据会计事件），并带回分录与来源单据
 * 状态；来源缺失（如历史数据损坏）以「来源不存在」呈现而不抛异常，保证可审计性。
 * 权限：RECEIVABLE_PAYABLE BROWSE（与账龄/毛利读取一致）；不写任何数据。
 */
public final class TradeVoucherTraceService {

    private final TradeVoucherRepository vouchers;
    private final TradeDocumentRepository documents;
    private final TradeFundTransferRepository fundTransfers;
    private final TradeAccountingOperationEventRepository operationEvents;
    private final TradeAuthorizationService authorization;

    public TradeVoucherTraceService(TradeVoucherRepository vouchers,
                                    TradeDocumentRepository documents,
                                    TradeFundTransferRepository fundTransfers,
                                    TradeAccountingOperationEventRepository operationEvents,
                                    TradeAuthorizationService authorization) {
        this.vouchers = Objects.requireNonNull(vouchers);
        this.documents = Objects.requireNonNull(documents);
        this.fundTransfers = Objects.requireNonNull(fundTransfers);
        this.operationEvents = Objects.requireNonNull(operationEvents);
        this.authorization = Objects.requireNonNull(authorization);
    }

    /** 溯源一行分录。 */
    public record TraceLine(int lineNo, String accountCode, String side, long amountMinor,
                            Long partyId, Long warehouseId, Long fundAccountId) {
    }

    /** 溯源结果：凭证 + 来源 + 冲销关系 + 分录。 */
    public record VoucherTrace(long voucherId, String voucherNo, String status,
                               String sourceType, long sourceId, String sourceLabel,
                               String sourceDocumentNo, String sourceDocumentStatus,
                               Long reversalOfVoucherId, Long reversedByVoucherId,
                               List<TraceLine> lines) {
        public VoucherTrace {
            lines = List.copyOf(lines);
        }
    }

    /** 溯源一张凭证；来源不存在时以「来源不存在」标签呈现，不抛异常。 */
    public VoucherTrace trace(long operatorId, long voucherId) {
        authorization.require(operatorId, TradeModule.RECEIVABLE_PAYABLE, TradeOperation.BROWSE);
        TradeVoucherRepository.Voucher voucher = vouchers.findById(voucherId)
                .orElseThrow(() -> new BusinessException("凭证不存在：" + voucherId));
        SourceResolution source = resolveSource(voucher.sourceType(), voucher.sourceId());
        List<TraceLine> lines = new ArrayList<>();
        for (TradeVoucherRepository.VoucherLine line : vouchers.lines(voucherId)) {
            lines.add(new TraceLine(line.lineNo(), line.accountCode(), line.side(),
                    line.amountMinor(), line.partyId(), line.warehouseId(),
                    line.fundAccountId()));
        }
        return new VoucherTrace(voucher.id(), voucher.voucherNo(), voucher.status(),
                voucher.sourceType(), voucher.sourceId(), source.label(),
                source.documentNo(), source.documentStatus(),
                voucher.reversalOfVoucherId(), voucher.reversedByVoucherId(), lines);
    }

    private SourceResolution resolveSource(String sourceType, long sourceId) {
        return switch (sourceType) {
            case "DOCUMENT" -> {
                var document = documents.find(sourceId);
                yield document
                        .<SourceResolution>map(value -> new SourceResolution(
                                "业务单据：" + value.documentType() + "/" + value.documentSubtype(),
                                value.documentNo(), value.status().name()))
                        .orElseGet(() -> new SourceResolution("来源不存在（单据 " + sourceId
                                + " 已不在库中）", null, null));
            }
            case "FUND_TRANSFER" -> {
                var transfer = fundTransfers.findById(sourceId);
                yield transfer
                        .<SourceResolution>map(value -> new SourceResolution("内部资金转账",
                                null, null))
                        .orElseGet(() -> new SourceResolution("来源不存在（转账 " + sourceId
                                + " 已不在库中）", null, null));
            }
            case "OPERATION_EVENT" -> {
                var event = operationEvents.findById(sourceId);
                yield event
                        .<SourceResolution>map(value -> new SourceResolution("非单据业务事件："
                                + value.eventType(), null, null))
                        .orElseGet(() -> new SourceResolution("来源不存在（事件 " + sourceId
                                + " 已不在库中）", null, null));
            }
            default -> new SourceResolution("未知来源类型：" + sourceType, null, null);
        };
    }

    private record SourceResolution(String label, String documentNo, String documentStatus) {
    }
}
