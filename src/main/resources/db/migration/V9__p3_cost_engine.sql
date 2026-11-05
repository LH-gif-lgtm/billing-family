-- =============================================================================
-- Billing V9 — P3-B 库存成本引擎
--
-- 前置：V8（67 表，schema v8）
-- 范围：SKU+仓库成本池、FIFO 成本层、成本分录、耗层明细、成本调整。
-- 边界：不生成会计凭证；不改已有库存数量表；不改家庭表。
-- =============================================================================

CREATE TABLE biz_cost_config (
    sku_id             INTEGER PRIMARY KEY REFERENCES biz_sku(id),
    algorithm          TEXT    NOT NULL DEFAULT 'MOVING_AVERAGE'
                       CHECK (algorithm IN ('MOVING_AVERAGE','FIFO')),
    algorithm_version  INTEGER NOT NULL DEFAULT 1 CHECK (algorithm_version > 0),
    updated_at         TEXT    NOT NULL CHECK (updated_at GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]')
);

CREATE TABLE biz_cost_pool (
    id                 INTEGER PRIMARY KEY,
    sku_id             INTEGER NOT NULL REFERENCES biz_sku(id),
    warehouse_id       INTEGER NOT NULL REFERENCES biz_warehouse(id),
    quantity_scaled    INTEGER NOT NULL DEFAULT 0 CHECK (quantity_scaled >= 0),
    amount_minor       INTEGER NOT NULL DEFAULT 0 CHECK (amount_minor >= 0),
    algorithm          TEXT    NOT NULL DEFAULT 'MOVING_AVERAGE'
                       CHECK (algorithm IN ('MOVING_AVERAGE','FIFO')),
    algorithm_version  INTEGER NOT NULL DEFAULT 1 CHECK (algorithm_version > 0),
    updated_at         TEXT    NOT NULL CHECK (updated_at GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]'),
    UNIQUE (sku_id, warehouse_id)
);

CREATE TABLE biz_cost_layer (
    id                      INTEGER PRIMARY KEY,
    sku_id                  INTEGER NOT NULL REFERENCES biz_sku(id),
    warehouse_id            INTEGER NOT NULL REFERENCES biz_warehouse(id),
    layer_type              TEXT    NOT NULL
                            CHECK (layer_type IN ('PURCHASE','SALE_RETURN','TRANSFER_IN','STOCKTAKE_IN','OTHER_IN')),
    source_document_id      INTEGER NOT NULL REFERENCES biz_document(id),
    source_line_id          INTEGER NOT NULL REFERENCES biz_document_line(id),
    original_quantity_scaled INTEGER NOT NULL CHECK (original_quantity_scaled > 0),
    remaining_quantity_scaled INTEGER NOT NULL CHECK (remaining_quantity_scaled >= 0),
    original_amount_minor   INTEGER NOT NULL CHECK (original_amount_minor >= 0),
    remaining_amount_minor  INTEGER NOT NULL CHECK (remaining_amount_minor >= 0),
    unit_cost_scaled        INTEGER NOT NULL CHECK (unit_cost_scaled >= 0),
    status                  TEXT    NOT NULL DEFAULT 'OPEN'
                            CHECK (status IN ('OPEN','EXHAUSTED','REVERSED')),
    created_at              TEXT    NOT NULL CHECK (created_at GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]'),
    updated_at              TEXT    NOT NULL CHECK (updated_at GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]'),
    CHECK (remaining_quantity_scaled <= original_quantity_scaled),
    CHECK (remaining_amount_minor <= original_amount_minor),
    UNIQUE (source_document_id, source_line_id, warehouse_id, layer_type)
);

CREATE INDEX ix_biz_cost_layer_fifo ON biz_cost_layer(sku_id, warehouse_id, status, id);
CREATE INDEX ix_biz_cost_layer_source ON biz_cost_layer(source_document_id, source_line_id);

CREATE TABLE biz_cost_entry (
    id                  INTEGER PRIMARY KEY,
    document_id         INTEGER NOT NULL REFERENCES biz_document(id),
    document_line_id    INTEGER NOT NULL REFERENCES biz_document_line(id),
    sku_id              INTEGER NOT NULL REFERENCES biz_sku(id),
    warehouse_id        INTEGER NOT NULL REFERENCES biz_warehouse(id),
    direction           TEXT    NOT NULL CHECK (direction IN ('IN','OUT')),
    quantity_scaled     INTEGER NOT NULL CHECK (quantity_scaled > 0),
    amount_minor        INTEGER NOT NULL CHECK (amount_minor >= 0),
    unit_cost_scaled    INTEGER NOT NULL CHECK (unit_cost_scaled >= 0),
    algorithm           TEXT    NOT NULL CHECK (algorithm IN ('MOVING_AVERAGE','FIFO')),
    algorithm_version   INTEGER NOT NULL CHECK (algorithm_version > 0),
    source_document_id  INTEGER REFERENCES biz_document(id),
    source_line_id      INTEGER REFERENCES biz_document_line(id),
    source_layer_id     INTEGER REFERENCES biz_cost_layer(id),
    status              TEXT    NOT NULL DEFAULT 'READY'
                        CHECK (status IN ('READY','REVERSED')),
    business_event_id   TEXT    NOT NULL REFERENCES biz_business_event(event_id),
    created_at          TEXT    NOT NULL CHECK (created_at GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]'),
    UNIQUE (document_line_id, direction, algorithm_version)
);

CREATE INDEX ix_biz_cost_entry_document ON biz_cost_entry(document_id, id);
CREATE INDEX ix_biz_cost_entry_source ON biz_cost_entry(source_document_id, source_line_id);

CREATE TABLE biz_cost_entry_layer (
    id                INTEGER PRIMARY KEY,
    cost_entry_id     INTEGER NOT NULL REFERENCES biz_cost_entry(id),
    layer_id          INTEGER NOT NULL REFERENCES biz_cost_layer(id),
    quantity_scaled   INTEGER NOT NULL CHECK (quantity_scaled > 0),
    amount_minor      INTEGER NOT NULL CHECK (amount_minor >= 0),
    UNIQUE (cost_entry_id, layer_id)
);

CREATE TABLE biz_cost_adjustment (
    id                INTEGER PRIMARY KEY,
    sku_id            INTEGER NOT NULL REFERENCES biz_sku(id),
    warehouse_id      INTEGER NOT NULL REFERENCES biz_warehouse(id),
    amount_minor      INTEGER NOT NULL CHECK (amount_minor <> 0),
    reason            TEXT    NOT NULL CHECK (length(trim(reason)) BETWEEN 1 AND 500),
    period_key        TEXT    NOT NULL CHECK (length(trim(period_key)) BETWEEN 1 AND 20),
    operator_id       INTEGER NOT NULL REFERENCES biz_operator(id),
    business_event_id TEXT    NOT NULL REFERENCES biz_business_event(event_id),
    created_at        TEXT    NOT NULL CHECK (created_at GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]')
);

CREATE INDEX ix_biz_cost_adjustment_sku ON biz_cost_adjustment(sku_id, warehouse_id, created_at);
