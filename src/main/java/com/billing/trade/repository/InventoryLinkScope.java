package com.billing.trade.repository;

/**
 * SQL read boundary for complete inventory-related documents. The only input is
 * the operator already bound by the calling service to the current session.
 */
final class InventoryLinkScope {
    private InventoryLinkScope() {}

    static final String SQL = """
            WITH RECURSIVE actor(id) AS (VALUES (?)),
            grants AS (
                SELECT p.module,p.operation FROM biz_operator_permission p JOIN actor a
                  ON a.id=p.operator_id WHERE p.allowed=1
            ),
            detail_warehouses AS (
                SELECT p.warehouse_id FROM biz_operator_warehouse_permission p
                JOIN actor a ON a.id=p.operator_id JOIN biz_warehouse w ON w.id=p.warehouse_id
                WHERE p.operation='DETAIL' AND p.allowed=1 AND w.code<>'SYS-TRANSIT'
                  AND EXISTS (SELECT 1 FROM grants WHERE module='INVENTORY' AND operation='DETAIL')
            ),
            document_candidates AS (
                SELECT d.id,d.source_document_id,d.warehouse_id,d.target_warehouse_id,d.document_type
                FROM biz_document d
                WHERE EXISTS (
                    SELECT 1 FROM grants g WHERE g.operation='BROWSE'
                    AND g.module=CASE d.document_type
                        WHEN 'PURCHASE' THEN 'PURCHASE' WHEN 'SALE' THEN 'SALES'
                        WHEN 'OPENING_BALANCE' THEN 'SYSTEM'
                        WHEN 'EXPENSE' THEN 'EXPENSE_INCOME' WHEN 'OTHER_INCOME' THEN 'EXPENSE_INCOME'
                        WHEN 'PAYABLE' THEN 'RECEIVABLE_PAYABLE' WHEN 'RECEIVABLE' THEN 'RECEIVABLE_PAYABLE'
                        WHEN 'SETTLEMENT' THEN 'RECEIVABLE_PAYABLE' WHEN 'BANK_CASH' THEN 'FUND'
                        WHEN 'LOAN' THEN 'FUND' ELSE 'INVENTORY' END
                )
            ),
            visible_documents(id,warehouse_id,target_warehouse_id,document_type) AS (
                SELECT d.id,d.warehouse_id,d.target_warehouse_id,d.document_type
                FROM document_candidates d
                WHERE d.source_document_id IS NULL AND d.warehouse_id IN detail_warehouses
                  AND (d.document_type<>'TRANSFER' OR d.target_warehouse_id IS NOT NULL)
                  AND (d.target_warehouse_id IS NULL OR d.target_warehouse_id IN detail_warehouses)
                UNION
                SELECT d.id,d.warehouse_id,d.target_warehouse_id,d.document_type
                FROM document_candidates d JOIN visible_documents p ON p.id=d.source_document_id
                WHERE (d.warehouse_id IN detail_warehouses
                       AND (d.document_type<>'TRANSFER' OR d.target_warehouse_id IS NOT NULL)
                       AND (d.target_warehouse_id IS NULL OR d.target_warehouse_id IN detail_warehouses))
                   OR (d.document_type='TRANSFER' AND p.document_type='TRANSFER'
                       AND ((d.warehouse_id=p.warehouse_id AND d.target_warehouse_id IN
                             (SELECT id FROM biz_warehouse WHERE code='SYS-TRANSIT'))
                         OR (d.target_warehouse_id=p.target_warehouse_id AND d.warehouse_id IN
                             (SELECT id FROM biz_warehouse WHERE code='SYS-TRANSIT'))))
            ),
            visible_quality AS (
                SELECT q.id FROM biz_return_quality q
                WHERE q.initial_warehouse_id IN detail_warehouses
                  AND q.current_warehouse_id IN detail_warehouses
                  AND q.source_warehouse_id IN detail_warehouses
                  AND q.return_document_id IN (SELECT id FROM visible_documents)
                  AND q.source_document_id IN (SELECT id FROM visible_documents)
                  AND EXISTS (SELECT 1 FROM grants WHERE module='INVENTORY' AND operation='BROWSE')
            )
            """;
}
