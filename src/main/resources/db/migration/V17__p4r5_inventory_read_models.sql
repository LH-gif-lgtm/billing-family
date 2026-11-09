-- P4-R5 closure: read-only inventory read models.
-- Additive only: two views and the one-time fine-grained permission seed. No business
-- table is rebuilt and no historical migration is edited.

CREATE VIEW v_inventory_overview AS
WITH wh AS (
    SELECT id, code, name FROM biz_warehouse WHERE code <> 'SYS-TRANSIT'
),
keys AS (
    SELECT s.id AS sku_id, w.id AS warehouse_id FROM biz_sku s CROSS JOIN wh w
),
quality AS (
    SELECT q.sku_id, q.current_warehouse_id AS warehouse_id,
           SUM(CASE WHEN q.status = 'PENDING_INSPECTION'
                    THEN MAX(q.quantity_scaled - COALESCE(sc.scrapped, 0), 0) ELSE 0 END)
               AS pending_inspection,
           SUM(CASE WHEN q.status = 'DAMAGED'
                    THEN MAX(q.quantity_scaled - COALESCE(sc.scrapped, 0), 0) ELSE 0 END)
               AS damaged,
           SUM(CASE WHEN q.status = 'UNSALEABLE'
                    THEN MAX(q.quantity_scaled - COALESCE(sc.scrapped, 0), 0) ELSE 0 END)
               AS unsaleable
    FROM biz_return_quality q
    LEFT JOIN (
        SELECT quality_id, SUM(quantity_scaled) AS scrapped
        FROM biz_quality_scrap WHERE status = 'ACTIVE' GROUP BY quality_id
    ) sc ON sc.quality_id = q.id
    WHERE q.status IN ('PENDING_INSPECTION', 'DAMAGED', 'UNSALEABLE')
    GROUP BY q.sku_id, q.current_warehouse_id
),
transit AS (
    SELECT b.sku_id, SUM(b.quantity_scaled) AS quantity_scaled
    FROM biz_stock_balance b
    JOIN biz_warehouse w ON w.id = b.warehouse_id
    WHERE w.code = 'SYS-TRANSIT'
    GROUP BY b.sku_id
)
SELECT k.sku_id,
       k.warehouse_id,
       s.sku_code,
       s.spec,
       u.code AS unit_code,
       g.code AS goods_code,
       g.name AS goods_name,
       c.code AS category_code,
       c.name AS category_name,
       (SELECT bc.barcode FROM biz_sku_barcode bc
        WHERE bc.sku_id = s.id AND bc.is_default = 1 LIMIT 1) AS barcode,
       w.code AS warehouse_code,
       w.name AS warehouse_name,
       COALESCE(b.quantity_scaled, 0) AS on_hand,
       COALESCE(t.quantity_scaled, 0) AS in_transit,
       COALESCE(q.pending_inspection, 0) AS pending_inspection,
       COALESCE(q.damaged, 0) AS damaged,
       COALESCE(q.unsaleable, 0) AS unsaleable,
       COALESCE(cp.quantity_scaled, 0) AS cost_quantity,
       COALESCE(cp.amount_minor, 0) AS cost_amount,
       CASE WHEN cp.id IS NULL OR COALESCE(cp.quantity_scaled, 0) = 0 THEN 0
            ELSE CAST(ROUND(cp.amount_minor * 10000.0 / cp.quantity_scaled) AS INTEGER)
       END AS unit_cost,
       CASE WHEN COALESCE(b.quantity_scaled, 0) <> 0 AND cp.id IS NULL THEN 'COST_MISSING'
            WHEN cp.id IS NOT NULL
                 AND cp.quantity_scaled <> COALESCE(b.quantity_scaled, 0)
                THEN 'COST_MISMATCH'
            WHEN COALESCE(b.quantity_scaled, 0) = 0 THEN 'ZERO'
            ELSE 'NORMAL'
       END AS stock_status
FROM keys k
JOIN biz_sku s ON s.id = k.sku_id
JOIN biz_goods g ON g.id = s.goods_id
JOIN biz_unit u ON u.id = s.base_unit_id
JOIN biz_warehouse w ON w.id = k.warehouse_id
LEFT JOIN biz_goods_category c ON c.id = g.category_id
LEFT JOIN biz_stock_balance b
       ON b.sku_id = k.sku_id AND b.warehouse_id = k.warehouse_id
LEFT JOIN biz_cost_pool cp
       ON cp.sku_id = k.sku_id AND cp.warehouse_id = k.warehouse_id
LEFT JOIN quality q
       ON q.sku_id = k.sku_id AND q.warehouse_id = k.warehouse_id
LEFT JOIN transit t ON t.sku_id = k.sku_id;

CREATE VIEW v_inventory_ledger AS
SELECT l.id,
       l.sku_id,
       l.warehouse_id,
       l.document_id,
       l.document_line_id,
       d.document_no,
       d.document_type,
       d.document_subtype,
       d.status AS document_status,
       d.document_date,
       d.remark,
       l.direction,
       l.quantity_scaled,
       s.sku_code,
       w.code AS warehouse_code,
       w.name AS warehouse_name,
       p.document_no AS parent_document_no,
       d.source_document_id,
       d.source_quality_id,
       op.code AS operator_code,
       op.name AS operator_name,
       l.created_at,
       (SELECT e.unit_cost_scaled FROM biz_cost_entry e
        WHERE e.document_line_id = l.document_line_id AND e.direction = l.direction
          AND e.status = 'READY'
        ORDER BY e.algorithm_version DESC, e.id DESC LIMIT 1) AS unit_cost_scaled,
       (SELECT e.amount_minor FROM biz_cost_entry e
        WHERE e.document_line_id = l.document_line_id AND e.direction = l.direction
          AND e.status = 'READY'
        ORDER BY e.algorithm_version DESC, e.id DESC LIMIT 1) AS amount_minor
FROM biz_stock_ledger l
JOIN biz_document d ON d.id = l.document_id
JOIN biz_sku s ON s.id = l.sku_id
JOIN biz_warehouse w ON w.id = l.warehouse_id
LEFT JOIN biz_document p ON p.id = d.source_document_id
LEFT JOIN biz_operator op ON op.id = d.operator_id;

-- Existing operators keep their legacy INVENTORY module rights. New fine-grained
-- rows are seeded only where the legacy operation exists; no new grant is invented.
INSERT OR IGNORE INTO biz_operator_permission(operator_id, module, operation, allowed, updated_at)
SELECT p.operator_id, 'INVENTORY', a.action, 1, strftime('%Y-%m-%d %H:%M:%S', 'now', 'localtime')
FROM biz_operator_permission p
JOIN (
    SELECT 'BROWSE' AS legacy, 'OVERVIEW' AS action
    UNION ALL SELECT 'BROWSE', 'DETAIL'
    UNION ALL SELECT 'BROWSE', 'LEDGER'
    UNION ALL SELECT 'BROWSE', 'COST'
    UNION ALL SELECT 'BROWSE', 'EXPORT'
    UNION ALL SELECT 'CREATE', 'TRANSFER_CREATE'
    UNION ALL SELECT 'EDIT', 'TRANSFER_SUBMIT'
    UNION ALL SELECT 'AUDIT', 'TRANSFER_APPROVE'
    UNION ALL SELECT 'EXECUTE', 'TRANSFER_EXECUTE'
    UNION ALL SELECT 'VOID', 'TRANSFER_REVERSE'
    UNION ALL SELECT 'CREATE', 'STOCKTAKE_CREATE'
    UNION ALL SELECT 'AUDIT', 'STOCKTAKE_APPROVE'
    UNION ALL SELECT 'EXECUTE', 'STOCKTAKE_POST'
    UNION ALL SELECT 'CREATE', 'SCRAP_CREATE'
    UNION ALL SELECT 'AUDIT', 'SCRAP_APPROVE'
    UNION ALL SELECT 'EXECUTE', 'SCRAP_POST'
    UNION ALL SELECT 'VOID', 'SCRAP_REVERSE'
    UNION ALL SELECT 'CREATE', 'MATERIAL_CREATE'
    UNION ALL SELECT 'AUDIT', 'MATERIAL_APPROVE'
    UNION ALL SELECT 'EXECUTE', 'MATERIAL_ISSUE'
    UNION ALL SELECT 'EXECUTE', 'MATERIAL_RETURN'
    UNION ALL SELECT 'CREATE', 'QUALITY_SCRAP'
) a ON a.legacy = p.operation
WHERE p.module = 'INVENTORY' AND p.allowed = 1;

INSERT OR IGNORE INTO biz_operator_warehouse_permission(
    operator_id, warehouse_id, operation, allowed, updated_at)
SELECT p.operator_id, w.id, p.operation, 1,
       strftime('%Y-%m-%d %H:%M:%S', 'now', 'localtime')
FROM biz_operator_permission p
JOIN biz_warehouse w ON w.status = 'ACTIVE' AND w.code <> 'SYS-TRANSIT'
WHERE p.module = 'INVENTORY' AND p.allowed = 1;
