-- =============================================================================
-- Billing V6 — 订单履约、库存特殊业务与多会计事件
--
-- 前置：V5（56 表，schema v5）
-- 范围：采购/销售订单、订单行、履约关联、盘点行、多事件表；
--       文档增加订单/目标仓库列，文档行增加订单行列。
-- 边界：追加表/列；不重建 V5，不改家庭表。
-- =============================================================================

ALTER TABLE biz_document ADD COLUMN order_id INTEGER;
ALTER TABLE biz_document ADD COLUMN target_warehouse_id INTEGER;
ALTER TABLE biz_document_line ADD COLUMN order_line_id INTEGER;

CREATE TABLE biz_order (
    id           INTEGER PRIMARY KEY,
    order_no     TEXT    NOT NULL UNIQUE CHECK (length(trim(order_no)) BETWEEN 1 AND 50),
    order_type   TEXT    NOT NULL CHECK (order_type IN ('PURCHASE','SALES')),
    party_id     INTEGER NOT NULL REFERENCES biz_party(id),
    warehouse_id INTEGER NOT NULL REFERENCES biz_warehouse(id),
    status       TEXT    NOT NULL DEFAULT 'DRAFT'
                 CHECK (status IN ('DRAFT','APPROVED','PARTIAL','COMPLETED','CANCELLED','CLOSED')),
    order_date   TEXT    NOT NULL CHECK (order_date GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9]'),
    total_amount_minor INTEGER NOT NULL DEFAULT 0 CHECK (total_amount_minor >= 0),
    operator_id  INTEGER NOT NULL REFERENCES biz_operator(id),
    created_at   TEXT    NOT NULL CHECK (created_at GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]'),
    updated_at   TEXT    NOT NULL CHECK (updated_at GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]')
);

CREATE INDEX ix_biz_order_type_status ON biz_order(order_type, status, order_date);

CREATE TABLE biz_order_line (
    id                    INTEGER PRIMARY KEY,
    order_id              INTEGER NOT NULL REFERENCES biz_order(id),
    line_no               INTEGER NOT NULL CHECK (line_no > 0),
    sku_id                INTEGER NOT NULL REFERENCES biz_sku(id),
    unit_id               INTEGER NOT NULL REFERENCES biz_unit(id),
    conversion_numerator  INTEGER NOT NULL CHECK (conversion_numerator > 0),
    conversion_denominator INTEGER NOT NULL CHECK (conversion_denominator > 0),
    ordered_quantity_scaled INTEGER NOT NULL CHECK (ordered_quantity_scaled > 0),
    fulfilled_quantity_scaled INTEGER NOT NULL DEFAULT 0 CHECK (fulfilled_quantity_scaled >= 0),
    unit_price_scaled     INTEGER NOT NULL CHECK (unit_price_scaled >= 0),
    amount_minor          INTEGER NOT NULL CHECK (amount_minor >= 0),
    tax_rate_bp           INTEGER NOT NULL DEFAULT 0 CHECK (tax_rate_bp BETWEEN 0 AND 10000),
    description_snapshot  TEXT CHECK (description_snapshot IS NULL OR length(description_snapshot) <= 300),
    created_at            TEXT NOT NULL CHECK (created_at GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]'),
    UNIQUE (order_id, line_no),
    CHECK (fulfilled_quantity_scaled <= ordered_quantity_scaled)
);

CREATE INDEX ix_biz_order_line_order ON biz_order_line(order_id, line_no);

CREATE TABLE biz_order_fulfillment (
    id                INTEGER PRIMARY KEY,
    order_line_id     INTEGER NOT NULL REFERENCES biz_order_line(id),
    document_id       INTEGER NOT NULL REFERENCES biz_document(id),
    document_line_id  INTEGER NOT NULL UNIQUE REFERENCES biz_document_line(id),
    quantity_scaled   INTEGER NOT NULL CHECK (quantity_scaled > 0),
    created_at        TEXT    NOT NULL CHECK (created_at GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]')
);

CREATE INDEX ix_biz_order_fulfillment_line ON biz_order_fulfillment(order_line_id);

CREATE TABLE biz_stocktake_line (
    id                    INTEGER PRIMARY KEY,
    document_id           INTEGER NOT NULL REFERENCES biz_document(id),
    document_line_id      INTEGER NOT NULL UNIQUE REFERENCES biz_document_line(id),
    sku_id                INTEGER NOT NULL REFERENCES biz_sku(id),
    warehouse_id          INTEGER NOT NULL REFERENCES biz_warehouse(id),
    book_quantity_scaled  INTEGER NOT NULL CHECK (book_quantity_scaled >= 0),
    physical_quantity_scaled INTEGER NOT NULL CHECK (physical_quantity_scaled >= 0),
    difference_scaled     INTEGER NOT NULL,
    reason                TEXT CHECK (reason IS NULL OR length(reason) <= 300),
    created_at            TEXT NOT NULL CHECK (created_at GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]')
);

CREATE INDEX ix_biz_stocktake_document ON biz_stocktake_line(document_id);

CREATE TABLE biz_accounting_event (
    id                 INTEGER PRIMARY KEY,
    parent_event_id    TEXT    NOT NULL REFERENCES biz_business_event(event_id),
    document_id        INTEGER NOT NULL REFERENCES biz_document(id),
    document_line_id   INTEGER REFERENCES biz_document_line(id),
    event_type         TEXT    NOT NULL CHECK (length(trim(event_type)) BETWEEN 1 AND 60),
    payload_version    INTEGER NOT NULL DEFAULT 1 CHECK (payload_version > 0),
    quantity_scaled    INTEGER CHECK (quantity_scaled IS NULL OR quantity_scaled >= 0),
    amount_minor       INTEGER CHECK (amount_minor IS NULL OR amount_minor >= 0),
    source_document_id INTEGER REFERENCES biz_document(id),
    source_line_id     INTEGER REFERENCES biz_document_line(id),
    cost_status        TEXT    NOT NULL DEFAULT 'PENDING'
                       CHECK (cost_status IN ('PENDING','READY','FAILED','NOT_APPLICABLE')),
    journal_status     TEXT    NOT NULL DEFAULT 'PENDING'
                       CHECK (journal_status IN ('PENDING','READY','FAILED','NOT_APPLICABLE')),
    reversal_of_event_id TEXT,
    payload            TEXT,
    created_at         TEXT    NOT NULL CHECK (created_at GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]'),
    UNIQUE (document_id, document_line_id, event_type, payload_version)
);
