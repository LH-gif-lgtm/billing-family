-- =============================================================================
-- Billing V8 — P3-A 非单据业务会计事件
--
-- 前置：V7（66 表，schema v7）
-- 范围：收付款、核销、退款、抵销、内部转账、资金冲正等无单据行业务的独立事件。
-- 边界：不重建 V7；不改家庭表；不生成凭证。
-- =============================================================================

CREATE TABLE biz_accounting_operation_event (
    id                 INTEGER PRIMARY KEY,
    parent_event_id    TEXT    NOT NULL REFERENCES biz_business_event(event_id),
    source_type        TEXT    NOT NULL CHECK (length(trim(source_type)) BETWEEN 1 AND 40),
    source_id          INTEGER NOT NULL CHECK (source_id > 0),
    event_type         TEXT    NOT NULL CHECK (length(trim(event_type)) BETWEEN 1 AND 60),
    payload_version    INTEGER NOT NULL DEFAULT 1 CHECK (payload_version > 0),
    party_id           INTEGER REFERENCES biz_party(id),
    fund_account_id    INTEGER REFERENCES biz_fund_account(id),
    amount_minor       INTEGER NOT NULL CHECK (amount_minor >= 0),
    direction          TEXT    NOT NULL DEFAULT 'NEUTRAL'
                       CHECK (direction IN ('IN','OUT','NEUTRAL')),
    cost_status        TEXT    NOT NULL DEFAULT 'NOT_APPLICABLE'
                       CHECK (cost_status IN ('PENDING','READY','FAILED','NOT_APPLICABLE')),
    journal_status     TEXT    NOT NULL DEFAULT 'PENDING'
                       CHECK (journal_status IN ('PENDING','READY','FAILED','NOT_APPLICABLE')),
    reversal_of_event_id INTEGER REFERENCES biz_accounting_operation_event(id),
    payload            TEXT,
    created_at         TEXT    NOT NULL CHECK (created_at GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]'),
    UNIQUE (source_type, source_id, event_type, payload_version)
);

CREATE INDEX ix_biz_accounting_operation_event_source
    ON biz_accounting_operation_event(source_type, source_id);
CREATE INDEX ix_biz_accounting_operation_event_journal
    ON biz_accounting_operation_event(journal_status, created_at);
