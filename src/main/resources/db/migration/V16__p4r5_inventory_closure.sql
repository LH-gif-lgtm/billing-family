-- R5 closure foundation. Append only; no financial balances or historic costs are changed.
-- No permission is granted by migration. Existing goods remain uncategorized.
CREATE TABLE biz_goods_category (
    id INTEGER PRIMARY KEY,
    code TEXT NOT NULL UNIQUE COLLATE NOCASE CHECK (length(trim(code)) BETWEEN 1 AND 40),
    name TEXT NOT NULL UNIQUE COLLATE NOCASE CHECK (length(trim(name)) BETWEEN 1 AND 80),
    status TEXT NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE','INACTIVE')),
    created_at TEXT NOT NULL,
    updated_at TEXT NOT NULL
);

ALTER TABLE biz_goods ADD COLUMN category_id INTEGER REFERENCES biz_goods_category(id);
CREATE INDEX ix_biz_goods_category ON biz_goods(category_id, id);

CREATE TABLE biz_operator_warehouse_permission (
    operator_id INTEGER NOT NULL REFERENCES biz_operator(id),
    warehouse_id INTEGER NOT NULL REFERENCES biz_warehouse(id),
    operation TEXT NOT NULL CHECK (length(operation) BETWEEN 1 AND 32),
    allowed INTEGER NOT NULL CHECK (allowed IN (0,1)),
    updated_at TEXT NOT NULL,
    PRIMARY KEY (operator_id, warehouse_id, operation)
);
CREATE INDEX ix_biz_warehouse_permission_scope
    ON biz_operator_warehouse_permission(operator_id, operation, allowed, warehouse_id);

-- NULL deliberately means the historic snapshot has no trustworthy movement watermark.
ALTER TABLE biz_stocktake_snapshot ADD COLUMN ledger_watermark INTEGER
    CHECK (ledger_watermark IS NULL OR ledger_watermark >= 0);

-- Quality links are fixed when the draft is created, not chosen by the posting caller.
ALTER TABLE biz_document ADD COLUMN source_quality_id INTEGER REFERENCES biz_return_quality(id);
UPDATE biz_document SET source_quality_id=(
    SELECT s.quality_id FROM biz_quality_scrap s WHERE s.document_id=biz_document.id
) WHERE EXISTS (SELECT 1 FROM biz_quality_scrap s WHERE s.document_id=biz_document.id);
CREATE INDEX ix_biz_document_source_quality ON biz_document(source_quality_id, status);

-- Allows 3+2+5 while retaining the one-document/one-allocation constraint from V15.
-- The shared posting transaction checks SKU/status/current warehouse/cumulative quantity.
DROP INDEX ux_biz_quality_scrap_active;
CREATE INDEX ix_biz_quality_scrap_active_quantity ON biz_quality_scrap(quality_id, status, document_id);
