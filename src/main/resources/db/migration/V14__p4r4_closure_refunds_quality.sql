-- =============================================================================
-- Billing V14 — P4-R4-CLOSURE-R1
--
-- 范围：
--   1) 合并退款：退款单、退款分配、退款单冲正、退款资金流水关联列。
--   2) 质量处置：单据质量处置字段、销售退货质量记录、质量事件。
-- 边界：只追加表和可空列；不重建 V13 现有表；不回填历史数据。
-- =============================================================================

-- ---------------------------------------------------------------------------
-- 合并退款
-- ---------------------------------------------------------------------------

CREATE TABLE biz_refund_payment (
    id                     INTEGER PRIMARY KEY,
    refund_no              TEXT    NOT NULL UNIQUE
                           CHECK (length(trim(refund_no)) BETWEEN 1 AND 50),
    refund_type            TEXT    NOT NULL CHECK (refund_type IN ('CUSTOMER','SUPPLIER')),
    refund_direction       TEXT    NOT NULL CHECK (refund_direction IN ('OUT','IN')),
    party_id               INTEGER NOT NULL REFERENCES biz_party(id),
    fund_account_id        INTEGER NOT NULL REFERENCES biz_fund_account(id),
    refund_date            TEXT    NOT NULL
                           CHECK (refund_date GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9]'),
    total_amount_minor     INTEGER NOT NULL CHECK (total_amount_minor > 0),
    allocated_minor        INTEGER NOT NULL DEFAULT 0 CHECK (allocated_minor >= 0),
    unallocated_minor      INTEGER NOT NULL DEFAULT 0 CHECK (unallocated_minor >= 0),
    status                 TEXT    NOT NULL DEFAULT 'POSTED'
                           CHECK (status IN ('POSTED','VOID')),
    operator_id            INTEGER NOT NULL REFERENCES biz_operator(id),
    business_event_id      TEXT    NOT NULL REFERENCES biz_business_event(event_id),
    remark                 TEXT,
    created_at             TEXT    NOT NULL
                           CHECK (created_at GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]'),
    updated_at             TEXT    NOT NULL
                           CHECK (updated_at GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]'),
    CHECK (allocated_minor + unallocated_minor = total_amount_minor),
    CHECK (allocated_minor <= total_amount_minor)
);

CREATE INDEX ix_biz_refund_payment_party_date
    ON biz_refund_payment(party_id, refund_date);
CREATE INDEX ix_biz_refund_payment_type_status
    ON biz_refund_payment(refund_type, status);

CREATE TABLE biz_refund_payment_allocation (
    id                     INTEGER PRIMARY KEY,
    refund_payment_id      INTEGER NOT NULL REFERENCES biz_refund_payment(id),
    refund_obligation_id   INTEGER NOT NULL REFERENCES biz_refund(id),
    amount_minor           INTEGER NOT NULL CHECK (amount_minor > 0),
    reversed_minor         INTEGER NOT NULL DEFAULT 0
                           CHECK (reversed_minor >= 0 AND reversed_minor <= amount_minor),
    created_at             TEXT    NOT NULL
                           CHECK (created_at GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]'),
    UNIQUE (refund_payment_id, refund_obligation_id)
);

CREATE INDEX ix_biz_refund_payment_allocation_obligation
    ON biz_refund_payment_allocation(refund_obligation_id);

CREATE TABLE biz_refund_payment_reversal (
    id                     INTEGER PRIMARY KEY,
    reversal_no            TEXT    NOT NULL UNIQUE
                           CHECK (length(trim(reversal_no)) BETWEEN 1 AND 50),
    refund_payment_id      INTEGER NOT NULL UNIQUE REFERENCES biz_refund_payment(id),
    amount_minor           INTEGER NOT NULL CHECK (amount_minor > 0),
    reason                 TEXT    NOT NULL
                           CHECK (length(trim(reason)) BETWEEN 1 AND 500),
    operator_id            INTEGER NOT NULL REFERENCES biz_operator(id),
    business_event_id      TEXT    NOT NULL REFERENCES biz_business_event(event_id),
    created_at             TEXT    NOT NULL
                           CHECK (created_at GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]')
);

ALTER TABLE biz_refund_fund_ledger
    ADD COLUMN refund_payment_id INTEGER REFERENCES biz_refund_payment(id);
ALTER TABLE biz_refund_fund_ledger
    ADD COLUMN refund_payment_reversal_id INTEGER REFERENCES biz_refund_payment_reversal(id);

CREATE INDEX ix_biz_refund_fund_payment
    ON biz_refund_fund_ledger(refund_payment_id);
CREATE INDEX ix_biz_refund_fund_payment_reversal
    ON biz_refund_fund_ledger(refund_payment_reversal_id);

-- ---------------------------------------------------------------------------
-- 质量处置
-- ---------------------------------------------------------------------------

ALTER TABLE biz_document
    ADD COLUMN quality_disposition TEXT
    CHECK (quality_disposition IS NULL OR quality_disposition IN
        ('SELLABLE','PENDING_INSPECTION','DAMAGED','UNSALEABLE'));

CREATE TABLE biz_return_quality (
    id                     INTEGER PRIMARY KEY,
    return_document_id     INTEGER NOT NULL REFERENCES biz_document(id),
    return_line_id         INTEGER NOT NULL UNIQUE REFERENCES biz_document_line(id),
    source_document_id     INTEGER NOT NULL REFERENCES biz_document(id),
    source_line_id         INTEGER NOT NULL REFERENCES biz_document_line(id),
    sku_id                 INTEGER NOT NULL REFERENCES biz_sku(id),
    quantity_scaled        INTEGER NOT NULL CHECK (quantity_scaled > 0),
    initial_status         TEXT    NOT NULL
                           CHECK (initial_status IN
                               ('SALEABLE','PENDING_INSPECTION','DAMAGED','UNSALEABLE')),
    status                 TEXT    NOT NULL
                           CHECK (status IN
                               ('SALEABLE','PENDING_INSPECTION','DAMAGED','UNSALEABLE','CANCELLED')),
    initial_warehouse_id   INTEGER NOT NULL REFERENCES biz_warehouse(id),
    current_warehouse_id   INTEGER NOT NULL REFERENCES biz_warehouse(id),
    source_warehouse_id    INTEGER NOT NULL REFERENCES biz_warehouse(id),
    inspected_by           INTEGER REFERENCES biz_operator(id),
    inspected_at           TEXT
                           CHECK (inspected_at IS NULL OR inspected_at GLOB
                               '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]'),
    inspection_note        TEXT,
    transfer_document_id   INTEGER REFERENCES biz_document(id),
    version                INTEGER NOT NULL DEFAULT 0 CHECK (version >= 0),
    created_at             TEXT    NOT NULL
                           CHECK (created_at GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]'),
    updated_at             TEXT    NOT NULL
                           CHECK (updated_at GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]')
);

CREATE INDEX ix_biz_return_quality_return
    ON biz_return_quality(return_document_id);
CREATE INDEX ix_biz_return_quality_status
    ON biz_return_quality(status, id);
CREATE INDEX ix_biz_return_quality_transfer
    ON biz_return_quality(transfer_document_id);

CREATE TABLE biz_return_quality_event (
    id                     INTEGER PRIMARY KEY,
    quality_id             INTEGER NOT NULL REFERENCES biz_return_quality(id),
    from_status            TEXT,
    to_status              TEXT    NOT NULL,
    quantity_scaled        INTEGER NOT NULL CHECK (quantity_scaled > 0),
    from_warehouse_id      INTEGER NOT NULL REFERENCES biz_warehouse(id),
    to_warehouse_id        INTEGER NOT NULL REFERENCES biz_warehouse(id),
    transfer_document_id   INTEGER REFERENCES biz_document(id),
    operator_id            INTEGER NOT NULL REFERENCES biz_operator(id),
    reason                 TEXT,
    business_event_id      TEXT    NOT NULL REFERENCES biz_business_event(event_id),
    created_at             TEXT    NOT NULL
                           CHECK (created_at GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]')
);

CREATE INDEX ix_biz_return_quality_event_quality
    ON biz_return_quality_event(quality_id, id);
