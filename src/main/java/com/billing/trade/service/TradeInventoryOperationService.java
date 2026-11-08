package com.billing.trade.service;

import com.billing.db.TxManager;
import com.billing.infra.BusinessException;
import com.billing.platform.event.BusinessEventId;
import com.billing.platform.idempotency.IdempotencyKey;
import com.billing.platform.idempotency.IdempotencyRequest;
import com.billing.platform.idempotency.IdempotencyService;
import com.billing.trade.audit.TradeAuditService;
import com.billing.trade.cost.CostMath;
import com.billing.trade.domain.Quantity;
import com.billing.trade.domain.TradeAmount;
import com.billing.trade.domain.TradeDocument;
import com.billing.trade.domain.TradeDocumentLine;
import com.billing.trade.domain.TradeDocumentStatus;
import com.billing.trade.domain.TradeDocumentSubtype;
import com.billing.trade.domain.TradeDocumentType;
import com.billing.trade.domain.UnitPrice;
import com.billing.trade.repository.TradeDocumentRepository;
import com.billing.trade.repository.TradeInventoryOperationRepository;
import com.billing.trade.repository.TradeMasterDataRepository;
import com.billing.trade.repository.TradePeriodRepository;
import com.billing.trade.repository.TradeQualityRepository;
import com.billing.trade.security.TradeAuthorizationService;
import com.billing.trade.security.TradeModule;
import com.billing.trade.security.TradeOperation;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 统一库存作业：调拨（在途/部分调入）、领料/退料、报损。
 *
 * <p>母单是 biz_document；实际移动由正式子单据（调拨/其他出入库）完成，
 * 进度和每次移动写入 biz_inventory_progress / biz_inventory_move。
 */
public final class TradeInventoryOperationService {

    public static final String TRANSIT_WAREHOUSE_CODE = "SYS-TRANSIT";

    private final TradeDocumentService documentService;
    private final TradeDocumentRepository documents;
    private final TradeStockTransferService transferService;
    private final TradeCostService costs;
    private final TradeMasterDataRepository master;
    private final TradeInventoryOperationRepository operations;
    private final TradeQualityRepository qualities;
    private final TradePeriodRepository periods;
    private final TradeAuthorizationService authorization;
    private final TradeAuditService audit;
    private final IdempotencyService idempotency;
    private final TxManager transactions;

    public TradeInventoryOperationService(TradeDocumentService documentService,
                                          TradeDocumentRepository documents,
                                          TradeStockTransferService transferService,
                                          TradeCostService costs,
                                          TradeMasterDataRepository master,
                                          TradeInventoryOperationRepository operations,
                                          TradeQualityRepository qualities,
                                          TradePeriodRepository periods,
                                          TradeAuthorizationService authorization,
                                          TradeAuditService audit,
                                          IdempotencyService idempotency,
                                          TxManager transactions) {
        this.documentService = Objects.requireNonNull(documentService);
        this.documents = Objects.requireNonNull(documents);
        this.transferService = Objects.requireNonNull(transferService);
        this.costs = Objects.requireNonNull(costs);
        this.master = Objects.requireNonNull(master);
        this.operations = Objects.requireNonNull(operations);
        this.qualities = Objects.requireNonNull(qualities);
        this.periods = Objects.requireNonNull(periods);
        this.authorization = Objects.requireNonNull(authorization);
        this.audit = Objects.requireNonNull(audit);
        this.idempotency = Objects.requireNonNull(idempotency);
        this.transactions = Objects.requireNonNull(transactions);
    }

    public record MoveLine(long parentLineId, Quantity quantity) {
    }

    // =====================================================================
    // 调拨
    // =====================================================================

    public long createTransfer(long operatorId, long sourceWarehouseId, long targetWarehouseId,
                               LocalDate date, List<TradeDocumentCommands.Line> lines,
                               String remark, String idempotencyKey) {
        if (sourceWarehouseId == targetWarehouseId) {
            throw new BusinessException("调拨来源仓库与目标仓库不能相同。");
        }
        master.findWarehouseById(sourceWarehouseId)
                .filter(w -> "ACTIVE".equals(w.status()))
                .orElseThrow(() -> new BusinessException("来源仓库不存在或已停用。"));
        master.findWarehouseById(targetWarehouseId)
                .filter(w -> "ACTIVE".equals(w.status()))
                .orElseThrow(() -> new BusinessException("目标仓库不存在或已停用。"));
        TradeDocumentCommands.Create command = new TradeDocumentCommands.Create(
                TradeDocumentType.TRANSFER, TradeDocumentSubtype.TRANSFER_SAME_PRICE,
                date, null, sourceWarehouseId, null,
                remark == null || remark.isBlank() ? "仓库调拨" : remark.strip(), lines);
        long result = transactions.inTransaction(() -> {
            long id = documentService.createDraft(operatorId, command,
                    idempotencyKey + ".document");
            documents.setTargetWarehouse(id, targetWarehouseId);
            return id;
        });
        return result;
    }

    public List<TradeDocument> search(long operatorId, TradeDocumentType type, String status,
                                      boolean excludeSourced, int offset, int limit) {
        authorization.require(operatorId, TradeModule.INVENTORY, TradeOperation.BROWSE);
        return documents.searchInventory(type, status, excludeSourced, offset, limit);
    }

    public long count(long operatorId, TradeDocumentType type, String status,
                      boolean excludeSourced) {
        authorization.require(operatorId, TradeModule.INVENTORY, TradeOperation.BROWSE);
        return documents.countInventory(type, status, excludeSourced);
    }

    public TradeDocument requireVisible(long operatorId, long documentId) {
        authorization.require(operatorId, TradeModule.INVENTORY, TradeOperation.BROWSE);
        return require(documentId);
    }

    /** 通用库存作业审核：制单人/提交人不能自审。 */
    public void approveOperation(long documentId, long operatorId, String key) {
        TradeDocument doc = require(documentId);
        Long submitted = documents.submittedOperator(documentId);
        if (operatorId == doc.operatorId() || (submitted != null && operatorId == submitted)) {
            throw new BusinessException("库存作业审核人不能与制单人/提交人相同。");
        }
        documentService.approve(documentId, operatorId, key);
    }

    public TradeInventoryOperationRepository.Progress progress(long documentLineId) {
        return operations.progress(documentLineId).orElse(
                new TradeInventoryOperationRepository.Progress(documentLineId, 0, 0, 0, 0, 0, 0, 0));
    }

    public List<TradeInventoryOperationRepository.Move> moves(long documentId) {
        return operations.moves(documentId);
    }

    public void submitTransfer(long documentId, long operatorId, String key) {
        documentService.submit(documentId, operatorId, key);
    }

    public void approveTransfer(long documentId, long operatorId, String key) {
        TradeDocument doc = require(documentId);
        if (doc.status() != TradeDocumentStatus.SUBMITTED) {
            throw new BusinessException("只有已提交调拨单可以审核。");
        }
        Long submitted = documents.submittedOperator(documentId);
        if (operatorId == doc.operatorId() || (submitted != null && operatorId == submitted)) {
            throw new BusinessException("调拨审核人不能与制单人/提交人相同。");
        }
        documentService.approve(documentId, operatorId, key);
    }

    /** 调出：来源仓 -> 在途仓；可多次部分调出。 */
    public void ship(long documentId, long operatorId, List<MoveLine> lines, String key) {
        TradeDocument parent = requireTransferApproved(documentId);
        long transit = transitWarehouseId();
        idempotency.execute(IdempotencyRequest.of(
                IdempotencyKey.of("trade.transfer.ship", key), "transfer.ship",
                "document=" + documentId + ";lines=" + lines), () -> transactions.inTransaction(() -> {
            for (MoveLine requested : lines) {
                TradeDocumentLine line = parentLine(parent, requested.parentLineId());
                var progress = operations.ensureProgress(line.id());
                long remaining = line.quantityScaled() - progress.shippedScaled();
                if (requested.quantity().toScaled() > remaining) {
                    throw new BusinessException("调出数量超过母单剩余数量。");
                }
                long child = transferService.transfer(operatorId, parent.warehouseId(), transit,
                        parent.documentDate(),
                        List.of(new TradeDocumentCommands.Line(line.skuId(), line.unitId(),
                                line.conversionNumerator(), line.conversionDenominator(),
                                requested.quantity(), UnitPrice.ZERO, 0, "调拨调出",
                                line.id())), key + ".child." + line.id());
                documents.setSourceDocument(child, parent.id());
                long cost = childCost(child, requested.quantity().toScaled());
                long childLine = documents.lines(child).get(0).id();
                operations.insertMove(parent.id(), line.id(), "SHIP",
                        requested.quantity().toScaled(), cost, child, childLine, null,
                        parent.businessEventId());
                operations.addShipped(line.id(), requested.quantity().toScaled(), cost);
            }
            return "document:" + documentId;
        }));
    }

    /** 调入：在途仓 -> 目标仓；可多次部分调入。 */
    public void receive(long documentId, long operatorId, List<MoveLine> lines, String key) {
        TradeDocument parent = requireTransferApproved(documentId);
        long transit = transitWarehouseId();
        idempotency.execute(IdempotencyRequest.of(
                IdempotencyKey.of("trade.transfer.receive", key), "transfer.receive",
                "document=" + documentId + ";lines=" + lines), () -> transactions.inTransaction(() -> {
            for (MoveLine requested : lines) {
                TradeDocumentLine line = parentLine(parent, requested.parentLineId());
                var progress = operations.ensureProgress(line.id());
                long inTransit = progress.shippedScaled() - progress.receivedScaled();
                if (requested.quantity().toScaled() > inTransit) {
                    throw new BusinessException("调入数量超过在途数量。");
                }
                long child = transferService.transfer(operatorId, transit,
                        documents.targetWarehouseId(parent.id()), parent.documentDate(),
                        List.of(new TradeDocumentCommands.Line(line.skuId(), line.unitId(),
                                line.conversionNumerator(), line.conversionDenominator(),
                                requested.quantity(), UnitPrice.ZERO, 0, "调拨调入",
                                line.id())), key + ".child." + line.id());
                documents.setSourceDocument(child, parent.id());
                long cost = childCost(child, requested.quantity().toScaled());
                long childLine = documents.lines(child).get(0).id();
                operations.insertMove(parent.id(), line.id(), "RECEIVE",
                        requested.quantity().toScaled(), cost, child, childLine, null,
                        parent.businessEventId());
                operations.addReceived(line.id(), requested.quantity().toScaled(), cost);
            }
            completeTransferIfDone(parent, operatorId);
            return "document:" + documentId;
        }));
    }

    /** 调拨冲正：先反向调入，再反向调出，最后母单 VOID。 */
    public void reverseTransfer(long documentId, long operatorId, String reason, String key) {
        if (reason == null || reason.isBlank()) {
            throw new BusinessException("调拨冲正必须填写原因。");
        }
        idempotency.execute(IdempotencyRequest.of(
                IdempotencyKey.of("trade.transfer.reverse", key), "transfer.reverse",
                "document=" + documentId + ";reason=" + reason), () -> transactions.inTransaction(() -> {
            TradeDocument parent = require(documentId);
            if (parent.status() != TradeDocumentStatus.POSTED
                    && parent.status() != TradeDocumentStatus.APPROVED) {
                throw new BusinessException("只有已审核/已完成调拨单可以冲正。");
            }
            List<TradeInventoryOperationRepository.Move> moves = operations.moves(documentId);
            moves.sort(Comparator.comparingLong(TradeInventoryOperationRepository.Move::id).reversed());
            for (var move : moves) {
                if ("RECEIVE".equals(move.moveType())) {
                    documentService.voidPosted(move.childDocumentId(), operatorId, reason,
                            key + ".reverse." + move.id());
                }
            }
            for (var move : moves) {
                if ("SHIP".equals(move.moveType())) {
                    documentService.voidPosted(move.childDocumentId(), operatorId, reason,
                            key + ".reverse." + move.id());
                }
            }
            if (parent.status() == TradeDocumentStatus.POSTED) {
                markVoided(parent, operatorId, reason, "调拨冲正");
            } else {
                markApprovedVoided(parent, operatorId, reason, "调拨取消");
            }
            return "document:" + documentId;
        }));
    }

    // =====================================================================
    // 领料/退料
    // =====================================================================

    public long createMaterialRequest(long operatorId, long warehouseId, LocalDate date,
                                      String department, String project, String purpose,
                                      List<TradeDocumentCommands.Line> lines,
                                      String idempotencyKey) {
        TradeDocumentCommands.Create command = new TradeDocumentCommands.Create(
                TradeDocumentType.MATERIAL_ISSUE, TradeDocumentSubtype.MATERIAL_ISSUE,
                date, null, warehouseId, null, "内部领料", lines);
        return transactions.inTransaction(() -> {
            long id = documentService.createDraft(operatorId, command, idempotencyKey);
            documents.setInventoryMetadata(id, department, project, purpose);
            return id;
        });
    }

    public void submitMaterial(long documentId, long operatorId, String key) {
        documentService.submit(documentId, operatorId, key);
    }

    public void approveMaterial(long documentId, long operatorId, String key) {
        TradeDocument doc = requireMaterialApproved(documentId);
        Long submitted = documents.submittedOperator(documentId);
        if (operatorId == doc.operatorId() || (submitted != null && operatorId == submitted)) {
            throw new BusinessException("领料审核人不能与制单人/提交人相同。");
        }
        documentService.approve(documentId, operatorId, key);
    }

    public void issue(long documentId, long operatorId, List<MoveLine> lines, String key) {
        TradeDocument parent = requireMaterialExecutable(documentId);
        idempotency.execute(IdempotencyRequest.of(
                IdempotencyKey.of("trade.material.issue", key), "material.issue",
                "document=" + documentId + ";lines=" + lines), () -> transactions.inTransaction(() -> {
            for (MoveLine requested : lines) {
                TradeDocumentLine line = parentLine(parent, requested.parentLineId());
                var progress = operations.ensureProgress(line.id());
                long remaining = line.quantityScaled() - progress.issuedScaled();
                if (requested.quantity().toScaled() > remaining) {
                    throw new BusinessException("发料数量超过批准剩余数量。");
                }
                long child = otherDocument(operatorId, TradeDocumentType.OTHER_ISSUE,
                        parent.warehouseId(), parent, line, requested.quantity(), UnitPrice.ZERO,
                        "领料发料", key + ".issue." + line.id());
                long cost = childCost(child, requested.quantity().toScaled());
                long childLine = documents.lines(child).get(0).id();
                operations.insertMove(parent.id(), line.id(), "ISSUE",
                        requested.quantity().toScaled(), cost, child, childLine, null,
                        parent.businessEventId());
                operations.addIssued(line.id(), requested.quantity().toScaled());
            }
            completeMaterialIfDone(parent, operatorId);
            return "document:" + documentId;
        }));
    }

    public void returnMaterial(long documentId, long operatorId, List<MoveLine> lines,
                               String reason, String key) {
        TradeDocument parent = requireMaterial(documentId);
        if (reason == null || reason.isBlank()) {
            throw new BusinessException("退料必须填写原因。");
        }
        idempotency.execute(IdempotencyRequest.of(
                IdempotencyKey.of("trade.material.return", key), "material.return",
                "document=" + documentId + ";reason=" + reason + ";lines=" + lines),
                () -> transactions.inTransaction(() -> {
            for (MoveLine requested : lines) {
                TradeDocumentLine line = parentLine(parent, requested.parentLineId());
                var progress = operations.ensureProgress(line.id());
                long returnable = progress.issuedScaled() - progress.returnedScaled();
                if (requested.quantity().toScaled() > returnable) {
                    throw new BusinessException("退料数量超过已发料剩余数量。");
                }
                long issueCost = issuedCost(parent.id(), line.id());
                long unitCost = issueCost <= 0 || progress.issuedScaled() <= 0
                        ? 0 : CostMath.unitCostScaled(issueCost, progress.issuedScaled());
                long child = otherDocument(operatorId, TradeDocumentType.OTHER_RECEIPT,
                        parent.warehouseId(), parent, line, requested.quantity(),
                        UnitPrice.ofScaled(unitCost), "领料退料", key + ".return." + line.id());
                long cost = childCost(child, requested.quantity().toScaled());
                long childLine = documents.lines(child).get(0).id();
                operations.insertMove(parent.id(), line.id(), "RETURN",
                        requested.quantity().toScaled(), cost, child, childLine, null,
                        parent.businessEventId());
                operations.addReturned(line.id(), requested.quantity().toScaled());
            }
            return "document:" + documentId;
        }));
    }

    // =====================================================================
    // 报损
    // =====================================================================

    public long createScrap(long operatorId, long warehouseId, LocalDate date,
                            List<TradeDocumentCommands.Line> lines, Long qualityId,
                            String reason, String key) {
        if (reason == null || reason.isBlank()) {
            throw new BusinessException("报损必须填写原因。");
        }
        if (qualityId != null) {
            var quality = qualities.find(qualityId)
                    .orElseThrow(() -> new BusinessException("质量记录不存在。"));
            if (quality.currentWarehouseId() != warehouseId) {
                throw new BusinessException("报损仓库必须等于质量记录当前仓。");
            }
            if (operations.qualityScrapDocument(qualityId).isPresent()) {
                throw new BusinessException("该质量记录已经报损。");
            }
        }
        TradeDocumentCommands.Create command = new TradeDocumentCommands.Create(
                TradeDocumentType.DAMAGE, TradeDocumentSubtype.DAMAGE, date, null,
                warehouseId, null, reason.strip(), lines);
        return transactions.inTransaction(() -> {
            long id = documentService.createDraft(operatorId, command, key);
            if (qualityId != null) {
                documents.setSourceDocument(id, qualities.find(qualityId).orElseThrow()
                        .returnDocumentId());
            }
            return id;
        });
    }

    public void submitScrap(long documentId, long operatorId, String key) {
        documentService.submit(documentId, operatorId, key);
    }

    public void approveScrap(long documentId, long operatorId, String key) {
        TradeDocument doc = requireScrap(documentId);
        Long submitted = documents.submittedOperator(documentId);
        if (operatorId == doc.operatorId() || (submitted != null && operatorId == submitted)) {
            throw new BusinessException("报损审核人不能与制单人/提交人相同。");
        }
        documentService.approve(documentId, operatorId, key);
    }

    public void postScrap(long documentId, long operatorId, Long qualityId, String key) {
        requireScrap(documentId);
        transactions.inTransaction(() -> {
            documentService.post(documentId, operatorId, key);
            TradeDocument posted = require(documentId);
            for (TradeDocumentLine line : docsLines(documentId)) {
                long cost = lineCost(documentId, line.id());
                operations.ensureProgress(line.id());
                operations.addScrapped(line.id(), line.quantityScaled());
                operations.insertMove(documentId, line.id(), "SCRAP",
                        line.quantityScaled(), cost, documentId, line.id(), qualityId,
                        posted.businessEventId());
            }
            if (qualityId != null) {
                operations.insertQualityScrap(qualityId, documentId,
                        posted.totalQuantityScaled());
            }
            return null;
        });
    }

    public void voidScrap(long documentId, long operatorId, String reason, String key) {
        transactions.inTransaction(() -> {
            documentService.voidPosted(documentId, operatorId, reason, key);
            operations.voidQualityScrap(documentId);
            return null;
        });
    }

    // =====================================================================
    // 内部工具
    // =====================================================================

    private TradeDocument require(long documentId) {
        return documents.find(documentId)
                .orElseThrow(() -> new BusinessException("库存作业单不存在。"));
    }

    private TradeDocument requireTransferApproved(long id) {
        TradeDocument doc = require(id);
        if (doc.documentType() != TradeDocumentType.TRANSFER) {
            throw new BusinessException("不是调拨单。");
        }
        if (doc.status() != TradeDocumentStatus.APPROVED
                && doc.status() != TradeDocumentStatus.POSTED) {
            throw new BusinessException("调拨单必须已审核。");
        }
        if (!periods.isOpen(doc.documentDate())) {
            throw new BusinessException("调拨日期所在期间未开放。");
        }
        return doc;
    }

    private TradeDocument requireMaterial(long id) {
        TradeDocument doc = require(id);
        if (doc.documentType() != TradeDocumentType.MATERIAL_ISSUE) {
            throw new BusinessException("不是领料单。");
        }
        return doc;
    }

    private TradeDocument requireMaterialExecutable(long id) {
        TradeDocument doc = requireMaterial(id);
        if (doc.status() != TradeDocumentStatus.APPROVED
                && doc.status() != TradeDocumentStatus.POSTED) {
            throw new BusinessException("领料单必须已审核。");
        }
        if (!periods.isOpen(doc.documentDate())) {
            throw new BusinessException("领料日期所在期间未开放。");
        }
        return doc;
    }

    private TradeDocument requireMaterialApproved(long id) {
        TradeDocument doc = requireMaterial(id);
        if (doc.status() != TradeDocumentStatus.SUBMITTED) {
            throw new BusinessException("只有已提交领料单可以审核。");
        }
        return doc;
    }

    private TradeDocument requireScrap(long id) {
        TradeDocument doc = require(id);
        if (doc.documentType() != TradeDocumentType.DAMAGE) {
            throw new BusinessException("不是报损单。");
        }
        return doc;
    }

    private TradeDocumentLine parentLine(TradeDocument parent, long lineId) {
        return parent.lines().stream().filter(line -> line.id() == lineId).findFirst()
                .orElseThrow(() -> new BusinessException("母单行不存在。"));
    }

    private long transitWarehouseId() {
        return master.findWarehouseByCode(TRANSIT_WAREHOUSE_CODE)
                .filter(w -> "ACTIVE".equals(w.status()))
                .orElseThrow(() -> new BusinessException("调拨在途仓不存在或已停用。"))
                .id();
    }

    private long otherDocument(long operatorId, TradeDocumentType type, long warehouseId,
                               TradeDocument parent, TradeDocumentLine line, Quantity quantity,
                               UnitPrice price, String description, String key) {
        TradeDocumentCommands.Create command = new TradeDocumentCommands.Create(
                type, type == TradeDocumentType.OTHER_ISSUE
                        ? TradeDocumentSubtype.OTHER_ISSUE : TradeDocumentSubtype.OTHER_RECEIPT,
                parent.documentDate(), null, warehouseId, parent.id(), description,
                List.of(new TradeDocumentCommands.Line(line.skuId(), line.unitId(),
                        line.conversionNumerator(), line.conversionDenominator(), quantity,
                        price, 0, description, line.id())));
        long id = documentService.createDraft(operatorId, command, key + ".create");
        documents.setSourceDocument(id, parent.id());
        documentService.submit(id, operatorId, key + ".submit");
        documentService.approve(id, operatorId, key + ".approve");
        documentService.post(id, operatorId, key + ".post");
        return id;
    }

    private long childCost(long childDocumentId, long quantity) {
        return costs.entriesForDocument(childDocumentId).stream()
                .filter(e -> "OUT".equals(e.direction()))
                .mapToLong(com.billing.trade.repository.TradeCostRepository.Entry::amountMinor)
                .findFirst().orElse(0L);
    }

    private long lineCost(long documentId, long lineId) {
        return costs.entriesForDocument(documentId).stream()
                .filter(e -> e.documentLineId() == lineId && "OUT".equals(e.direction()))
                .mapToLong(com.billing.trade.repository.TradeCostRepository.Entry::amountMinor)
                .findFirst().orElse(0L);
    }

    private long issuedCost(long parentDocumentId, long parentLineId) {
        return operations.moves(parentDocumentId).stream()
                .filter(m -> m.parentLineId() == parentLineId && "ISSUE".equals(m.moveType()))
                .mapToLong(m -> m.costMinor()).sum();
    }

    private List<TradeDocumentLine> docsLines(long documentId) {
        return documents.lines(documentId);
    }

    private void completeTransferIfDone(TradeDocument parent, long operatorId) {
        boolean done = parent.lines().stream().allMatch(line -> {
            var p = operations.progress(line.id()).orElse(null);
            return p != null && p.receivedScaled() == line.quantityScaled();
        });
        if (done && parent.status() == TradeDocumentStatus.APPROVED) {
            markPosted(parent, operatorId, "调拨完成");
        }
    }

    private void completeMaterialIfDone(TradeDocument parent, long operatorId) {
        boolean done = parent.lines().stream().allMatch(line -> {
            var p = operations.progress(line.id()).orElse(null);
            return p != null && p.issuedScaled() == line.quantityScaled();
        });
        if (done && parent.status() == TradeDocumentStatus.APPROVED) {
            markPosted(parent, operatorId, "领料完成");
        }
    }

    private void markPosted(TradeDocument parent, long operatorId, String action) {
        TradeDocument doc = require(parent.id());
        String actor = "operator:" + operatorId;
        BusinessEventId event = audit.beginEvent(actor, action, "trade.inventory",
                doc.documentType().name(), Long.toString(doc.id()), null, null,
                Map.of("documentNo", doc.documentNo()));
        documents.markPosted(doc.id(), doc.version(), operatorId, event.value(),
                doc.documentDate());
        documents.insertHistory(doc.id(), TradeDocumentStatus.APPROVED,
                TradeDocumentStatus.POSTED, "COMPLETE", operatorId, null, event.value());
        audit.recordAuditForEvent(event, actor, action, "trade.inventory",
                doc.documentType().name(), Long.toString(doc.id()), null, null,
                "SUCCESS", null, Map.of("documentNo", doc.documentNo()));
    }

    private void markVoided(TradeDocument parent, long operatorId, String reason, String action) {
        TradeDocument doc = require(parent.id());
        String actor = "operator:" + operatorId;
        BusinessEventId event = audit.beginEvent(actor, action, "trade.inventory",
                doc.documentType().name(), Long.toString(doc.id()), null, null,
                Map.of("documentNo", doc.documentNo(), "reason", reason));
        documents.markVoided(doc.id(), doc.version(), operatorId, reason, event.value());
        documents.insertHistory(doc.id(), TradeDocumentStatus.POSTED,
                TradeDocumentStatus.VOIDED, "VOID", operatorId, reason, event.value());
        audit.recordAuditForEvent(event, actor, action, "trade.inventory",
                doc.documentType().name(), Long.toString(doc.id()), null, null,
                "SUCCESS", reason, Map.of("documentNo", doc.documentNo()));
    }

    private void markApprovedVoided(TradeDocument parent, long operatorId, String reason,
                                    String action) {
        TradeDocument doc = require(parent.id());
        String actor = "operator:" + operatorId;
        BusinessEventId event = audit.beginEvent(actor, action, "trade.inventory",
                doc.documentType().name(), Long.toString(doc.id()), null, null,
                Map.of("documentNo", doc.documentNo(), "reason", reason));
        documents.markApprovedVoided(doc.id(), doc.version(), operatorId, reason, event.value());
        documents.insertHistory(doc.id(), TradeDocumentStatus.APPROVED,
                TradeDocumentStatus.VOIDED, "VOID", operatorId, reason, event.value());
        audit.recordAuditForEvent(event, actor, action, "trade.inventory",
                doc.documentType().name(), Long.toString(doc.id()), null, null,
                "SUCCESS", reason, Map.of("documentNo", doc.documentNo()));
    }
}
