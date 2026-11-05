-- =============================================================================
-- Billing V10 — P3-C/D 凭证、科目、期间关闭
--
-- 前置：V9（73 表，schema v9）
-- 范围：TEST_CHART_V1 科目、凭证/分录、制证规则元数据、制证失败、期间关闭。
-- 边界：不宣称法定准则/税务合规；科目只用于通用复式引擎验证。
-- =============================================================================

CREATE TABLE biz_account (
    id             INTEGER PRIMARY KEY,
    code           TEXT    NOT NULL UNIQUE CHECK (length(trim(code)) BETWEEN 1 AND 20),
    name           TEXT    NOT NULL CHECK (length(trim(name)) BETWEEN 1 AND 80),
    account_type   TEXT    NOT NULL CHECK (account_type IN ('ASSET','LIABILITY','EQUITY','REVENUE','EXPENSE')),
    normal_side    TEXT    NOT NULL CHECK (normal_side IN ('DEBIT','CREDIT')),
    parent_code    TEXT    CHECK (parent_code IS NULL OR length(trim(parent_code)) BETWEEN 1 AND 20),
    active         INTEGER NOT NULL DEFAULT 1 CHECK (active IN (0,1)),
    created_at     TEXT    NOT NULL CHECK (created_at GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]')
);

CREATE TABLE biz_accounting_rule (
    id             INTEGER PRIMARY KEY,
    rule_code      TEXT    NOT NULL CHECK (length(trim(rule_code)) BETWEEN 1 AND 60),
    version        INTEGER NOT NULL CHECK (version > 0),
    event_type     TEXT    NOT NULL CHECK (length(trim(event_type)) BETWEEN 1 AND 60),
    description    TEXT    NOT NULL CHECK (length(trim(description)) BETWEEN 1 AND 300),
    active         INTEGER NOT NULL DEFAULT 1 CHECK (active IN (0,1)),
    created_at     TEXT    NOT NULL CHECK (created_at GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]'),
    UNIQUE (rule_code, version)
);

CREATE TABLE biz_voucher (
    id                    INTEGER PRIMARY KEY,
    voucher_no            TEXT    NOT NULL UNIQUE CHECK (length(trim(voucher_no)) BETWEEN 1 AND 50),
    voucher_date          TEXT    NOT NULL CHECK (voucher_date GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9]'),
    period_key            TEXT    NOT NULL CHECK (length(trim(period_key)) BETWEEN 1 AND 20),
    status                TEXT    NOT NULL DEFAULT 'DRAFT' CHECK (status IN ('DRAFT','POSTED','REVERSED')),
    source_type           TEXT    NOT NULL CHECK (length(trim(source_type)) BETWEEN 1 AND 40),
    source_id             INTEGER NOT NULL CHECK (source_id > 0),
    event_type            TEXT    NOT NULL CHECK (length(trim(event_type)) BETWEEN 1 AND 60),
    rule_code             TEXT    NOT NULL CHECK (length(trim(rule_code)) BETWEEN 1 AND 60),
    rule_version          INTEGER NOT NULL CHECK (rule_version > 0),
    description           TEXT    NOT NULL CHECK (length(trim(description)) BETWEEN 1 AND 300),
    total_debit_minor     INTEGER NOT NULL DEFAULT 0 CHECK (total_debit_minor >= 0),
    total_credit_minor    INTEGER NOT NULL DEFAULT 0 CHECK (total_credit_minor >= 0),
    operator_id           INTEGER NOT NULL REFERENCES biz_operator(id),
    business_event_id     TEXT    NOT NULL REFERENCES biz_business_event(event_id),
    reversal_of_voucher_id INTEGER REFERENCES biz_voucher(id),
    reversed_by_voucher_id INTEGER REFERENCES biz_voucher(id),
    created_at            TEXT    NOT NULL CHECK (created_at GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]'),
    posted_at             TEXT,
    posted_by             INTEGER REFERENCES biz_operator(id),
    CHECK (total_debit_minor = total_credit_minor),
    UNIQUE (source_type, source_id, event_type, rule_code, rule_version)
);

CREATE INDEX ix_biz_voucher_period ON biz_voucher(period_key, status, voucher_date);
CREATE INDEX ix_biz_voucher_source ON biz_voucher(source_type, source_id);

CREATE TABLE biz_voucher_line (
    id                INTEGER PRIMARY KEY,
    voucher_id        INTEGER NOT NULL REFERENCES biz_voucher(id),
    line_no           INTEGER NOT NULL CHECK (line_no > 0),
    account_id        INTEGER NOT NULL REFERENCES biz_account(id),
    account_code      TEXT    NOT NULL CHECK (length(trim(account_code)) BETWEEN 1 AND 20),
    side              TEXT    NOT NULL CHECK (side IN ('DEBIT','CREDIT')),
    amount_minor      INTEGER NOT NULL CHECK (amount_minor > 0),
    party_id          INTEGER REFERENCES biz_party(id),
    fund_account_id   INTEGER REFERENCES biz_fund_account(id),
    warehouse_id      INTEGER REFERENCES biz_warehouse(id),
    description       TEXT    CHECK (description IS NULL OR length(description) <= 300),
    source_event_id   TEXT,
    created_at        TEXT    NOT NULL CHECK (created_at GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]'),
    UNIQUE (voucher_id, line_no)
);

CREATE INDEX ix_biz_voucher_line_account ON biz_voucher_line(account_id, voucher_id);

CREATE TABLE biz_voucher_failure (
    id             INTEGER PRIMARY KEY,
    source_type    TEXT    NOT NULL CHECK (length(trim(source_type)) BETWEEN 1 AND 40),
    source_id      INTEGER NOT NULL CHECK (source_id > 0),
    event_type     TEXT    NOT NULL CHECK (length(trim(event_type)) BETWEEN 1 AND 60),
    rule_code      TEXT    NOT NULL CHECK (length(trim(rule_code)) BETWEEN 1 AND 60),
    rule_version   INTEGER NOT NULL CHECK (rule_version > 0),
    error_message  TEXT    NOT NULL CHECK (length(trim(error_message)) BETWEEN 1 AND 1000),
    status         TEXT    NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN','RESOLVED')),
    attempts       INTEGER NOT NULL DEFAULT 1 CHECK (attempts > 0),
    created_at     TEXT    NOT NULL CHECK (created_at GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]'),
    updated_at     TEXT    NOT NULL CHECK (updated_at GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]'),
    UNIQUE (source_type, source_id, event_type, rule_code, rule_version)
);

CREATE TABLE biz_period_close (
    period_key     TEXT    PRIMARY KEY CHECK (length(trim(period_key)) BETWEEN 1 AND 20),
    status         TEXT    NOT NULL CHECK (status IN ('CLOSED','REOPENED')),
    closed_at      TEXT    CHECK (closed_at IS NULL OR closed_at GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]'),
    closed_by      INTEGER REFERENCES biz_operator(id),
    reopened_at    TEXT    CHECK (reopened_at IS NULL OR reopened_at GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]'),
    reopened_by    INTEGER REFERENCES biz_operator(id),
    reason         TEXT    CHECK (reason IS NULL OR length(reason) <= 500),
    updated_at     TEXT    NOT NULL CHECK (updated_at GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]')
);

-- TEST_CHART_V1：仅用于通用复式引擎验证，不是客户/准则确认的正式科目表。
INSERT INTO biz_account(code,name,account_type,normal_side,parent_code,active,created_at) VALUES
('1001','库存现金','ASSET','DEBIT',NULL,1,'2026-11-05 00:00:00'),
('1002','银行存款','ASSET','DEBIT',NULL,1,'2026-11-05 00:00:00'),
('1101','应收账款','ASSET','DEBIT',NULL,1,'2026-11-05 00:00:00'),
('1201','库存商品','ASSET','DEBIT',NULL,1,'2026-11-05 00:00:00'),
('1301','预付账款','ASSET','DEBIT',NULL,1,'2026-11-05 00:00:00'),
('2001','应付账款','LIABILITY','CREDIT',NULL,1,'2026-11-05 00:00:00'),
('2101','预收账款','LIABILITY','CREDIT',NULL,1,'2026-11-05 00:00:00'),
('3001','留存收益','EQUITY','CREDIT',NULL,1,'2026-11-05 00:00:00'),
('4001','主营业务收入','REVENUE','CREDIT',NULL,1,'2026-11-05 00:00:00'),
('4101','销售退回','REVENUE','DEBIT',NULL,1,'2026-11-05 00:00:00'),
('4201','其他收入','REVENUE','CREDIT',NULL,1,'2026-11-05 00:00:00'),
('5001','主营业务成本','EXPENSE','DEBIT',NULL,1,'2026-11-05 00:00:00'),
('5101','存货盘亏/报损','EXPENSE','DEBIT',NULL,1,'2026-11-05 00:00:00'),
('5102','存货盘盈','REVENUE','CREDIT',NULL,1,'2026-11-05 00:00:00'),
('5201','经营费用','EXPENSE','DEBIT',NULL,1,'2026-11-05 00:00:00'),
('5301','存货成本差异','EXPENSE','DEBIT',NULL,1,'2026-11-05 00:00:00');

INSERT INTO biz_accounting_rule(rule_code,version,event_type,description,active,created_at) VALUES
('DOC_PURCHASE_V1',1,'PURCHASE_RECEIPT','采购入库：借库存商品/贷应付账款',1,'2026-11-05 00:00:00'),
('DOC_PURCHASE_RETURN_V1',1,'PURCHASE_RETURN','采购退货：借应付账款/贷库存商品',1,'2026-11-05 00:00:00'),
('DOC_SALE_V1',1,'SALE','销售：借应收/贷收入；借成本/贷库存',1,'2026-11-05 00:00:00'),
('DOC_SALE_RETURN_V1',1,'SALE_RETURN','销售退货：借销售退回/贷应收；借库存/贷成本',1,'2026-11-05 00:00:00'),
('DOC_TRANSFER_V1',1,'TRANSFER','调拨：借目标库存/贷来源库存',1,'2026-11-05 00:00:00'),
('DOC_STOCKTAKE_V1',1,'STOCKTAKE','盘点：盘盈/盘亏',1,'2026-11-05 00:00:00'),
('DOC_EXPENSE_V1',1,'DAMAGE','报损/领料：借费用/贷库存',1,'2026-11-05 00:00:00'),
('OP_RECEIPT_V1',1,'FUND_RECEIPT','收款：借现金银行/贷预收账款',1,'2026-11-05 00:00:00'),
('OP_DISBURSEMENT_V1',1,'FUND_DISBURSEMENT','付款：借预付账款/贷现金银行',1,'2026-11-05 00:00:00'),
('OP_AR_ALLOC_V1',1,'RECEIVABLE_ALLOCATION','核销预收：借预收/贷应收',1,'2026-11-05 00:00:00'),
('OP_AP_ALLOC_V1',1,'PAYABLE_ALLOCATION','核销预付：借应付/贷预付',1,'2026-11-05 00:00:00'),
('OP_OFFSET_V1',1,'AR_AP_OFFSET','抵销：借应付/贷应收',1,'2026-11-05 00:00:00'),
('OP_FUND_TRANSFER_V1',1,'INTERNAL_FUND_TRANSFER','内部转账：借转入/贷转出',1,'2026-11-05 00:00:00'),
('OP_REFUND_V1',1,'REFUND_EXECUTED','退款：按方向冲往来/资金',1,'2026-11-05 00:00:00'),
('OP_REVERSAL_V1',1,'FUND_REVERSAL','资金冲正：反向分录',1,'2026-11-05 00:00:00');
