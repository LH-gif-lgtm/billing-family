-- =============================================================================
-- Billing V5 — P2-R：应付/付款、退款、P3 事件契约
--
-- 前置：V4（50 表，schema v4）
-- 范围：应付、供应商付款、付款核销、销售退货退款、退款资金流水、
--       应付/退款资金流水、业务事件契约字段。
-- 边界：追加表/列；不重建 V4，不改家庭表。
-- =============================================================================

CREATE TABLE biz_payable (
    id                     INTEGER PRIMARY KEY,
    document_id            INTEGER NOT NULL UNIQUE REFERENCES biz_document(id),
    party_id               INTEGER NOT NULL REFERENCES biz_party(id),
    original_amount_minor  INTEGER NOT NULL CHECK (original_amount_minor > 0),
    paid_minor             INTEGER NOT NULL DEFAULT 0 CHECK (paid_minor >= 0),
    balance_minor          INTEGER NOT NULL CHECK (balance_minor >= 0),
    status                 TEXT    NOT NULL DEFAULT 'OPEN'
                           CHECK (status IN ('OPEN','PARTIAL','CLOSED','VOID')),
    due_date               TEXT    CHECK (due_date IS NULL OR due_date GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9]'),
    created_at             TEXT    NOT NULL CHECK (created_at GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]'),
    updated_at             TEXT    NOT NULL CHECK (updated_at GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]'),
    CHECK (paid_minor <= original_amount_minor),
    CHECK (balance_minor = original_amount_minor - paid_minor)
);

CREATE INDEX ix_biz_payable_party_status ON biz_payable(party_id, status);

CREATE TABLE biz_disbursement (
    id                INTEGER PRIMARY KEY,
    disbursement_no   TEXT    NOT NULL UNIQUE CHECK (length(trim(disbursement_no)) BETWEEN 1 AND 50),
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

CREATE INDEX ix_biz_disbursement_party_date ON biz_disbursement(party_id, payment_date);

CREATE TABLE biz_payable_allocation (
    id               INTEGER PRIMARY KEY,
    disbursement_id  INTEGER NOT NULL REFERENCES biz_disbursement(id),
    payable_id       INTEGER NOT NULL REFERENCES biz_payable(id),
    amount_minor     INTEGER NOT NULL CHECK (amount_minor > 0),
    created_at       TEXT    NOT NULL CHECK (created_at GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]'),
    UNIQUE (disbursement_id, payable_id)
);

CREATE INDEX ix_biz_payable_allocation_payable ON biz_payable_allocation(payable_id);

CREATE TABLE biz_disbursement_fund_ledger (
    id                INTEGER PRIMARY KEY,
    fund_account_id   INTEGER NOT NULL REFERENCES biz_fund_account(id),
    amount_minor      INTEGER NOT NULL CHECK (amount_minor > 0),
    disbursement_id   INTEGER NOT NULL UNIQUE REFERENCES biz_disbursement(id),
    business_event_id TEXT    NOT NULL REFERENCES biz_business_event(event_id),
    created_at        TEXT    NOT NULL CHECK (created_at GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]')
);

CREATE INDEX ix_biz_disbursement_fund_account ON biz_disbursement_fund_ledger(fund_account_id, created_at);

CREATE TABLE biz_refund (
    id                 INTEGER PRIMARY KEY,
    return_document_id INTEGER NOT NULL UNIQUE REFERENCES biz_document(id),
    party_id           INTEGER NOT NULL REFERENCES biz_party(id),
    amount_minor       INTEGER NOT NULL CHECK (amount_minor > 0),
    refunded_minor     INTEGER NOT NULL DEFAULT 0 CHECK (refunded_minor >= 0),
    status             TEXT    NOT NULL DEFAULT 'PENDING'
                       CHECK (status IN ('PENDING','PARTIAL','POSTED','CANCELLED')),
    fund_account_id    INTEGER REFERENCES biz_fund_account(id),
    operator_id        INTEGER NOT NULL REFERENCES biz_operator(id),
    business_event_id  TEXT    NOT NULL REFERENCES biz_business_event(event_id),
    created_at         TEXT    NOT NULL CHECK (created_at GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]'),
    updated_at         TEXT    NOT NULL CHECK (updated_at GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]'),
    CHECK (refunded_minor <= amount_minor)
);

CREATE INDEX ix_biz_refund_party_status ON biz_refund(party_id, status);

CREATE TABLE biz_refund_fund_ledger (
    id                INTEGER PRIMARY KEY,
    fund_account_id   INTEGER NOT NULL REFERENCES biz_fund_account(id),
    amount_minor      INTEGER NOT NULL CHECK (amount_minor > 0),
    refund_id         INTEGER NOT NULL REFERENCES biz_refund(id),
    business_event_id TEXT    NOT NULL REFERENCES biz_business_event(event_id),
    created_at        TEXT    NOT NULL CHECK (created_at GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]')
);

CREATE INDEX ix_biz_refund_fund_account ON biz_refund_fund_ledger(fund_account_id, created_at);

-- P3 事件契约字段：追加列，不重建事件表；旧事件默认 v1/PENDING。
ALTER TABLE biz_business_event ADD COLUMN payload_version INTEGER NOT NULL DEFAULT 1;
ALTER TABLE biz_business_event ADD COLUMN source_document_id INTEGER;
ALTER TABLE biz_business_event ADD COLUMN source_line_id INTEGER;
ALTER TABLE biz_business_event ADD COLUMN cost_status TEXT NOT NULL DEFAULT 'PENDING';
ALTER TABLE biz_business_event ADD COLUMN journal_status TEXT NOT NULL DEFAULT 'PENDING';
ALTER TABLE biz_business_event ADD COLUMN reversal_of_event_id TEXT;
ALTER TABLE biz_business_event ADD COLUMN event_payload TEXT;
