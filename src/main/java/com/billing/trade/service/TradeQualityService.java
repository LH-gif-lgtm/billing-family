package com.billing.trade.service;

import com.billing.db.TxManager;
import com.billing.infra.BusinessException;
import com.billing.platform.event.BusinessEventId;
import com.billing.platform.idempotency.IdempotencyKey;
import com.billing.platform.idempotency.IdempotencyRequest;
import com.billing.platform.idempotency.IdempotencyService;
import com.billing.trade.audit.TradeAuditService;
import com.billing.trade.domain.TradeDocumentLine;
import com.billing.trade.domain.UnitPrice;
import com.billing.trade.repository.TradeDocumentRepository;
import com.billing.trade.repository.TradeMasterDataRepository;
import com.billing.trade.repository.TradePeriodRepository;
import com.billing.trade.repository.TradeQualityRepository;
import com.billing.trade.security.TradeAuthorizationService;
import com.billing.trade.security.InventoryAction;
import com.billing.trade.security.TradeAccessDeniedException;
import com.billing.trade.security.TradeModule;
import com.billing.trade.security.TradeOperation;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** 销售退货质检：只改变质量状态和仓位置，库存/成本由正式调拨单完成。 */
public final class TradeQualityService {

    private final TradeQualityRepository qualities;
    private final TradeDocumentRepository documents;
    private final TradeMasterDataRepository master;
    private final TradeStockTransferService transferService;
    private final TradePeriodRepository periods;
    private final TradeAuthorizationService authorization;
    private final TradeAuditService audit;
    private final IdempotencyService idempotency;
    private final TxManager transactions;
    private final TradeInventoryAccessService access;

    public TradeQualityService(TradeQualityRepository qualities,
                               TradeDocumentRepository documents,
                               TradeMasterDataRepository master,
                               TradeStockTransferService transferService,
                               TradePeriodRepository periods,
                               TradeAuthorizationService authorization, TradeAuditService audit,
                               IdempotencyService idempotency, TxManager transactions,
                               TradeInventoryAccessService access) {
        this.qualities = Objects.requireNonNull(qualities);
        this.documents = Objects.requireNonNull(documents);
        this.master = Objects.requireNonNull(master);
        this.transferService = Objects.requireNonNull(transferService);
        this.periods = Objects.requireNonNull(periods);
        this.authorization = Objects.requireNonNull(authorization);
        this.audit = Objects.requireNonNull(audit);
        this.idempotency = Objects.requireNonNull(idempotency);
        this.transactions = Objects.requireNonNull(transactions);
        this.access = access;
    }

    public enum Result {
        SALEABLE("质检通过"),
        DAMAGED("破损"),
        UNSALEABLE("不可售");

        private final String label;

        Result(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    public List<TradeQualityRepository.Quality> search(long operatorId, String status,
                                                        Long partyId, LocalDate from,
                                                        LocalDate to, int offset, int limit) {
        return read(operatorId, () -> qualities.search(operatorId, status, partyId, from, to, offset, limit));
    }

    public long count(long operatorId, String status, Long partyId, LocalDate from,
                      LocalDate to) {
        return read(operatorId, () -> qualities.count(operatorId, status, partyId, from, to));
    }

    public TradeQualityRepository.Quality find(long operatorId, long qualityId) {
        return read(operatorId, () -> qualities.findVisible(operatorId, qualityId)
                .orElseThrow(() -> new TradeAccessDeniedException("质量记录不可见。")));
    }

    public QualityDetail detail(long operatorId, long qualityId) {
        return read(operatorId, () -> new QualityDetail(qualities.findVisible(operatorId, qualityId)
                .orElseThrow(() -> new TradeAccessDeniedException("质量记录不可见。")),
                qualities.visibleEvents(operatorId, qualityId)));
    }

    public record QualityDetail(TradeQualityRepository.Quality quality,
                                List<TradeQualityRepository.VisibleQualityEvent> events) {}

    private <T> T read(long operatorId, java.util.function.Supplier<T> query) {
        if (access == null) {
            throw new TradeAccessDeniedException("质量记录需要有效的库存授权会话。");
        }
        return access.readStable(operatorId, () -> {
            authorization.require(operatorId, TradeModule.INVENTORY, TradeOperation.BROWSE);
            access.require(operatorId, InventoryAction.DETAIL);
            return query.get();
        });
    }

    /**
     * 质检结果只允许 PENDING_INSPECTION → SALEABLE/DAMAGED/UNSALEABLE。
     * 转仓走正式调拨单；质量状态更新与调拨在同一外层事务。
     */
    public long inspect(long operatorId, long qualityId, Result result,
                        Long targetWarehouseId, String note, String idempotencyKey) {
        if (result == null) {
            throw new BusinessException("请选择质检结果。");
        }
        String normalizedNote = note == null ? null : note.strip();
        if (normalizedNote != null && normalizedNote.length() > 300) {
            throw new BusinessException("质检备注不能超过 300 个字符。");
        }
        authorization.require(operatorId, TradeModule.INVENTORY, TradeOperation.EXECUTE);
        LocalDate today = LocalDate.now();
        if (!periods.isOpen(today)) {
            throw new BusinessException("当前业务期间未开放，禁止质检转仓。");
        }
        IdempotencyRequest request = IdempotencyRequest.of(
                IdempotencyKey.of("trade.quality.inspect", idempotencyKey),
                "quality.inspect",
                "quality=" + qualityId + ";result=" + result + ";target="
                        + targetWarehouseId + ";note=" + normalizedNote);
        var executed = idempotency.execute(request, () -> transactions.inTransaction(() -> {
            TradeQualityRepository.Quality quality = qualities.find(qualityId)
                    .orElseThrow(() -> new BusinessException("质量记录不存在。"));
            if (!"PENDING_INSPECTION".equals(quality.status())) {
                throw new BusinessException("只有待检质量记录可以质检。");
            }
            long target = result == Result.SALEABLE
                    ? quality.sourceWarehouseId()
                    : requireTargetWarehouse(targetWarehouseId);
            if (target == quality.currentWarehouseId()) {
                throw new BusinessException("质检目标仓不能与当前仓相同。");
            }
            master.findWarehouseById(target)
                    .filter(w -> "ACTIVE".equals(w.status()))
                    .orElseThrow(() -> new BusinessException("质检目标仓不存在或已停用。"));
            TradeDocumentLine line = documents.line(quality.returnLineId())
                    .orElseThrow(() -> new BusinessException("退货行不存在，无法质检。"));
            String actor = "operator:" + operatorId;
            BusinessEventId eventId = audit.beginEvent(actor, "quality.inspect",
                    "trade.inventory", "RETURN_QUALITY", Long.toString(qualityId),
                    null, null, Map.of("qualityId", qualityId, "result", result.name(),
                            "fromWarehouseId", quality.currentWarehouseId(),
                            "targetWarehouseId", target));
            long transferId = transferService.transfer(operatorId,
                    quality.currentWarehouseId(), target, today,
                    List.of(new TradeDocumentCommands.Line(line.skuId(), line.unitId(),
                            line.conversionNumerator(), line.conversionDenominator(),
                            line.quantity(), UnitPrice.ofScaled(line.unitPriceScaled()),
                            line.taxRateBp(), "质检转仓：" + result.label(),
                            line.sourceLineId())),
                    idempotencyKey + ".transfer");
            LocalDateTime inspectedAt = LocalDateTime.now();
            qualities.markInspected(qualityId, quality.version(), result.name(), target,
                    transferId, operatorId, normalizedNote, inspectedAt);
            qualities.insertEvent(qualityId, quality.status(), result.name(),
                    quality.quantityScaled(), quality.currentWarehouseId(), target,
                    transferId, operatorId, normalizedNote, eventId.value());
            audit.recordAuditForEvent(eventId, actor, "quality.inspect",
                    "trade.inventory", "RETURN_QUALITY", Long.toString(qualityId),
                    null, null, "SUCCESS", normalizedNote,
                    Map.of("result", result.name(),
                            "fromWarehouseId", quality.currentWarehouseId(),
                            "targetWarehouseId", target,
                            "transferDocumentId", transferId,
                            "note", normalizedNote == null ? "" : normalizedNote));
            return "quality:" + qualityId;
        }));
        return Long.parseLong(executed.resultReference().substring("quality:".length()));
    }

    private long requireTargetWarehouse(Long targetWarehouseId) {
        if (targetWarehouseId == null) {
            throw new BusinessException("破损/不可售质检必须选择目标仓。");
        }
        return targetWarehouseId;
    }
}
