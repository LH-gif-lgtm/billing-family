-- =============================================================================
-- Billing V7 — F2 往来与资金闭环
--
-- 前置：V6（61 表，schema v6）
-- 范围：应收应付原额留痕、人工抵销、商贸内部转账、资金撤销、供应商退款方向。
-- 边界：不改家庭表；AR/AP 重建前后执行外键一致性检查（Migrator 层）。
-- =============================================================================

-- 应收/应付：原额（gross）从此不可被退货/抵销覆盖；退货与抵销分别累计。
-- 旧库中已经发生的退货无法只靠净额还原，这里从已过账退货单重建 gross/returned。
CREATE TABLE biz_receivable_v7 (
    id                     INTEGER PRIMARY KEY,
    document_id            INTEGER NOT NULL UNIQUE REFERENCES biz_document(id),
    party_id               INTEGER NOT NULL REFERENCES biz_party(id),
    gross_amount_minor     INTEGER NOT NULL CHECK (gross_amount_minor > 0),
    original_amount_minor  INTEGER NOT NULL CHECK (original_amount_minor >= 0),
    received_minor         INTEGER NOT NULL DEFAULT 0 CHECK (received_minor >= 0),
    returned_minor         INTEGER NOT NULL DEFAULT 0 CHECK (returned_minor >= 0),
    offset_minor           INTEGER NOT NULL DEFAULT 0 CHECK (offset_minor >= 0),
    balance_minor          INTEGER NOT NULL CHECK (balance_minor >= 0),
    status                 TEXT    NOT NULL DEFAULT 'OPEN'
                           CHECK (status IN ('OPEN','PARTIAL','CLOSED','VOID')),
    due_date               TEXT    CHECK (due_date IS NULL OR due_date GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9]'),
    created_at             TEXT    NOT NULL CHECK (created_at GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]'),
    updated_at             TEXT    NOT NULL CHECK (updated_at GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]'),
    CHECK (original_amount_minor + returned_minor + offset_minor = gross_amount_minor),
    CHECK (received_minor <= original_amount_minor),
    CHECK (balance_minor = original_amount_minor - received_minor)
);

INSERT INTO biz_receivable_v7(id, document_id, party_id, gross_amount_minor,
                              original_amount_minor, received_minor, returned_minor,
                              offset_minor, balance_minor, status, due_date,
                              created_at, updated_at)
SELECT r.id, r.document_id, r.party_id,
       r.original_amount_minor + IFNULL((
           SELECT SUM(d.total_amount_minor) FROM biz_document d
           WHERE d.source_document_id = r.document_id
             AND d.document_type = 'SALE' AND d.document_subtype = 'SALE_RETURN'
             AND d.status = 'POSTED'), 0),
       r.original_amount_minor, r.received_minor,
       IFNULL((
           SELECT SUM(d.total_amount_minor) FROM biz_document d
           WHERE d.source_document_id = r.document_id
             AND d.document_type = 'SALE' AND d.document_subtype = 'SALE_RETURN'
             AND d.status = 'POSTED'), 0),
       0, r.balance_minor, r.status, r.due_date, r.created_at, r.updated_at
FROM biz_receivable r;

DROP TABLE biz_receivable;
ALTER TABLE biz_receivable_v7 RENAME TO biz_receivable;
CREATE INDEX ix_biz_receivable_party_status ON biz_receivable(party_id, status);

CREATE TABLE biz_payable_v7 (
    id                     INTEGER PRIMARY KEY,
    document_id            INTEGER NOT NULL UNIQUE REFERENCES biz_document(id),
    party_id               INTEGER NOT NULL REFERENCES biz_party(id),
    gross_amount_minor     INTEGER NOT NULL CHECK (gross_amount_minor > 0),
    original_amount_minor  INTEGER NOT NULL CHECK (original_amount_minor >= 0),
    paid_minor             INTEGER NOT NULL DEFAULT 0 CHECK (paid_minor >= 0),
    returned_minor         INTEGER NOT NULL DEFAULT 0 CHECK (returned_minor >= 0),
    offset_minor           INTEGER NOT NULL DEFAULT 0 CHECK (offset_minor >= 0),
    balance_minor          INTEGER NOT NULL CHECK (balance_minor >= 0),
    status                 TEXT    NOT NULL DEFAULT 'OPEN'
                           CHECK (status IN ('OPEN','PARTIAL','CLOSED','VOID')),
    due_date               TEXT    CHECK (due_date IS NULL OR due_date GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9]'),
    created_at             TEXT    NOT NULL CHECK (created_at GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]'),
    updated_at             TEXT    NOT NULL CHECK (updated_at GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]'),
    CHECK (original_amount_minor + returned_minor + offset_minor = gross_amount_minor),
    CHECK (paid_minor <= original_amount_minor),
    CHECK (balance_minor = original_amount_minor - paid_minor)
);

INSERT INTO biz_payable_v7(id, document_id, party_id, gross_amount_minor,
                           original_amount_minor, paid_minor, returned_minor,
                           offset_minor, balance_minor, status, due_date,
                           created_at, updated_at)
SELECT p.id, p.document_id, p.party_id,
       p.original_amount_minor + IFNULL((
           SELECT SUM(d.total_amount_minor) FROM biz_document d
           WHERE d.source_document_id = p.document_id
             AND d.document_type = 'PURCHASE' AND d.document_subtype = 'PURCHASE_RETURN'
             AND d.status = 'POSTED'), 0),
       p.original_amount_minor, p.paid_minor,
       IFNULL((
           SELECT SUM(d.total_amount_minor) FROM biz_document d
           WHERE d.source_document_id = p.document_id
             AND d.document_type = 'PURCHASE' AND d.document_subtype = 'PURCHASE_RETURN'
             AND d.status = 'POSTED'), 0),
       0, p.balance_minor, p.status, p.due_date, p.created_at, p.updated_at
FROM biz_payable p;

DROP TABLE biz_payable;
ALTER TABLE biz_payable_v7 RENAME TO biz_payable;
CREATE INDEX ix_biz_payable_party_status ON biz_payable(party_id, status);

-- 已核销分配被冲正时只追加 reversed_minor，不删除历史分配行。
ALTER TABLE biz_settlement_allocation ADD COLUMN reversed_minor INTEGER NOT NULL DEFAULT 0
    CHECK (reversed_minor >= 0 AND reversed_minor <= amount_minor);
ALTER TABLE biz_payable_allocation ADD COLUMN reversed_minor INTEGER NOT NULL DEFAULT 0
    CHECK (reversed_minor >= 0 AND reversed_minor <= amount_minor);

ALTER TABLE biz_refund ADD COLUMN refund_direction TEXT NOT NULL DEFAULT 'OUT'
    CHECK (refund_direction IN ('OUT','IN'));
ALTER TABLE biz_refund ADD COLUMN refund_type TEXT NOT NULL DEFAULT 'CUSTOMER'
    CHECK (refund_type IN ('CUSTOMER','SUPPLIER'));
ALTER TABLE biz_refund_fund_ledger ADD COLUMN direction TEXT NOT NULL DEFAULT 'OUT'
    CHECK (direction IN ('OUT','IN'));

CREATE TABLE biz_offset (
    id             INTEGER PRIMARY KEY,
    offset_no      TEXT    NOT NULL UNIQUE CHECK (length(trim(offset_no)) BETWEEN 1 AND 50),
    party_id       INTEGER NOT NULL REFERENCES biz_party(id),
    receivable_id  INTEGER NOT NULL REFERENCES biz_receivable(id),
    payable_id     INTEGER NOT NULL REFERENCES biz_payable(id),
    amount_minor   INTEGER NOT NULL CHECK (amount_minor > 0),
    status         TEXT    NOT NULL DEFAULT 'POSTED' CHECK (status IN ('POSTED','VOID')),
    operator_id    INTEGER NOT NULL REFERENCES biz_operator(id),
    business_event_id TEXT NOT NULL REFERENCES biz_business_event(event_id),
    created_at     TEXT    NOT NULL CHECK (created_at GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]'),
    UNIQUE (receivable_id, payable_id)
);

CREATE TABLE biz_fund_transfer (
    id             INTEGER PRIMARY KEY,
    transfer_no    TEXT    NOT NULL UNIQUE CHECK (length(trim(transfer_no)) BETWEEN 1 AND 50),
    from_account_id INTEGER NOT NULL REFERENCES biz_fund_account(id),
    to_account_id   INTEGER NOT NULL REFERENCES biz_fund_account(id),
    amount_minor   INTEGER NOT NULL CHECK (amount_minor > 0),
    transfer_date  TEXT    NOT NULL CHECK (transfer_date GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9]'),
    status         TEXT    NOT NULL DEFAULT 'POSTED' CHECK (status IN ('POSTED','VOID')),
    operator_id    INTEGER NOT NULL REFERENCES biz_operator(id),
    business_event_id TEXT NOT NULL REFERENCES biz_business_event(event_id),
    created_at     TEXT    NOT NULL CHECK (created_at GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]'),
    CHECK (from_account_id <> to_account_id)
);

CREATE TABLE biz_fund_transfer_ledger (
    id             INTEGER PRIMARY KEY,
    transfer_id    INTEGER NOT NULL REFERENCES biz_fund_transfer(id),
    fund_account_id INTEGER NOT NULL REFERENCES biz_fund_account(id),
    direction      TEXT    NOT NULL CHECK (direction IN ('IN','OUT')),
    amount_minor   INTEGER NOT NULL CHECK (amount_minor > 0),
    business_event_id TEXT NOT NULL REFERENCES biz_business_event(event_id),
    created_at     TEXT    NOT NULL CHECK (created_at GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]'),
    UNIQUE (transfer_id, direction)
);

CREATE TABLE biz_fund_reversal (
    id             INTEGER PRIMARY KEY,
    reversal_no    TEXT    NOT NULL UNIQUE CHECK (length(trim(reversal_no)) BETWEEN 1 AND 50),
    source_type    TEXT    NOT NULL CHECK (source_type IN ('PAYMENT','DISBURSEMENT','REFUND')),
    source_id      INTEGER NOT NULL,
    amount_minor   INTEGER NOT NULL CHECK (amount_minor > 0),
    status         TEXT    NOT NULL DEFAULT 'POSTED' CHECK (status IN ('POSTED','VOID')),
    reason         TEXT    NOT NULL CHECK (length(trim(reason)) BETWEEN 1 AND 500),
    operator_id    INTEGER NOT NULL REFERENCES biz_operator(id),
    business_event_id TEXT NOT NULL REFERENCES biz_business_event(event_id),
    created_at     TEXT    NOT NULL CHECK (created_at GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]'),
    UNIQUE (source_type, source_id)
);

CREATE TABLE biz_fund_reversal_ledger (
    id             INTEGER PRIMARY KEY,
    reversal_id    INTEGER NOT NULL UNIQUE REFERENCES biz_fund_reversal(id),
    fund_account_id INTEGER NOT NULL REFERENCES biz_fund_account(id),
    direction      TEXT    NOT NULL CHECK (direction IN ('IN','OUT')),
    amount_minor   INTEGER NOT NULL CHECK (amount_minor > 0),
    business_event_id TEXT NOT NULL REFERENCES biz_business_event(event_id),
    created_at     TEXT    NOT NULL CHECK (created_at GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]')
);
