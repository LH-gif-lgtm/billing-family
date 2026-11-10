package com.billing.trade.service;

import com.billing.infra.BusinessException;
import com.billing.trade.audit.TradeAuditService;
import com.billing.trade.repository.TradeInventoryLedgerRepository;
import com.billing.trade.repository.TradeInventoryLedgerRepository.Filter;
import com.billing.trade.repository.TradeInventoryLedgerRepository.InventoryLedgerPage;
import com.billing.trade.repository.TradeInventoryLedgerRepository.InventoryLedgerRow;
import com.billing.trade.repository.TradeInventoryLedgerRepository.OverviewPage;
import com.billing.trade.repository.TradeInventoryLedgerRepository.OverviewRow;
import com.billing.trade.repository.TradeInventoryLedgerRepository.SkuCard;
import com.billing.trade.repository.TradeInventoryLedgerRepository.SkuHeader;
import com.billing.trade.repository.TradeStockRepository;
import com.billing.trade.security.InventoryAction;
import com.billing.trade.security.TradeAccessDeniedException;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Unified inventory ledger application service. Read actions are session-bound and
 * warehouse-scoped; cost and export are separate permissions. This service never writes
 * inventory or cost facts.
 */
public final class TradeInventoryLedgerService {

    private final TradeStockRepository stock;
    private final TradeInventoryLedgerRepository ledger;
    private final TradeInventoryAccessService access;
    private final TradeAuditService audit;

    public TradeInventoryLedgerService(TradeStockRepository stock,
                                       TradeInventoryLedgerRepository ledger,
                                       TradeInventoryAccessService access,
                                       TradeAuditService audit) {
        this.stock = stock;
        this.ledger = ledger;
        this.access = access;
        this.audit = audit;
    }

    public OverviewPage overview(long operatorId, Filter filter, int offset, int limit) {
        return access.readStable(operatorId, () -> overviewScoped(operatorId, filter, offset, limit));
    }

    public long totalQuantity(long operatorId) {
        return access.readStable(operatorId, () -> {
            if (access.visibleWarehouseIds(operatorId, InventoryAction.OVERVIEW).isEmpty()) {
                throw new TradeAccessDeniedException("没有获准查看库存总量的仓库。");
            }
            return stock.read(connection -> ledger.totalQuantity(connection, operatorId));
        });
    }

    private OverviewPage overviewScoped(long operatorId, Filter filter, int offset, int limit) {
        if (limit != 20 && limit != 50 && limit != 100) {
            throw new BusinessException("库存总览每页只能取 20、50 或 100 条。");
        }
        if (offset < 0) {
            throw new BusinessException("库存总览页码不能为负数。");
        }
        Filter f = filter == null ? Filter.empty() : filter;
        List<Long> visible = access.visibleWarehouseIds(operatorId, InventoryAction.DETAIL);
        if (visible.isEmpty()) {
            throw new TradeAccessDeniedException("没有获准查看库存的仓库。");
        }
        if (f.warehouseId() != null) {
            access.require(operatorId, InventoryAction.DETAIL, f.warehouseId());
        }
        boolean canCost = access.can(operatorId, InventoryAction.COST);
        Set<Long> costSet = canCost
                ? new HashSet<>(access.visibleWarehouseIds(operatorId, InventoryAction.COST))
                : Set.of();
        requireCostFilter(f, f.warehouseId() == null ? visible : List.of(f.warehouseId()), costSet);
        List<OverviewRow> rows = new ArrayList<>();
        long total = 0L;
        if (f.warehouseId() != null) {
            OverviewPage page = stock.read(connection ->
                    ledger.overviewPage(connection, f, operatorId, offset, limit));
            rows.addAll(page.rows());
            total = page.total();
        } else {
            int fetch = Math.max(limit, Math.min(Integer.MAX_VALUE, offset + limit));
            for (long warehouseId : visible) {
                Filter scoped = new Filter(f.keyword(), warehouseId, f.categoryCode(),
                        f.status(), f.minQuantityScaled(), f.maxQuantityScaled(),
                        f.minAmountMinor(), f.maxAmountMinor(), f.includeZero());
                OverviewPage page = stock.read(connection ->
                        ledger.overviewPage(connection, scoped, operatorId, 0, fetch));
                rows.addAll(page.rows());
                total = Math.addExact(total, page.total());
            }
            rows.sort(java.util.Comparator
                    .comparing(OverviewRow::warehouseCode)
                    .thenComparing(OverviewRow::skuCode));
            int from = Math.min(offset, rows.size());
            int to = Math.min(rows.size(), from + limit);
            rows = new ArrayList<>(rows.subList(from, to));
        }
        List<OverviewRow> masked = new ArrayList<>(rows.size());
        for (OverviewRow row : rows) {
            masked.add(costSet.contains(row.warehouseId()) ? row : maskCost(row));
        }
        return new OverviewPage(masked, total);
    }

    public SkuCard card(long operatorId, long skuId) {
        return access.readStable(operatorId, () -> cardScoped(operatorId, skuId));
    }

    private SkuCard cardScoped(long operatorId, long skuId) {
        access.require(operatorId, InventoryAction.DETAIL);
        List<Long> visible = access.visibleWarehouseIds(operatorId, InventoryAction.DETAIL);
        if (visible.isEmpty()) {
            throw new TradeAccessDeniedException("没有获准查看库存的仓库。");
        }
        boolean canCost = access.can(operatorId, InventoryAction.COST);
        Set<Long> costSet = canCost
                ? new HashSet<>(access.visibleWarehouseIds(operatorId, InventoryAction.COST))
                : Set.of();
        return stock.read(connection -> {
            SkuHeader header = ledger.skuHeader(connection, skuId);
            if (header == null) {
                throw new BusinessException("SKU 不存在。");
            }
            List<OverviewRow> warehouses = ledger.overviewForSku(connection, skuId, operatorId).stream()
                    .map(row -> costSet.contains(row.warehouseId()) ? row : maskCost(row))
                    .toList();
            return new SkuCard(header, warehouses,
                    ledger.documentsForSku(connection, skuId, operatorId, 50),
                    ledger.qualitiesForSku(connection, skuId, operatorId),
                    ledger.transitProgressForSku(connection, skuId, operatorId, canCost));
        });
    }

    public InventoryLedgerPage ledger(long operatorId, long skuId, long warehouseId,
                                      String documentNo, String documentType,
                                      String direction, String fromDate, String toDate,
                                      int offset, int limit) {
        return access.readStable(operatorId, () -> ledgerScoped(operatorId, skuId, warehouseId,
                documentNo, documentType, direction, fromDate, toDate, offset, limit));
    }

    private InventoryLedgerPage ledgerScoped(long operatorId, long skuId, long warehouseId,
                                            String documentNo, String documentType,
                                            String direction, String fromDate, String toDate,
                                            int offset, int limit) {
        access.require(operatorId, InventoryAction.LEDGER, warehouseId);
        if (limit != 20 && limit != 50 && limit != 100) {
            throw new BusinessException("库存流水每页只能取 20、50 或 100 条。");
        }
        if (offset < 0) {
            throw new BusinessException("库存流水页码不能为负数。");
        }
        InventoryLedgerPage page = stock.read(connection -> ledger.ledger(connection, operatorId, skuId,
                warehouseId, documentNo, documentType, direction, fromDate, toDate,
                offset, limit));
        if (!access.can(operatorId, InventoryAction.COST)
                || !access.hasWarehouse(operatorId, warehouseId, InventoryAction.COST)) {
            List<InventoryLedgerRow> masked = page.rows().stream()
                    .map(TradeInventoryLedgerService::maskCost).toList();
            return new InventoryLedgerPage(masked, page.total());
        }
        return page;
    }

    public List<TradeInventoryLedgerRepository.CategoryRow> categories(long operatorId) {
        return access.readStable(operatorId, () -> {
            access.require(operatorId, InventoryAction.DETAIL);
            return stock.read(ledger::categories);
        });
    }

    /** Export exactly the filtered, warehouse-visible rows; cost columns require COST. */
    public long exportCsv(long operatorId, Filter filter, Path target) {
        access.require(operatorId, InventoryAction.EXPORT);
        if (target == null) {
            throw new BusinessException("请选择导出文件。");
        }
        Path output = target.toAbsolutePath().normalize();
        if (output.getFileName() == null || !output.getFileName().toString()
                .toLowerCase(java.util.Locale.ROOT).endsWith(".csv")) {
            throw new BusinessException("库存导出文件必须使用 .csv 扩展名。");
        }
        Path temporary = null;
        try {
            temporary = Files.createTempFile(output.getParent(), ".inventory-", ".tmp");
            Path pending = temporary;
            long rows = access.readStable(operatorId, () -> exportScoped(operatorId, filter, pending));
            Files.move(temporary, output, java.nio.file.StandardCopyOption.ATOMIC_MOVE,
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            audit.recordSuccess("operator:" + operatorId, "inventory.ledger.export",
                    "trade.inventory", "INVENTORY_LEDGER", Long.toString(rows),
                    null, null, Map.of("rows", rows));
            return rows;
        } catch (IOException failure) {
            throw new BusinessException("导出库存台账失败。");
        } finally {
            if (temporary != null) {
                try {
                    Files.deleteIfExists(temporary);
                } catch (IOException ignored) {
                    // Preserve the original error if temporary file cleanup also fails.
                }
            }
        }
    }

    private long exportScoped(long operatorId, Filter filter, Path target) {
        access.require(operatorId, InventoryAction.EXPORT);
        List<Long> visible = access.visibleWarehouseIds(operatorId, InventoryAction.DETAIL);
        List<Long> exportScope = access.visibleWarehouseIds(operatorId, InventoryAction.EXPORT);
        List<Long> exportable = visible.stream().filter(exportScope::contains).toList();
        boolean canCost = access.can(operatorId, InventoryAction.COST);
        Set<Long> costSet = canCost
                ? new HashSet<>(access.visibleWarehouseIds(operatorId, InventoryAction.COST))
                : Set.of();
        Filter f = filter == null ? Filter.empty() : filter;
        if (exportable.isEmpty() || (f.warehouseId() != null && !exportable.contains(f.warehouseId()))) {
            throw new TradeAccessDeniedException("没有获准导出所选仓库的库存。");
        }
        List<Long> targets = f.warehouseId() == null ? exportable : List.of(f.warehouseId());
        requireCostFilter(f, targets, costSet);
        long exported = 0L;
        try (BufferedWriter writer = Files.newBufferedWriter(target, StandardCharsets.UTF_8)) {
            writer.write('\uFEFF');
            writer.write("SKU,商品编码,商品名称,规格,分类,条码,单位,仓库,账面数量,可用数量,"
                    + "在途数量,待检,破损,不可售,单位成本,库存金额,状态");
            writer.newLine();
            for (long warehouseId : targets) {
                Filter scoped = new Filter(f.keyword(), warehouseId, f.categoryCode(),
                        f.status(), f.minQuantityScaled(), f.maxQuantityScaled(),
                        f.minAmountMinor(), f.maxAmountMinor(), f.includeZero());
                int offset = 0;
                while (true) {
                    int pageOffset = offset;
                    OverviewPage page = stock.read(connection ->
                            ledger.overviewPage(connection, scoped, operatorId, pageOffset, 500));
                    if (page.rows().isEmpty()) {
                        break;
                    }
                    for (OverviewRow raw : page.rows()) {
                        OverviewRow row = costSet.contains(raw.warehouseId())
                                ? raw : maskCost(raw);
                        writeCsvRow(writer, row);
                        exported++;
                    }
                    offset += page.rows().size();
                }
            }
        } catch (IOException e) {
            throw new BusinessException("导出库存台账失败。");
        }
        return exported;
    }

    private static void writeCsvRow(BufferedWriter writer, OverviewRow row) throws IOException {
        writer.write(csv(row.skuCode()));
        writer.write(',');
        writer.write(csv(row.goodsCode()));
        writer.write(',');
        writer.write(csv(row.goodsName()));
        writer.write(',');
        writer.write(csv(row.spec()));
        writer.write(',');
        writer.write(csv(row.categoryName()));
        writer.write(',');
        writer.write(csv(row.barcode()));
        writer.write(',');
        writer.write(csv(row.unitCode()));
        writer.write(',');
        writer.write(csv(row.warehouseCode()));
        writer.write(',');
        writer.write(Long.toString(row.onHandScaled()));
        writer.write(',');
        writer.write(Long.toString(row.availableScaled()));
        writer.write(',');
        writer.write(Long.toString(row.inTransitScaled()));
        writer.write(',');
        writer.write(Long.toString(row.pendingInspectionScaled()));
        writer.write(',');
        writer.write(Long.toString(row.damagedScaled()));
        writer.write(',');
        writer.write(Long.toString(row.unsaleableScaled()));
        writer.write(',');
        writer.write(Long.toString(row.unitCostScaled()));
        writer.write(',');
        writer.write(Long.toString(row.costAmountMinor()));
        writer.write(',');
        writer.write(csv(row.status()));
        writer.newLine();
    }

    private static OverviewRow maskCost(OverviewRow row) {
        return new OverviewRow(row.skuId(), row.warehouseId(), row.skuCode(), row.spec(),
                row.unitCode(), row.goodsCode(), row.goodsName(), row.categoryCode(),
                row.categoryName(), row.barcode(), row.warehouseCode(), row.warehouseName(),
                row.onHandScaled(), row.reservedScaled(), row.availableScaled(),
                row.inTransitScaled(), row.pendingInspectionScaled(), row.damagedScaled(),
                row.unsaleableScaled(), 0L, 0L, 0L, row.onHandScaled() == 0 ? "ZERO" : "NORMAL");
    }

    private static void requireCostFilter(Filter filter, List<Long> targets, Set<Long> costScope) {
        boolean costFilter = filter.minAmountMinor() != null || filter.maxAmountMinor() != null
                || Set.of("COST_MISSING", "COST_MISMATCH", "ANOMALY", "M", "X").contains(
                        filter.status() == null ? "" : filter.status().strip());
        if (costFilter && !costScope.containsAll(targets)) {
            throw new TradeAccessDeniedException("成本筛选要求所选仓库的成本查看权限。");
        }
    }

    private static InventoryLedgerRow maskCost(InventoryLedgerRow row) {
        return new InventoryLedgerRow(row.id(), row.documentId(), row.documentLineId(),
                row.documentNo(), row.documentType(), row.documentSubtype(),
                row.documentStatus(), row.documentDate(), row.remark(), row.direction(),
                row.quantityScaled(), 0L, 0L, row.skuCode(), row.warehouseCode(),
                row.warehouseName(), row.parentDocumentNo(), row.sourceDocumentId(),
                row.sourceQualityId(), row.operatorCode(), row.operatorName(), row.createdAt());
    }

    private static String csv(String value) {
        if (value == null) {
            return "";
        }
        String first = value.stripLeading();
        if ((!first.isEmpty() && "=+-@".indexOf(first.charAt(0)) >= 0)
                || value.startsWith("\t") || value.startsWith("\r") || value.startsWith("\n")) {
            value = "'" + value;
        }
        String escaped = value.replace("\"", "\"\"");
        return "\"" + escaped + "\"";
    }
}
