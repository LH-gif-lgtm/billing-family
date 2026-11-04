-- =============================================================================
-- Billing V4 — 商贸单据、库存、应收、收款与核销基础
--
-- 前置：V3（34 表，schema v3）
-- 范围：单据主/行/状态历史/关联、操作员权限、业务期间、编号序列、
--       库存流水/结存、待成本/待制证、应收/收款/核销/资金流水。
-- 边界：只新增 biz_*/平台表；不修改家庭表；不建跨域外键。
-- 事务：本文件不写 BEGIN/COMMIT，由 Migrator 单版本事务控制。
-- =============================================================================

CREATE TABLE biz_operator (
    id          INTEGER PRIMARY KEY,
    code        TEXT    NOT NULL UNIQUE CHECK (length(trim(code)) BETWEEN 1 AND 32),
    name        TEXT    NOT NULL CHECK (length(trim(name)) BETWEEN 1 AND 80),
    identity_id INTEGER,
    status      TEXT    NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE','INACTIVE')),
    created_at  TEXT    NOT NULL CHECK (created_at GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]'),
    updated_at  TEXT    NOT NULL CHECK (updated_at GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]')
);

CREATE TABLE biz_operator_permission (
    operator_id INTEGER NOT NULL REFERENCES biz_operator(id),
    module      TEXT    NOT NULL CHECK (length(trim(module)) BETWEEN 1 AND 32),
    operation   TEXT    NOT NULL CHECK (length(trim(operation)) BETWEEN 1 AND 32),
    allowed     INTEGER NOT NULL DEFAULT 1 CHECK (allowed IN (0,1)),
    updated_at  TEXT    NOT NULL CHECK (updated_at GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]'),
    PRIMARY KEY (operator_id, module, operation)
);

CREATE TABLE biz_period (
    id          INTEGER PRIMARY KEY,
    period_key  TEXT    NOT NULL UNIQUE CHECK (length(period_key) = 7),
    start_date  TEXT    NOT NULL CHECK (start_date GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9]'),
    end_date    TEXT    NOT NULL CHECK (end_date GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9]'),
    status      TEXT    NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN','CLOSED')),
    created_at  TEXT    NOT NULL CHECK (created_at GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]'),
    updated_at  TEXT    NOT NULL CHECK (updated_at GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]'),
    CHECK (start_date <= end_date)
);

CREATE TABLE biz_document_number_sequence (
    id            INTEGER PRIMARY KEY,
    document_type TEXT    NOT NULL CHECK (length(trim(document_type)) BETWEEN 1 AND 40),
    period_key    TEXT    NOT NULL CHECK (length(period_key) = 7),
    next_value    INTEGER NOT NULL DEFAULT 1 CHECK (next_value > 0),
    updated_at    TEXT    NOT NULL CHECK (updated_at GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]'),
    UNIQUE (document_type, period_key)
);

CREATE TABLE biz_document (
    id                   INTEGER PRIMARY KEY,
    document_no          TEXT    NOT NULL UNIQUE CHECK (length(trim(document_no)) BETWEEN 1 AND 50),
    document_type        TEXT    NOT NULL CHECK (length(trim(document_type)) BETWEEN 1 AND 40),
    document_subtype     TEXT    NOT NULL CHECK (length(trim(document_subtype)) BETWEEN 1 AND 50),
    status               TEXT    NOT NULL DEFAULT 'DRAFT'
                         CHECK (status IN ('DRAFT','SUBMITTED','APPROVED','POSTED','VOIDED')),
    document_date        TEXT    NOT NULL CHECK (document_date GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9]'),
    posting_date         TEXT    CHECK (posting_date IS NULL OR posting_date GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9]'),
    party_id             INTEGER REFERENCES biz_party(id),
    warehouse_id         INTEGER REFERENCES biz_warehouse(id),
    currency             TEXT    NOT NULL DEFAULT 'CNY' CHECK (currency GLOB '[A-Z][A-Z][A-Z]'),
    total_amount_minor   INTEGER NOT NULL DEFAULT 0 CHECK (total_amount_minor >= 0),
    total_quantity_scaled INTEGER NOT NULL DEFAULT 0 CHECK (total_quantity_scaled >= 0),
    operator_id          INTEGER NOT NULL REFERENCES biz_operator(id),
    source_document_id   INTEGER REFERENCES biz_document(id),
    business_event_id    TEXT    REFERENCES biz_business_event(event_id),
    remark               TEXT    CHECK (remark IS NULL OR length(remark) <= 500),
    posted_at            TEXT,
    posted_by             INTEGER REFERENCES biz_operator(id),
    voided_at             TEXT,
    voided_by             INTEGER REFERENCES biz_operator(id),
    void_reason           TEXT    CHECK (void_reason IS NULL OR length(void_reason) <= 500),
    version               INTEGER NOT NULL DEFAULT 0 CHECK (version >= 0),
    created_at            TEXT    NOT NULL CHECK (created_at GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]'),
    updated_at            TEXT    NOT NULL CHECK (updated_at GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]'),
    CHECK (status <> 'VOIDED' OR (voided_at IS NOT NULL AND void_reason IS NOT NULL)),
    CHECK (status <> 'POSTED' OR (posted_at IS NOT NULL AND posted_by IS NOT NULL))
);

CREATE INDEX ix_biz_document_type_status_date ON biz_document(document_type, status, document_date);
CREATE INDEX ix_biz_document_party_date ON biz_document(party_id, document_date);
CREATE INDEX ix_biz_document_source ON biz_document(source_document_id);

CREATE TABLE biz_document_line (
    id                     INTEGER PRIMARY KEY,
    document_id            INTEGER NOT NULL REFERENCES biz_document(id),
    line_no                INTEGER NOT NULL CHECK (line_no > 0),
    sku_id                 INTEGER NOT NULL REFERENCES biz_sku(id),
    unit_id                INTEGER NOT NULL REFERENCES biz_unit(id),
    conversion_numerator   INTEGER NOT NULL CHECK (conversion_numerator > 0),
    conversion_denominator INTEGER NOT NULL CHECK (conversion_denominator > 0),
    quantity_scaled        INTEGER NOT NULL CHECK (quantity_scaled > 0),
    unit_price_scaled      INTEGER NOT NULL CHECK (unit_price_scaled >= 0),
    amount_minor           INTEGER NOT NULL CHECK (amount_minor >= 0),
    tax_rate_bp            INTEGER NOT NULL DEFAULT 0 CHECK (tax_rate_bp BETWEEN 0 AND 10000),
    description_snapshot   TEXT CHECK (description_snapshot IS NULL OR length(description_snapshot) <= 300),
    source_line_id         INTEGER REFERENCES biz_document_line(id),
    created_at             TEXT NOT NULL CHECK (created_at GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]'),
    UNIQUE (document_id, line_no)
);

CREATE INDEX ix_biz_document_line_document ON biz_document_line(document_id, line_no);
CREATE INDEX ix_biz_document_line_sku ON biz_document_line(sku_id);

CREATE TABLE biz_document_status_history (
    id           INTEGER PRIMARY KEY,
    document_id  INTEGER NOT NULL REFERENCES biz_document(id),
    from_status  TEXT,
    to_status    TEXT    NOT NULL CHECK (to_status IN ('DRAFT','SUBMITTED','APPROVED','POSTED','VOIDED')),
    action       TEXT    NOT NULL CHECK (length(trim(action)) BETWEEN 1 AND 40),
    operator_id  INTEGER NOT NULL REFERENCES biz_operator(id),
    reason       TEXT    CHECK (reason IS NULL OR length(reason) <= 500),
    event_id     TEXT    REFERENCES biz_business_event(event_id),
    occurred_at  TEXT    NOT NULL CHECK (occurred_at GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]')
);

CREATE INDEX ix_biz_document_status_history_doc ON biz_document_status_history(document_id, occurred_at);

CREATE TABLE biz_document_link (
    id                INTEGER PRIMARY KEY,
    from_document_id  INTEGER NOT NULL REFERENCES biz_document(id),
    to_document_id    INTEGER NOT NULL REFERENCES biz_document(id),
    link_type         TEXT    NOT NULL CHECK (link_type IN ('SOURCE','RETURN_OF','SETTLEMENT')),
    created_at        TEXT    NOT NULL CHECK (created_at GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]'),
    CHECK (from_document_id <> to_document_id),
    UNIQUE (from_document_id, to_document_id, link_type)
);

CREATE TABLE biz_stock_ledger (
    id                INTEGER PRIMARY KEY,
    document_id       INTEGER NOT NULL REFERENCES biz_document(id),
    document_line_id  INTEGER NOT NULL REFERENCES biz_document_line(id),
    sku_id            INTEGER NOT NULL REFERENCES biz_sku(id),
    warehouse_id      INTEGER NOT NULL REFERENCES biz_warehouse(id),
    direction         TEXT    NOT NULL CHECK (direction IN ('IN','OUT')),
    quantity_scaled   INTEGER NOT NULL CHECK (quantity_scaled > 0),
    unit_cost_scaled  INTEGER CHECK (unit_cost_scaled IS NULL OR unit_cost_scaled >= 0),
    amount_minor      INTEGER CHECK (amount_minor IS NULL OR amount_minor >= 0),
    business_event_id TEXT    NOT NULL REFERENCES biz_business_event(event_id),
    created_at        TEXT    NOT NULL CHECK (created_at GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]'),
    UNIQUE (document_line_id, direction, warehouse_id)
);

CREATE INDEX ix_biz_stock_ledger_sku_time ON biz_stock_ledger(sku_id, warehouse_id, created_at);

CREATE TABLE biz_stock_balance (
    sku_id          INTEGER NOT NULL REFERENCES biz_sku(id),
    warehouse_id    INTEGER NOT NULL REFERENCES biz_warehouse(id),
    quantity_scaled INTEGER NOT NULL DEFAULT 0 CHECK (quantity_scaled >= 0),
    updated_at      TEXT    NOT NULL CHECK (updated_at GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]'),
    PRIMARY KEY (sku_id, warehouse_id)
);

CREATE TABLE biz_cost_pending (
    id                INTEGER PRIMARY KEY,
    document_id       INTEGER NOT NULL REFERENCES biz_document(id),
    document_line_id  INTEGER NOT NULL UNIQUE REFERENCES biz_document_line(id),
    sku_id            INTEGER NOT NULL REFERENCES biz_sku(id),
    quantity_scaled   INTEGER NOT NULL CHECK (quantity_scaled > 0),
    status            TEXT    NOT NULL DEFAULT 'PENDING'
                      CHECK (status IN ('PENDING','READY','FAILED')),
    reason            TEXT    CHECK (reason IS NULL OR length(reason) <= 500),
    created_at        TEXT    NOT NULL CHECK (created_at GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]'),
    updated_at        TEXT    NOT NULL CHECK (updated_at GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]')
);

CREATE INDEX ix_biz_cost_pending_status ON biz_cost_pending(status, document_id);

CREATE TABLE biz_journal_pending (
    id           INTEGER PRIMARY KEY,
    document_id  INTEGER NOT NULL REFERENCES biz_document(id),
    event_id     TEXT    NOT NULL REFERENCES biz_business_event(event_id),
    status       TEXT    NOT NULL DEFAULT 'PENDING'
                 CHECK (status IN ('PENDING','READY','FAILED')),
    reason       TEXT    CHECK (reason IS NULL OR length(reason) <= 500),
    created_at   TEXT    NOT NULL CHECK (created_at GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]'),
    updated_at   TEXT    NOT NULL CHECK (updated_at GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]'),
    UNIQUE (document_id, event_id)
);

CREATE TABLE biz_receivable (
    id                     INTEGER PRIMARY KEY,
    document_id            INTEGER NOT NULL UNIQUE REFERENCES biz_document(id),
    party_id               INTEGER NOT NULL REFERENCES biz_party(id),
    original_amount_minor  INTEGER NOT NULL CHECK (original_amount_minor > 0),
    received_minor         INTEGER NOT NULL DEFAULT 0 CHECK (received_minor >= 0),
    balance_minor          INTEGER NOT NULL CHECK (balance_minor >= 0),
    status                 TEXT    NOT NULL DEFAULT 'OPEN'
                           CHECK (status IN ('OPEN','PARTIAL','CLOSED','VOID')),
    due_date               TEXT    CHECK (due_date IS NULL OR due_date GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9]'),
    created_at             TEXT    NOT NULL CHECK (created_at GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]'),
    updated_at             TEXT    NOT NULL CHECK (updated_at GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]'),
    CHECK (received_minor <= original_amount_minor),
    CHECK (balance_minor = original_amount_minor - received_minor)
);

CREATE INDEX ix_biz_receivable_party_status ON biz_receivable(party_id, status);

CREATE TABLE biz_payment (
    id                INTEGER PRIMARY KEY,
    payment_no        TEXT    NOT NULL UNIQUE CHECK (length(trim(payment_no)) BETWEEN 1 AND 50),
    party_id          INTEGER NOT NULL REFERENCES biz_party(id),
    fund_account_id   INTEGER NOT NULL REFERENCES biz_fund_account(id),
    amount_minor      INTEGER NOT NULL CHECK (amount_minor > 0),
    allocated_minor   INTEGER NOT NULL DEFAULT 0 CHECK (allocated_minor >= 0),
    status            TEXT    NOT NULL DEFAULT 'OPEN'
                      CHECK (status IN ('OPEN','PARTIAL','ALLOCATED','VOID')),
    payment_date      TEXT    NOT NULL CHECK (payment_date GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9]'),
    operator_id       INTEGER NOT NULL REFERENCES biz_operator(id),
    business_event_id TEXT    NOT NULL REFERENCES biz_business_event(event_id),
    created_at        TEXT    NOT NULL CHECK (created_at GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]'),
    updated_at        TEXT    NOT NULL CHECK (updated_at GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]'),
    CHECK (allocated_minor <= amount_minor)
);

CREATE INDEX ix_biz_payment_party_date ON biz_payment(party_id, payment_date);

CREATE TABLE biz_settlement_allocation (
    id             INTEGER PRIMARY KEY,
    payment_id     INTEGER NOT NULL REFERENCES biz_payment(id),
    receivable_id  INTEGER NOT NULL REFERENCES biz_receivable(id),
    amount_minor   INTEGER NOT NULL CHECK (amount_minor > 0),
    created_at     TEXT    NOT NULL CHECK (created_at GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]'),
    UNIQUE (payment_id, receivable_id)
);

CREATE INDEX ix_biz_settlement_receivable ON biz_settlement_allocation(receivable_id);

CREATE TABLE biz_fund_ledger (
    id                INTEGER PRIMARY KEY,
    fund_account_id   INTEGER NOT NULL REFERENCES biz_fund_account(id),
    direction         TEXT    NOT NULL CHECK (direction IN ('IN','OUT')),
    amount_minor      INTEGER NOT NULL CHECK (amount_minor > 0),
    payment_id        INTEGER NOT NULL REFERENCES biz_payment(id),
    business_event_id TEXT    NOT NULL REFERENCES biz_business_event(event_id),
    created_at        TEXT    NOT NULL CHECK (created_at GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]'),
    UNIQUE (payment_id, direction)
);

CREATE INDEX ix_biz_fund_ledger_account_time ON biz_fund_ledger(fund_account_id, created_at);
