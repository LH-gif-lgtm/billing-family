-- =============================================================================
-- Billing V15 — P4-R5 库存作业中心
--
-- 追加式模型：
--   biz_inventory_progress   单据行的部分执行进度
--   biz_inventory_move       每次实际移动与子单据/成本/质量来源
--   biz_stocktake_snapshot   完整盘点快照
--   biz_quality_scrap        质量记录→报损单唯一关联
--   biz_document             部门/项目/用途追加列
-- 边界：不重建 V14 表；不重算历史成本；不改变采购/销售/退货语义。
-- =============================================================================

ALTER TABLE biz_document ADD COLUMN inventory_department TEXT
    CHECK (inventory_department IS NULL OR length(inventory_department) <= 80);
ALTER TABLE biz_document ADD COLUMN inventory_project TEXT
    CHECK (inventory_project IS NULL OR length(inventory_project) <= 120);
ALTER TABLE biz_document ADD COLUMN inventory_purpose TEXT
    CHECK (inventory_purpose IS NULL OR length(inventory_purpose) <= 300);

CREATE TABLE biz_inventory_progress (
    document_line_id      INTEGER PRIMARY KEY REFERENCES biz_document_line(id),
    shipped_scaled        INTEGER NOT NULL DEFAULT 0 CHECK (shipped_scaled >= 0),
    received_scaled       INTEGER NOT NULL DEFAULT 0 CHECK (received_scaled >= 0),
    issued_scaled         INTEGER NOT NULL DEFAULT 0 CHECK (issued_scaled >= 0),
    returned_scaled       INTEGER NOT NULL DEFAULT 0 CHECK (returned_scaled >= 0),
    scrapped_scaled       INTEGER NOT NULL DEFAULT 0 CHECK (scrapped_scaled >= 0),
    in_transit_cost_minor INTEGER NOT NULL DEFAULT 0 CHECK (in_transit_cost_minor >= 0),
    version               INTEGER NOT NULL DEFAULT 0 CHECK (version >= 0),
    created_at            TEXT NOT NULL
                          CHECK (created_at GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]'),
    updated_at            TEXT NOT NULL
                          CHECK (updated_at GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]'),
    CHECK (shipped_scaled >= received_scaled),
    CHECK (issued_scaled >= returned_scaled)
);

CREATE TABLE biz_inventory_move (
    id                  INTEGER PRIMARY KEY,
    parent_document_id  INTEGER NOT NULL REFERENCES biz_document(id),
    parent_line_id      INTEGER NOT NULL REFERENCES biz_document_line(id),
    move_type           TEXT NOT NULL
                        CHECK (move_type IN ('SHIP','RECEIVE','ISSUE','RETURN','SCRAP')),
    quantity_scaled     INTEGER NOT NULL CHECK (quantity_scaled > 0),
    cost_minor          INTEGER NOT NULL CHECK (cost_minor >= 0),
    child_document_id   INTEGER NOT NULL REFERENCES biz_document(id),
    child_line_id       INTEGER NOT NULL REFERENCES biz_document_line(id),
    source_quality_id   INTEGER REFERENCES biz_return_quality(id),
    business_event_id   TEXT NOT NULL REFERENCES biz_business_event(event_id),
    created_at          TEXT NOT NULL
                        CHECK (created_at GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]'),
    UNIQUE (child_document_id, child_line_id)
);

CREATE INDEX ix_biz_inventory_move_parent
    ON biz_inventory_move(parent_document_id, parent_line_id, id);
CREATE INDEX ix_biz_inventory_move_quality
    ON biz_inventory_move(source_quality_id);

CREATE TABLE biz_stocktake_snapshot (
    id                      INTEGER PRIMARY KEY,
    document_id             INTEGER NOT NULL REFERENCES biz_document(id),
    sku_id                  INTEGER NOT NULL REFERENCES biz_sku(id),
    warehouse_id            INTEGER NOT NULL REFERENCES biz_warehouse(id),
    book_quantity_scaled    INTEGER NOT NULL CHECK (book_quantity_scaled >= 0),
    physical_quantity_scaled INTEGER NOT NULL CHECK (physical_quantity_scaled >= 0),
    difference_scaled       INTEGER NOT NULL,
    book_cost_minor         INTEGER NOT NULL DEFAULT 0 CHECK (book_cost_minor >= 0),
    snapshot_at             TEXT NOT NULL
                            CHECK (snapshot_at GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]'),
    created_at              TEXT NOT NULL
                            CHECK (created_at GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]'),
    UNIQUE (document_id, sku_id, warehouse_id)
);

CREATE INDEX ix_biz_stocktake_snapshot_doc
    ON biz_stocktake_snapshot(document_id);

CREATE TABLE biz_quality_scrap (
    id              INTEGER PRIMARY KEY,
    quality_id      INTEGER NOT NULL REFERENCES biz_return_quality(id),
    document_id     INTEGER NOT NULL UNIQUE REFERENCES biz_document(id),
    quantity_scaled INTEGER NOT NULL CHECK (quantity_scaled > 0),
    status          TEXT NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE','VOID')),
    created_at      TEXT NOT NULL
                    CHECK (created_at GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]')
);

CREATE UNIQUE INDEX ux_biz_quality_scrap_active
    ON biz_quality_scrap(quality_id) WHERE status = 'ACTIVE';

-- 调拨在途仓：系统仓，不作为默认仓；调拨调出进入此仓，调入从此仓转出。
INSERT INTO biz_warehouse(code,name,is_default,status,created_at,updated_at)
SELECT 'SYS-TRANSIT','调拨在途仓',0,'ACTIVE',
       strftime('%Y-%m-%d %H:%M:%S','now','localtime'),
       strftime('%Y-%m-%d %H:%M:%S','now','localtime')
WHERE NOT EXISTS (SELECT 1 FROM biz_warehouse WHERE code='SYS-TRANSIT');
