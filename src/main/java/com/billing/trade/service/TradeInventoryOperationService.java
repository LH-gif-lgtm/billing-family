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
import com.billing.trade.security.InventoryAction;
import com.billing.trade.security.TradeAccessDeniedException;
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
    private final TradeStocktakeService stocktakeService;
    private final TradeInventoryAccessService access;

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
                                          TxManager transactions,
                                          TradeStocktakeService stocktakeService,
                                          TradeInventoryAccessService access) {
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
        this.stocktakeService = Objects.requireNonNull(stocktakeService);
        this.access = access;
    }

    /** A missing session-bound access service is a hard denial, never an implicit grant. */
    private TradeInventoryAccessService access() {
        if (access == null) {
            throw new TradeAccessDeniedException("库存作业需要有效的当前登录会话和细粒度库存权限。");
        }
        return access;
    }

    public record MoveLine(long parentLineId, Quantity quantity) {
    }

    // =====================================================================
    // 调拨
    // =====================================================================

    public long createTransfer(long operatorId, long sourceWarehouseId, long targetWarehouseId,
                               LocalDate date, List<TradeDocumentCommands.Line> lines,
                               String remark, String idempotencyKey) {
        access().require(operatorId, InventoryAction.TRANSFER_CREATE, sourceWarehouseId);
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
        return access().readStable(operatorId, () -> {
            requireInventoryDocumentType(type);
            requireInventoryReadScope(operatorId);
            return documents.searchInventory(operatorId, type, status, excludeSourced, offset, limit);
        });
    }

    public long count(long operatorId, TradeDocumentType type, String status,
                      boolean excludeSourced) {
        return access().readStable(operatorId, () -> {
            requireInventoryDocumentType(type);
            requireInventoryReadScope(operatorId);
            return documents.countInventory(operatorId, type, status, excludeSourced);
        });
    }

    public TradeDocument requireVisible(long operatorId, long documentId) {
        return access().readStable(operatorId, () -> requireVisibleDocument(operatorId, documentId));
    }

    public List<TradeDocumentLine> visibleLines(long operatorId, long documentId) {
        return access().readStable(operatorId, () -> {
            requireVisibleDocument(operatorId, documentId);
            return documents.lines(documentId);
        });
    }

    public Long visibleOrderId(long operatorId, long documentId) {
        return access().readStable(operatorId, () -> {
            requireVisibleDocument(operatorId, documentId);
            return documents.orderId(documentId);
        });
    }

    public Long visibleSourceQualityId(long operatorId, long documentId) {
        return access().readStable(operatorId, () -> {
            requireVisibleDocument(operatorId, documentId);
            return documents.sourceQualityId(documentId);
        });
    }

    private TradeDocument requireVisibleDocument(long operatorId, long documentId) {
        List<Long> scope = requireInventoryReadScope(operatorId);
        TradeDocument doc = documents.find(documentId).orElseThrow(
                () -> new TradeAccessDeniedException("没有获准查看该库存单据。"));
        if (doc.documentType().module() != TradeModule.INVENTORY) {
            authorization.require(operatorId, doc.documentType().module(), TradeOperation.BROWSE);
        }
        Long target = documents.targetWarehouseId(documentId);
        if (doc.documentType() == TradeDocumentType.TRANSFER && doc.sourceDocumentId() != null) {
            TradeDocument parent = require(doc.sourceDocumentId());
            Long parentTarget = documents.targetWarehouseId(parent.id());
            if (scope.contains(parent.warehouseId()) && scope.contains(parentTarget)) {
                return doc;
            }
            throw new TradeAccessDeniedException("没有获准查看调拨单据的完整仓范围。");
        }
        if (doc.warehouseId() == null || !scope.contains(doc.warehouseId())
                || (target != null && !scope.contains(target))) {
            throw new TradeAccessDeniedException("没有获准查看该库存单据。");
        }
        if ((doc.documentSubtype() == TradeDocumentSubtype.PURCHASE_RETURN
                || doc.documentSubtype() == TradeDocumentSubtype.SALE_RETURN)
                && doc.sourceDocumentId() != null
                && documents.find(doc.sourceDocumentId())
                        .filter(source -> source.warehouseId() != null
                                && scope.contains(source.warehouseId())).isEmpty()) {
            throw new TradeAccessDeniedException("没有获准查看退货单据的完整仓范围。");
        }
        return doc;
    }

    private static void requireInventoryDocumentType(TradeDocumentType type) {
        if (type == null || switch (type) {
            case TRANSFER, MATERIAL_ISSUE, DAMAGE, STOCKTAKE -> false;
            default -> true;
        }) {
            throw new TradeAccessDeniedException("库存作业列表只允许查询库存作业类型。");
        }
    }

    private List<Long> requireInventoryReadScope(long operatorId) {
        List<Long> scope = access().visibleWarehouseIds(operatorId, InventoryAction.DETAIL);
        if (scope.isEmpty()) {
            throw new TradeAccessDeniedException("没有获准查看库存单据的仓库。");
        }
        return scope;
    }

    /** 通用库存作业审核：制单人/提交人不能自审，且按单据类型走对应动作权限。 */
    public void approveOperation(long documentId, long operatorId, String key) {
        TradeDocument doc = require(documentId);
        switch (doc.documentType()) {
            case TRANSFER -> approveTransfer(documentId, operatorId, key);
            case MATERIAL_ISSUE -> approveMaterial(documentId, operatorId, key);
            case DAMAGE -> approveScrap(documentId, operatorId, key);
            case STOCKTAKE -> {
                access().require(operatorId, InventoryAction.STOCKTAKE_APPROVE,
                        doc.warehouseId());
                Long submitted = documents.submittedOperator(documentId);
                if (operatorId == doc.operatorId()
                        || (submitted != null && operatorId == submitted)) {
                    throw new BusinessException("盘点审核人不能与制单人/提交人相同。");
                }
                documentService.approve(documentId, operatorId, key);
            }
            default -> throw new BusinessException("该库存单据类型不支持统一审核入口。");
        }
    }

    public TradeInventoryOperationRepository.Progress progress(long operatorId, long documentLineId) {
        return access().readStable(operatorId, () -> {
            var line = documents.line(documentLineId).orElseThrow(
                    () -> new TradeAccessDeniedException("该库存明细不可见。"));
            var doc = requireVisibleDocument(operatorId, line.documentId());
            var result = progressInternal(documentLineId);
            return movementCostsVisible(operatorId, doc) ? result
                    : new TradeInventoryOperationRepository.Progress(documentLineId,
                            result.shippedScaled(), result.receivedScaled(), result.issuedScaled(),
                            result.returnedScaled(), result.scrappedScaled(), 0L, result.version());
        });
    }

    public List<TradeInventoryOperationRepository.Move> moves(long operatorId, long documentId) {
        return movementPreview(operatorId, documentId).moves();
    }

    public MovementPreview movementPreview(long operatorId, long documentId) {
        return access().readStable(operatorId, () -> {
            var doc = requireVisibleDocument(operatorId, documentId);
            requireMovementScope(operatorId, doc, InventoryAction.LEDGER);
            boolean costs = movementCostsVisible(operatorId, doc);
            var moves = operations.moves(documentId);
            return new MovementPreview(costs, costs ? List.copyOf(moves) : moves.stream()
                    .map(m -> new TradeInventoryOperationRepository.Move(m.id(), m.parentDocumentId(),
                            m.parentLineId(), m.moveType(), m.quantityScaled(), 0L,
                            m.childDocumentId(), m.childLineId(), m.sourceQualityId(),
                            m.businessEventId(), m.createdAt())).toList());
        });
    }

    public record MovementPreview(boolean costsVisible,
                                  List<TradeInventoryOperationRepository.Move> moves) {}

    public List<com.billing.trade.audit.TradeAuditEvent> visibleHistory(long operatorId, long documentId) {
        return access().readStable(operatorId, () -> {
            var doc = requireVisibleDocument(operatorId, documentId);
            return audit.history(doc.documentType().name(), Long.toString(documentId));
        });
    }

    private boolean movementCostsVisible(long operatorId, TradeDocument doc) {
        if (!access().can(operatorId, InventoryAction.COST)) return false;
        var scope = access().visibleWarehouseIds(operatorId, InventoryAction.COST);
        return scope.containsAll(movementWarehouses(doc));
    }

    private void requireMovementScope(long operatorId, TradeDocument doc, InventoryAction action) {
        if (!access().visibleWarehouseIds(operatorId, action).containsAll(movementWarehouses(doc))) {
            throw new TradeAccessDeniedException("未获得库存流水对应的完整仓范围。");
        }
    }

    private List<Long> movementWarehouses(TradeDocument doc) {
        if (doc.documentType() == TradeDocumentType.TRANSFER && doc.sourceDocumentId() != null) {
            doc = require(doc.sourceDocumentId());
        }
        Long source = doc.warehouseId();
        Long target = documents.targetWarehouseId(doc.id());
        if (source == null || (doc.documentType() == TradeDocumentType.TRANSFER && target == null)) {
            throw new TradeAccessDeniedException("库存单据仓范围不完整。");
        }
        return target == null ? List.of(source) : List.of(source, target);
    }

    private TradeInventoryOperationRepository.Progress progressInternal(long documentLineId) {
        return operations.progress(documentLineId).orElse(
                new TradeInventoryOperationRepository.Progress(documentLineId, 0, 0, 0, 0, 0, 0, 0));
    }

    public void submitTransfer(long documentId, long operatorId, String key) {
        TradeDocument doc = require(documentId);
        access().require(operatorId, InventoryAction.TRANSFER_SUBMIT, doc.warehouseId());
        documentService.submit(documentId, operatorId, key);
    }

    public void approveTransfer(long documentId, long operatorId, String key) {
        TradeDocument doc = require(documentId);
        access().require(operatorId, InventoryAction.TRANSFER_APPROVE, doc.warehouseId());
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
        access().require(operatorId, InventoryAction.TRANSFER_EXECUTE, parent.warehouseId());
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
                long child = transferService.transferForInventory(operatorId, parent.warehouseId(), transit,
                        parent.documentDate(),
                        List.of(new TradeDocumentCommands.Line(line.skuId(), line.unitId(),
                                line.conversionNumerator(), line.conversionDenominator(),
                                requested.quantity(), UnitPrice.ZERO, 0, "调拨调出",
                                line.id())), parent.id(), key + ".child." + line.id());
                long cost = childCost(child, "OUT");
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
        Long target = documents.targetWarehouseId(documentId);
        if (target == null) {
            throw new BusinessException("调拨单缺少目标仓库。");
        }
        access().require(operatorId, InventoryAction.TRANSFER_EXECUTE, target);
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
                long child = transferService.transferForInventory(operatorId, transit,
                        documents.targetWarehouseId(parent.id()), parent.documentDate(),
                        List.of(new TradeDocumentCommands.Line(line.skuId(), line.unitId(),
                                line.conversionNumerator(), line.conversionDenominator(),
                                requested.quantity(), UnitPrice.ZERO, 0, "调拨调入",
                                line.id())), parent.id(), key + ".child." + line.id());
                long cost = childCost(child, "OUT");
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
        TradeDocument preflight = require(documentId);
        Long target = documents.targetWarehouseId(documentId);
        access().require(operatorId, InventoryAction.TRANSFER_REVERSE,
                preflight.warehouseId(), target == null ? preflight.warehouseId() : target);
        if (reason == null || reason.isBlank()) {
            throw new BusinessException("调拨冲正必须填写原因。");
        }
        idempotency.execute(IdempotencyRequest.of(
                IdempotencyKey.of("trade.transfer.reverse", key), "transfer.reverse",
                "document=" + documentId + ";reason=" + reason), () -> transactions.inTransaction(() -> {
            authorization.require(operatorId, TradeModule.INVENTORY, TradeOperation.VOID);
            TradeDocument parent = require(documentId);
            if (parent.documentType() != TradeDocumentType.TRANSFER) {
                throw new BusinessException("不是调拨单，不能执行调拨冲正。");
            }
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
        access().require(operatorId, InventoryAction.MATERIAL_CREATE, warehouseId);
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
        TradeDocument doc = require(documentId);
        access().require(operatorId, InventoryAction.MATERIAL_CREATE, doc.warehouseId());
        documentService.submit(documentId, operatorId, key);
    }

    public void approveMaterial(long documentId, long operatorId, String key) {
        TradeDocument doc = requireMaterialApproved(documentId);
        access().require(operatorId, InventoryAction.MATERIAL_APPROVE, doc.warehouseId());
        Long submitted = documents.submittedOperator(documentId);
        if (operatorId == doc.operatorId() || (submitted != null && operatorId == submitted)) {
            throw new BusinessException("领料审核人不能与制单人/提交人相同。");
        }
        documentService.approve(documentId, operatorId, key);
    }

    public void issue(long documentId, long operatorId, List<MoveLine> lines, String key) {
        TradeDocument parent = requireMaterialExecutable(documentId);
        access().require(operatorId, InventoryAction.MATERIAL_ISSUE, parent.warehouseId());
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
                long cost = childCost(child, "OUT");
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
        access().require(operatorId, InventoryAction.MATERIAL_RETURN, parent.warehouseId());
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
                long cost = childCost(child, "IN");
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
        access().require(operatorId,
                qualityId == null ? InventoryAction.SCRAP_CREATE : InventoryAction.QUALITY_SCRAP,
                warehouseId);
        TradeDocumentCommands.Create command = new TradeDocumentCommands.Create(
                TradeDocumentType.DAMAGE, TradeDocumentSubtype.DAMAGE, date, null,
                warehouseId, null, reason.strip(), lines);
        var result = idempotency.execute(IdempotencyRequest.of(
                IdempotencyKey.of("trade.scrap.create", key), "scrap.create",
                "operator=" + operatorId + ";quality=" + qualityId + ";command=" + command), () -> transactions.inTransaction(() -> {
            authorization.require(operatorId, TradeModule.INVENTORY, TradeOperation.CREATE);
            long id = documentService.createDraft(operatorId, command, key + ".document");
            if (qualityId != null) {
                var quality = qualities.find(qualityId).orElseThrow(() -> new BusinessException("质量记录不存在。"));
                documents.bindSourceQuality(id, qualityId);
                documents.setSourceDocument(id, quality.returnDocumentId());
                documentService.validateScrapQuality(require(id));
            }
            return "document:" + id;
        }));
        return Long.parseLong(result.resultReference().substring("document:".length()));
    }

    public void submitScrap(long documentId, long operatorId, String key) {
        TradeDocument doc = requireScrap(documentId);
        access().require(operatorId, InventoryAction.SCRAP_CREATE, doc.warehouseId());
        documentService.submit(documentId, operatorId, key);
    }

    public void approveScrap(long documentId, long operatorId, String key) {
        TradeDocument doc = requireScrap(documentId);
        access().require(operatorId, InventoryAction.SCRAP_APPROVE, doc.warehouseId());
        Long submitted = documents.submittedOperator(documentId);
        if (operatorId == doc.operatorId() || (submitted != null && operatorId == submitted)) {
            throw new BusinessException("报损审核人不能与制单人/提交人相同。");
        }
        documentService.approve(documentId, operatorId, key);
    }

    public void postScrap(long documentId, long operatorId, Long qualityId, String key) {
        TradeDocument doc = requireScrap(documentId);
        access().require(operatorId, InventoryAction.SCRAP_POST, doc.warehouseId());
        if (qualityId != null) {
            access().require(operatorId, InventoryAction.QUALITY_SCRAP, doc.warehouseId());
        }
        if (!Objects.equals(qualityId, documents.sourceQualityId(documentId))) {
            throw new BusinessException("过账质量来源与创建时不一致，不能更换或取消来源。");
        }
        // All stock/cost/progress/allocation facts now belong to the shared idempotent posting.
        documentService.post(documentId, operatorId, key);
    }

    public long qualityScrapRemaining(long operatorId, long qualityId) {
        access().require(operatorId, InventoryAction.QUALITY_SCRAP);
        var quality = qualities.find(qualityId)
                .orElseThrow(() -> new BusinessException("质量记录不存在。"));
        long consumed = operations.activeScrappedQuantity(qualityId)
                + operations.pendingScrappedQuantity(qualityId, -1L);
        return Math.max(0L, quality.quantityScaled() - consumed);
    }

    public void voidScrap(long documentId, long operatorId, String reason, String key) {
        TradeDocument doc = requireScrap(documentId);
        access().require(operatorId, InventoryAction.SCRAP_REVERSE, doc.warehouseId());
        transactions.inTransaction(() -> {
            documentService.voidPosted(documentId, operatorId, reason, key);
            return null;
        });
    }

    public long createStocktake(long operatorId, long warehouseId, LocalDate date,
                                List<TradeStocktakeService.Count> counts, String key) {
        access().require(operatorId, InventoryAction.STOCKTAKE_CREATE, warehouseId);
        return stocktakeService.createDraft(operatorId, warehouseId, date, counts, key);
    }

    public void submitStocktake(long documentId, long operatorId, String key) {
        TradeDocument doc = require(documentId);
        access().require(operatorId, InventoryAction.STOCKTAKE_CREATE, doc.warehouseId());
        documentService.submit(documentId, operatorId, key);
    }

    public void approveStocktake(long documentId, long operatorId, String key) {
        TradeDocument doc = require(documentId);
        access().require(operatorId, InventoryAction.STOCKTAKE_APPROVE, doc.warehouseId());
        Long submitted = documents.submittedOperator(documentId);
        if (operatorId == doc.operatorId() || (submitted != null && operatorId == submitted)) {
            throw new BusinessException("盘点审核人不能与制单人/提交人相同。");
        }
        documentService.approve(documentId, operatorId, key);
    }

    public void postStocktake(long documentId, long operatorId, String key) {
        TradeDocument doc = require(documentId);
        access().require(operatorId, InventoryAction.STOCKTAKE_POST, doc.warehouseId());
        documentService.post(documentId, operatorId, key);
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
        documentService.approveInternal(id, operatorId, key + ".approve");
        documentService.post(id, operatorId, key + ".post");
        return id;
    }

    private long childCost(long childDocumentId, String direction) {
        var entries = costs.entriesForDocument(childDocumentId).stream()
                .filter(e -> direction.equals(e.direction()) && "READY".equals(e.status())).toList();
        if (entries.isEmpty()) {
            throw new BusinessException("库存移动缺少对应的有效成本分录，操作已取消。");
        }
        long total = 0L;
        for (var entry : entries) { total = Math.addExact(total, entry.amountMinor()); }
        return total;
    }

    private long issuedCost(long parentDocumentId, long parentLineId) {
        return operations.moves(parentDocumentId).stream()
                .filter(m -> m.parentLineId() == parentLineId && "ISSUE".equals(m.moveType()))
                .mapToLong(m -> m.costMinor()).sum();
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
