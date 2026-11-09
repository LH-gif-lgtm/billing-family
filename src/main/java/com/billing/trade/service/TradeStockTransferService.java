package com.billing.trade.service;

import com.billing.db.TxManager;
import com.billing.infra.BusinessException;
import com.billing.platform.idempotency.IdempotencyKey;
import com.billing.platform.idempotency.IdempotencyRequest;
import com.billing.platform.idempotency.IdempotencyService;
import com.billing.trade.domain.TradeDocumentSubtype;
import com.billing.trade.domain.TradeDocumentType;
import com.billing.trade.repository.TradeDocumentRepository;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

/** 仓库调拨：同一单据生成来源 OUT + 目标 IN 两条流水，数量守恒。 */
public final class TradeStockTransferService {

    private final TradeDocumentService documentService;
    private final TradeDocumentRepository documents;
    private final IdempotencyService idempotency;
    private final TxManager transactions;

    public TradeStockTransferService(TradeDocumentService documentService,
                                     TradeDocumentRepository documents,
                                     IdempotencyService idempotency, TxManager transactions) {
        this.documentService = Objects.requireNonNull(documentService);
        this.documents = Objects.requireNonNull(documents);
        this.idempotency = Objects.requireNonNull(idempotency);
        this.transactions = Objects.requireNonNull(transactions);
    }

    public long transfer(long operatorId, long sourceWarehouseId, long targetWarehouseId,
                         LocalDate date, List<TradeDocumentCommands.Line> lines,
                         String idempotencyKey) {
        return transfer(operatorId, sourceWarehouseId, targetWarehouseId, date, lines, null, idempotencyKey);
    }

    /** Internal execution child: preserve its parent before posting so cost allocation can verify ownership. */
    long transferForInventory(long operatorId, long sourceWarehouseId, long targetWarehouseId,
                              LocalDate date, List<TradeDocumentCommands.Line> lines,
                              long parentId, String idempotencyKey) {
        return transfer(operatorId, sourceWarehouseId, targetWarehouseId, date, lines, parentId, idempotencyKey);
    }

    private long transfer(long operatorId, long sourceWarehouseId, long targetWarehouseId,
                          LocalDate date, List<TradeDocumentCommands.Line> lines,
                          Long parentId, String idempotencyKey) {
        if (sourceWarehouseId == targetWarehouseId) {
            throw new BusinessException("调拨来源仓库与目标仓库不能相同。");
        }
        if (lines == null || lines.isEmpty()) {
            throw new BusinessException("调拨至少需要一行。");
        }
        IdempotencyRequest request = IdempotencyRequest.of(
                IdempotencyKey.of("trade.stock.transfer", idempotencyKey), "stock.transfer",
                "source=" + sourceWarehouseId + ";target=" + targetWarehouseId
                        + ";date=" + date + ";parent=" + parentId + ";operator=" + operatorId + ";lines=" + lines);
        var result = idempotency.execute(request, () -> transactions.inTransaction(() -> {
            TradeDocumentCommands.Create command = new TradeDocumentCommands.Create(
                    TradeDocumentType.TRANSFER, TradeDocumentSubtype.TRANSFER_SAME_PRICE,
                    date, null, sourceWarehouseId, parentId, "仓库调拨", lines);
            long docId = documentService.createDraft(operatorId, command,
                    idempotencyKey + ".document");
            documents.setTargetWarehouse(docId, targetWarehouseId);
            documentService.submit(docId, operatorId, idempotencyKey + ".submit");
            // A stock transfer is one atomic system movement, not a user approval request.
            documentService.approveInternal(docId, operatorId, idempotencyKey + ".approve");
            documentService.post(docId, operatorId, idempotencyKey + ".post");
            return "document:" + docId;
        }));
        return Long.parseLong(result.resultReference().substring("document:".length()));
    }
}
