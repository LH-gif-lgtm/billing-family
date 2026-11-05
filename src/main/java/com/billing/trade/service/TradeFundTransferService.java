package com.billing.trade.service;

import com.billing.infra.BusinessException;
import com.billing.platform.event.BusinessEventId;
import com.billing.platform.idempotency.IdempotencyKey;
import com.billing.platform.idempotency.IdempotencyRequest;
import com.billing.platform.idempotency.IdempotencyService;
import com.billing.trade.audit.TradeAuditService;
import com.billing.trade.domain.TradeAmount;
import com.billing.trade.repository.TradeFundTransferRepository;
import com.billing.trade.repository.TradePeriodRepository;
import com.billing.trade.security.TradeAuthorizationService;
import com.billing.trade.security.TradeModule;
import com.billing.trade.security.TradeOperation;
import java.time.LocalDate;
import java.util.Map;
import java.util.Objects;

/** 商贸资金账户内部转账；同币种、无手续费、金额守恒、不计收入/费用。 */
public final class TradeFundTransferService {

    private final TradeFundTransferRepository transfers;
    private final TradePeriodRepository periods;
    private final TradeAuthorizationService authorization;
    private final TradeAuditService audit;
    private final TradeDocumentNumberService numbers;
    private final IdempotencyService idempotency;
    private final TradeAccountingOperationEventService operationEvents;

    public TradeFundTransferService(TradeFundTransferRepository transfers,
                                    TradePeriodRepository periods,
                                    TradeAuthorizationService authorization,
                                    TradeAuditService audit, TradeDocumentNumberService numbers,
                                    IdempotencyService idempotency,
                                    TradeAccountingOperationEventService operationEvents) {
        this.transfers = Objects.requireNonNull(transfers);
        this.periods = Objects.requireNonNull(periods);
        this.authorization = Objects.requireNonNull(authorization);
        this.audit = Objects.requireNonNull(audit);
        this.numbers = Objects.requireNonNull(numbers);
        this.idempotency = Objects.requireNonNull(idempotency);
        this.operationEvents = Objects.requireNonNull(operationEvents);
    }

    public long transfer(long operatorId, long fromAccountId, long toAccountId,
                         TradeAmount amount, LocalDate date, String idempotencyKey) {
        if (fromAccountId == toAccountId) {
            throw new BusinessException("转出与转入账户不能相同。");
        }
        if (amount == null || !amount.isPositive()) {
            throw new BusinessException("转账金额必须大于 0。");
        }
        if (date == null) {
            throw new BusinessException("转账日期不能为空。");
        }
        authorization.require(operatorId, TradeModule.FUND, TradeOperation.EXECUTE);
        IdempotencyRequest request = IdempotencyRequest.of(
                IdempotencyKey.of("trade.fund.transfer", idempotencyKey), "fund.transfer",
                "from=" + fromAccountId + ";to=" + toAccountId + ";amount=" + amount.toMinor()
                        + ";date=" + date);
        var result = idempotency.execute(request, () -> {
            if (!periods.isOpen(date)) {
                throw new BusinessException("转账日期所在业务期间未开放，禁止转账。");
            }
            String actor = "operator:" + operatorId;
            String no = numbers.next("FUND_TRANSFER", "FT", date);
            BusinessEventId eventId = audit.beginEvent(actor, "fund.transfer", "trade.fund",
                    "FUND_TRANSFER", no, null, null,
                    Map.of("amountMinor", amount.toMinor()));
            long id = transfers.insertTransfer(no, fromAccountId, toAccountId,
                    amount.toMinor(), date, operatorId, eventId.value());
            transfers.insertLedger(id, fromAccountId, "OUT", amount.toMinor(), eventId.value());
            transfers.insertLedger(id, toAccountId, "IN", amount.toMinor(), eventId.value());
            operationEvents.record(eventId, "FUND_TRANSFER", id, "INTERNAL_FUND_TRANSFER",
                    null, null, amount.toMinor(), "NEUTRAL", null,
                    Map.of("transferNo", no, "fromAccountId", fromAccountId,
                            "toAccountId", toAccountId));
            audit.recordAuditForEvent(eventId, actor, "fund.transfer", "trade.fund",
                    "FUND_TRANSFER", Long.toString(id), null, null, "SUCCESS", null,
                    Map.of("transferNo", no, "amountMinor", amount.toMinor()));
            return "transfer:" + id;
        });
        return Long.parseLong(result.resultReference().substring("transfer:".length()));
    }
}
