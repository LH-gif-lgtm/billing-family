-- =============================================================================
-- Billing V11 — P3-FINAL F1/F2 凭证生命周期、手工/调整凭证
--
-- 前置：V10（79 表，schema v10）
-- 范围：凭证状态机、审批人/时间、状态历史、设置、手工凭证附件元数据。
-- 边界：不伪造历史审批人；不修改已过账凭证金额；不自动触碰真实账本。
-- =============================================================================

CREATE TABLE biz_accounting_setting (
    setting_key   TEXT PRIMARY KEY CHECK (length(trim(setting_key)) BETWEEN 1 AND 80),
    setting_value TEXT NOT NULL CHECK (length(trim(setting_value)) BETWEEN 1 AND 200),
    updated_at    TEXT NOT NULL CHECK (updated_at GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]')
);

INSERT INTO biz_accounting_setting(setting_key,setting_value,updated_at) VALUES
('voucher.workflow.mode','DIRECT','2026-11-05 00:00:00'),
('accounting.policy.version','TEST_POLICY_V1','2026-11-05 00:00:00');

CREATE TABLE biz_voucher_v11 (
    id                    INTEGER PRIMARY KEY,
    voucher_no            TEXT    NOT NULL UNIQUE CHECK (length(trim(voucher_no)) BETWEEN 1 AND 50),
    voucher_date          TEXT    NOT NULL CHECK (voucher_date GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9]'),
    period_key            TEXT    NOT NULL CHECK (length(trim(period_key)) BETWEEN 1 AND 20),
    status                TEXT    NOT NULL DEFAULT 'DRAFT'
                          CHECK (status IN ('DRAFT','PENDING_APPROVAL','APPROVED','POSTED','REJECTED','REVERSED')),
    voucher_type          TEXT    NOT NULL DEFAULT 'AUTO'
                          CHECK (voucher_type IN ('AUTO','MANUAL','OPENING','ADJUSTMENT')),
    workflow_mode         TEXT    NOT NULL DEFAULT 'DIRECT'
                          CHECK (workflow_mode IN ('DIRECT','SEPARATION')),
    source_type           TEXT    NOT NULL CHECK (length(trim(source_type)) BETWEEN 1 AND 40),
    source_id             INTEGER NOT NULL CHECK (source_id > 0),
    event_type            TEXT    NOT NULL CHECK (length(trim(event_type)) BETWEEN 1 AND 60),
    rule_code             TEXT    NOT NULL CHECK (length(trim(rule_code)) BETWEEN 1 AND 60),
    rule_version          INTEGER NOT NULL CHECK (rule_version > 0),
    description           TEXT    NOT NULL CHECK (length(trim(description)) BETWEEN 1 AND 300),
    reason                TEXT    CHECK (reason IS NULL OR length(reason) <= 500),
    control_account_used  INTEGER NOT NULL DEFAULT 0 CHECK (control_account_used IN (0,1)),
    total_debit_minor     INTEGER NOT NULL DEFAULT 0 CHECK (total_debit_minor >= 0),
    total_credit_minor    INTEGER NOT NULL DEFAULT 0 CHECK (total_credit_minor >= 0),
    operator_id           INTEGER NOT NULL REFERENCES biz_operator(id),
    business_event_id     TEXT    NOT NULL REFERENCES biz_business_event(event_id),
    reversal_of_voucher_id INTEGER REFERENCES biz_voucher_v11(id),
    reversed_by_voucher_id INTEGER REFERENCES biz_voucher_v11(id),
    submitted_at          TEXT,
    submitted_by          INTEGER REFERENCES biz_operator(id),
    approved_at           TEXT,
    approved_by           INTEGER REFERENCES biz_operator(id),
    rejected_at           TEXT,
    rejected_by           INTEGER REFERENCES biz_operator(id),
    rejection_reason      TEXT CHECK (rejection_reason IS NULL OR length(rejection_reason) <= 500),
    created_at            TEXT    NOT NULL CHECK (created_at GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]'),
    posted_at             TEXT,
    posted_by             INTEGER REFERENCES biz_operator(id),
    CHECK (total_debit_minor = total_credit_minor),
    UNIQUE (source_type, source_id, event_type, rule_code, rule_version)
);

INSERT INTO biz_voucher_v11(id,voucher_no,voucher_date,period_key,status,voucher_type,workflow_mode,
                            source_type,source_id,event_type,rule_code,rule_version,description,
                            reason,control_account_used,total_debit_minor,total_credit_minor,
                            operator_id,business_event_id,reversal_of_voucher_id,
                            reversed_by_voucher_id,created_at,posted_at,posted_by)
SELECT id,voucher_no,voucher_date,period_key,status,'AUTO','DIRECT',source_type,source_id,
       event_type,rule_code,rule_version,description,NULL,0,total_debit_minor,total_credit_minor,
       operator_id,business_event_id,reversal_of_voucher_id,reversed_by_voucher_id,
       created_at,posted_at,posted_by
FROM biz_voucher;

DROP TABLE biz_voucher;
ALTER TABLE biz_voucher_v11 RENAME TO biz_voucher;
CREATE INDEX ix_biz_voucher_period ON biz_voucher(period_key, status, voucher_date);
CREATE INDEX ix_biz_voucher_source ON biz_voucher(source_type, source_id);
CREATE INDEX ix_biz_voucher_approval ON biz_voucher(status, created_at);

CREATE TABLE biz_voucher_status_history (
    id          INTEGER PRIMARY KEY,
    voucher_id  INTEGER NOT NULL REFERENCES biz_voucher(id),
    from_status TEXT    NOT NULL CHECK (from_status IN ('DRAFT','PENDING_APPROVAL','APPROVED','POSTED','REJECTED','REVERSED','NONE')),
    to_status   TEXT    NOT NULL CHECK (to_status IN ('DRAFT','PENDING_APPROVAL','APPROVED','POSTED','REJECTED','REVERSED')),
    action      TEXT    NOT NULL CHECK (length(trim(action)) BETWEEN 1 AND 40),
    operator_id INTEGER NOT NULL REFERENCES biz_operator(id),
    reason      TEXT    CHECK (reason IS NULL OR length(reason) <= 500),
    created_at  TEXT    NOT NULL CHECK (created_at GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]')
);

CREATE INDEX ix_biz_voucher_status_history ON biz_voucher_status_history(voucher_id, id);

CREATE TABLE biz_voucher_attachment (
    id          INTEGER PRIMARY KEY,
    voucher_id  INTEGER NOT NULL REFERENCES biz_voucher(id),
    file_name   TEXT    NOT NULL CHECK (length(trim(file_name)) BETWEEN 1 AND 200),
    mime_type   TEXT    CHECK (mime_type IS NULL OR length(mime_type) <= 100),
    byte_size   INTEGER CHECK (byte_size IS NULL OR byte_size >= 0),
    storage_ref TEXT    NOT NULL CHECK (length(trim(storage_ref)) BETWEEN 1 AND 500),
    created_at  TEXT    NOT NULL CHECK (created_at GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]')
);
