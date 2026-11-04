-- =============================================================================
-- Billing V3 — 商贸持久化基础设施
--
-- 范围：单一经营主体、仓库、单位/换算、商品/SKU/条码、往来单位及角色、
--       商贸资金账户、幂等、业务事件、商贸审计。
-- 边界：只新增 biz_*/platform_* 表；不修改家庭表，不建跨域外键。
-- 约定：金额/数量/单价在数据库仍是 scaled INTEGER；时间 TEXT 'yyyy-MM-dd HH:mm:ss'。
-- 事务：本文件不写 BEGIN/COMMIT，由 Migrator 单版本事务控制。
-- =============================================================================

-- -----------------------------------------------------------------------------
-- 1. biz_entity：单一商贸经营主体（id 固定 1）
-- -----------------------------------------------------------------------------
CREATE TABLE biz_entity (
    id                       INTEGER PRIMARY KEY CHECK (id = 1),
    name                     TEXT    NOT NULL CHECK (length(trim(name)) BETWEEN 1 AND 120),
    unified_social_credit_code TEXT  CHECK (unified_social_credit_code IS NULL
                                            OR length(unified_social_credit_code) <= 30),
    tax_registration_no      TEXT    CHECK (tax_registration_no IS NULL
                                            OR length(tax_registration_no) <= 40),
    legal_representative     TEXT    CHECK (legal_representative IS NULL
                                            OR length(legal_representative) <= 60),
    address                  TEXT    CHECK (address IS NULL OR length(address) <= 300),
    phone                    TEXT    CHECK (phone IS NULL OR length(phone) <= 40),
    base_currency            TEXT    NOT NULL DEFAULT 'CNY'
                             CHECK (base_currency GLOB '[A-Z][A-Z][A-Z]'),
    accounting_standard      TEXT    NOT NULL DEFAULT 'SMALL_BUSINESS'
                             CHECK (accounting_standard IN ('SMALL_BUSINESS','GENERAL','CUSTOM')),
    fiscal_year_start_month  INTEGER NOT NULL DEFAULT 1
                             CHECK (fiscal_year_start_month BETWEEN 1 AND 12),
    status                   TEXT    NOT NULL DEFAULT 'ACTIVE'
                             CHECK (status IN ('ACTIVE','INACTIVE')),
    created_at               TEXT    NOT NULL CHECK (created_at GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]'),
    updated_at               TEXT    NOT NULL CHECK (updated_at GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]')
);

-- -----------------------------------------------------------------------------
-- 2. biz_warehouse：仓库；最多一个启用默认仓
-- -----------------------------------------------------------------------------
CREATE TABLE biz_warehouse (
    id          INTEGER PRIMARY KEY,
    code        TEXT    NOT NULL UNIQUE CHECK (length(trim(code)) BETWEEN 1 AND 32),
    name        TEXT    NOT NULL CHECK (length(trim(name)) BETWEEN 1 AND 80),
    address     TEXT    CHECK (address IS NULL OR length(address) <= 300),
    manager     TEXT    CHECK (manager IS NULL OR length(manager) <= 60),
    phone       TEXT    CHECK (phone IS NULL OR length(phone) <= 40),
    is_default  INTEGER NOT NULL DEFAULT 0 CHECK (is_default IN (0,1)),
    status      TEXT    NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE','INACTIVE')),
    created_at  TEXT    NOT NULL CHECK (created_at GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]'),
    updated_at  TEXT    NOT NULL CHECK (updated_at GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]')
);

CREATE UNIQUE INDEX ux_biz_warehouse_default
    ON biz_warehouse(is_default) WHERE is_default = 1 AND status = 'ACTIVE';
CREATE INDEX ix_biz_warehouse_status ON biz_warehouse(status, name);

-- -----------------------------------------------------------------------------
-- 3. biz_unit：计量单位
-- -----------------------------------------------------------------------------
CREATE TABLE biz_unit (
    id             INTEGER PRIMARY KEY,
    code           TEXT    NOT NULL UNIQUE CHECK (length(trim(code)) BETWEEN 1 AND 24),
    name           TEXT    NOT NULL CHECK (length(trim(name)) BETWEEN 1 AND 40),
    decimal_places INTEGER NOT NULL DEFAULT 0 CHECK (decimal_places BETWEEN 0 AND 6),
    status         TEXT    NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE','INACTIVE')),
    created_at     TEXT    NOT NULL CHECK (created_at GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]'),
    updated_at     TEXT    NOT NULL CHECK (updated_at GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]')
);

CREATE INDEX ix_biz_unit_status ON biz_unit(status, code);

-- -----------------------------------------------------------------------------
-- 4. biz_unit_conversion：单位固定换算（有理数，避免浮点）
-- -----------------------------------------------------------------------------
CREATE TABLE biz_unit_conversion (
    id             INTEGER PRIMARY KEY,
    from_unit_id   INTEGER NOT NULL REFERENCES biz_unit(id),
    to_unit_id     INTEGER NOT NULL REFERENCES biz_unit(id),
    numerator      INTEGER NOT NULL CHECK (numerator > 0),
    denominator    INTEGER NOT NULL CHECK (denominator > 0),
    created_at     TEXT    NOT NULL CHECK (created_at GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]'),
    CHECK (from_unit_id <> to_unit_id),
    UNIQUE (from_unit_id, to_unit_id)
);

-- -----------------------------------------------------------------------------
-- 5. biz_goods：商品/服务主数据
-- -----------------------------------------------------------------------------
CREATE TABLE biz_goods (
    id             INTEGER PRIMARY KEY,
    code           TEXT    NOT NULL UNIQUE CHECK (length(trim(code)) BETWEEN 1 AND 40),
    name           TEXT    NOT NULL CHECK (length(trim(name)) BETWEEN 1 AND 120),
    goods_type     TEXT    NOT NULL DEFAULT 'GOODS' CHECK (goods_type IN ('GOODS','SERVICE')),
    base_unit_id   INTEGER NOT NULL REFERENCES biz_unit(id),
    tax_rate_bp    INTEGER NOT NULL DEFAULT 0 CHECK (tax_rate_bp BETWEEN 0 AND 10000),
    status         TEXT    NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE','INACTIVE')),
    remark         TEXT    CHECK (remark IS NULL OR length(remark) <= 300),
    created_at     TEXT    NOT NULL CHECK (created_at GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]'),
    updated_at     TEXT    NOT NULL CHECK (updated_at GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]')
);

CREATE INDEX ix_biz_goods_status ON biz_goods(status, name);

-- -----------------------------------------------------------------------------
-- 6. biz_sku：规格/SKU；商品与 SKU 分离，未来多规格不破坏既有数据
-- -----------------------------------------------------------------------------
CREATE TABLE biz_sku (
    id            INTEGER PRIMARY KEY,
    goods_id      INTEGER NOT NULL REFERENCES biz_goods(id),
    sku_code      TEXT    NOT NULL UNIQUE CHECK (length(trim(sku_code)) BETWEEN 1 AND 50),
    spec          TEXT    CHECK (spec IS NULL OR length(spec) <= 200),
    base_unit_id  INTEGER NOT NULL REFERENCES biz_unit(id),
    status        TEXT    NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE','INACTIVE')),
    created_at    TEXT    NOT NULL CHECK (created_at GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]'),
    updated_at    TEXT    NOT NULL CHECK (updated_at GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]')
);

CREATE INDEX ix_biz_sku_goods ON biz_sku(goods_id, status);

-- -----------------------------------------------------------------------------
-- 7. biz_sku_unit：SKU 可用单位及到基础单位的固定换算
-- -----------------------------------------------------------------------------
CREATE TABLE biz_sku_unit (
    id           INTEGER PRIMARY KEY,
    sku_id       INTEGER NOT NULL REFERENCES biz_sku(id),
    unit_id      INTEGER NOT NULL REFERENCES biz_unit(id),
    numerator    INTEGER NOT NULL CHECK (numerator > 0),
    denominator  INTEGER NOT NULL CHECK (denominator > 0),
    is_base      INTEGER NOT NULL DEFAULT 0 CHECK (is_base IN (0,1)),
    created_at   TEXT    NOT NULL CHECK (created_at GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]'),
    UNIQUE (sku_id, unit_id)
);

CREATE UNIQUE INDEX ux_biz_sku_unit_base
    ON biz_sku_unit(sku_id) WHERE is_base = 1;

-- -----------------------------------------------------------------------------
-- 8. biz_sku_barcode：一条码一行，允许未来多条码
-- -----------------------------------------------------------------------------
CREATE TABLE biz_sku_barcode (
    id          INTEGER PRIMARY KEY,
    sku_id      INTEGER NOT NULL REFERENCES biz_sku(id),
    barcode     TEXT    NOT NULL UNIQUE CHECK (length(trim(barcode)) BETWEEN 1 AND 80),
    unit_id     INTEGER REFERENCES biz_unit(id),
    is_default  INTEGER NOT NULL DEFAULT 0 CHECK (is_default IN (0,1)),
    created_at  TEXT    NOT NULL CHECK (created_at GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]')
);

CREATE UNIQUE INDEX ux_biz_sku_barcode_default
    ON biz_sku_barcode(sku_id) WHERE is_default = 1;

-- -----------------------------------------------------------------------------
-- 9. biz_party：统一交易主体（客户/供应商）
-- -----------------------------------------------------------------------------
CREATE TABLE biz_party (
    id          INTEGER PRIMARY KEY,
    code        TEXT    NOT NULL UNIQUE CHECK (length(trim(code)) BETWEEN 1 AND 40),
    name        TEXT    NOT NULL CHECK (length(trim(name)) BETWEEN 1 AND 120),
    contact     TEXT    CHECK (contact IS NULL OR length(contact) <= 60),
    phone       TEXT    CHECK (phone IS NULL OR length(phone) <= 40),
    address     TEXT    CHECK (address IS NULL OR length(address) <= 300),
    tax_no      TEXT    CHECK (tax_no IS NULL OR length(tax_no) <= 40),
    status      TEXT    NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE','INACTIVE')),
    created_at  TEXT    NOT NULL CHECK (created_at GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]'),
    updated_at  TEXT    NOT NULL CHECK (updated_at GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]')
);

CREATE INDEX ix_biz_party_status ON biz_party(status, name);

-- -----------------------------------------------------------------------------
-- 10. biz_party_role：同一主体可同时是客户与供应商
-- -----------------------------------------------------------------------------
CREATE TABLE biz_party_role (
    party_id    INTEGER NOT NULL REFERENCES biz_party(id),
    role        TEXT    NOT NULL CHECK (role IN ('CUSTOMER','SUPPLIER')),
    created_at  TEXT    NOT NULL CHECK (created_at GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]'),
    PRIMARY KEY (party_id, role)
);

-- -----------------------------------------------------------------------------
-- 11. biz_fund_account：商贸资金账户基础结构（余额/流水留给 P2）
-- -----------------------------------------------------------------------------
CREATE TABLE biz_fund_account (
    id            INTEGER PRIMARY KEY,
    code          TEXT    NOT NULL UNIQUE CHECK (length(trim(code)) BETWEEN 1 AND 32),
    name          TEXT    NOT NULL CHECK (length(trim(name)) BETWEEN 1 AND 80),
    account_type  TEXT    NOT NULL CHECK (account_type IN ('CASH','BANK','WECHAT','ALIPAY','OTHER')),
    currency      TEXT    NOT NULL DEFAULT 'CNY' CHECK (currency GLOB '[A-Z][A-Z][A-Z]'),
    is_default    INTEGER NOT NULL DEFAULT 0 CHECK (is_default IN (0,1)),
    status        TEXT    NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE','INACTIVE')),
    remark        TEXT    CHECK (remark IS NULL OR length(remark) <= 200),
    created_at    TEXT    NOT NULL CHECK (created_at GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]'),
    updated_at    TEXT    NOT NULL CHECK (updated_at GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]')
);

CREATE UNIQUE INDEX ux_biz_fund_account_default
    ON biz_fund_account(is_default) WHERE is_default = 1 AND status = 'ACTIVE';
CREATE INDEX ix_biz_fund_account_status ON biz_fund_account(status, name);

-- -----------------------------------------------------------------------------
-- 12. platform_idempotency：幂等键/作用域/请求指纹/状态/结果
-- -----------------------------------------------------------------------------
CREATE TABLE platform_idempotency (
    id                  INTEGER PRIMARY KEY,
    scope               TEXT    NOT NULL CHECK (length(trim(scope)) BETWEEN 1 AND 32),
    idempotency_key     TEXT    NOT NULL CHECK (length(trim(idempotency_key)) BETWEEN 1 AND 200),
    operation           TEXT    NOT NULL CHECK (length(trim(operation)) BETWEEN 1 AND 80),
    request_fingerprint TEXT    NOT NULL
                        CHECK (length(request_fingerprint) = 64
                               AND request_fingerprint = lower(request_fingerprint)
                               AND request_fingerprint NOT GLOB '*[^0-9a-f]*'),
    status              TEXT    NOT NULL DEFAULT 'PENDING'
                        CHECK (status IN ('PENDING','COMPLETED','FAILED')),
    result_reference    TEXT    CHECK (result_reference IS NULL OR length(result_reference) <= 200),
    failure_reason      TEXT    CHECK (failure_reason IS NULL OR length(failure_reason) <= 500),
    created_at          TEXT    NOT NULL CHECK (created_at GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]'),
    updated_at          TEXT    NOT NULL CHECK (updated_at GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]'),
    UNIQUE (scope, idempotency_key),
    CHECK ((status = 'COMPLETED' AND result_reference IS NOT NULL)
           OR (status <> 'COMPLETED'))
);

CREATE INDEX ix_platform_idempotency_status_updated
    ON platform_idempotency(status, updated_at);

-- -----------------------------------------------------------------------------
-- 13. biz_business_event：业务事件（跨单据/库存/往来/审计的稳定关联）
-- -----------------------------------------------------------------------------
CREATE TABLE biz_business_event (
    event_id       TEXT    PRIMARY KEY CHECK (length(event_id) = 36),
    event_type     TEXT    NOT NULL CHECK (length(trim(event_type)) BETWEEN 1 AND 80),
    aggregate_type TEXT    NOT NULL CHECK (length(trim(aggregate_type)) BETWEEN 1 AND 40),
    aggregate_id   TEXT    CHECK (aggregate_id IS NULL OR length(aggregate_id) <= 80),
    actor          TEXT    NOT NULL CHECK (length(trim(actor)) BETWEEN 1 AND 120),
    request_id     TEXT    CHECK (request_id IS NULL OR length(request_id) <= 80),
    trace_id       TEXT    CHECK (trace_id IS NULL OR length(trace_id) <= 80),
    occurred_at    TEXT    NOT NULL CHECK (occurred_at GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]'),
    status         TEXT    NOT NULL DEFAULT 'COMMITTED'
                          CHECK (status IN ('PENDING','COMMITTED','FAILED')),
    summary        TEXT    CHECK (summary IS NULL OR length(summary) <= 1000)
);

CREATE INDEX ix_biz_business_event_aggregate
    ON biz_business_event(aggregate_type, aggregate_id, occurred_at);
CREATE INDEX ix_biz_business_event_time ON biz_business_event(occurred_at);

-- -----------------------------------------------------------------------------
-- 14. biz_audit_event：商贸审计（追加式；不存 PIN/密码/密钥）
-- -----------------------------------------------------------------------------
CREATE TABLE biz_audit_event (
    id                 INTEGER PRIMARY KEY,
    business_event_id  TEXT    REFERENCES biz_business_event(event_id),
    actor              TEXT    NOT NULL CHECK (length(trim(actor)) BETWEEN 1 AND 120),
    action             TEXT    NOT NULL CHECK (length(trim(action)) BETWEEN 1 AND 80),
    domain             TEXT    NOT NULL CHECK (length(trim(domain)) BETWEEN 1 AND 40),
    object_type        TEXT    CHECK (object_type IS NULL OR length(object_type) <= 60),
    object_id          TEXT    CHECK (object_id IS NULL OR length(object_id) <= 80),
    result             TEXT    NOT NULL CHECK (result IN ('SUCCESS','FAILURE','DENIED')),
    reason             TEXT    CHECK (reason IS NULL OR length(reason) <= 500),
    request_id         TEXT    CHECK (request_id IS NULL OR length(request_id) <= 80),
    trace_id           TEXT    CHECK (trace_id IS NULL OR length(trace_id) <= 80),
    change_summary     TEXT    CHECK (change_summary IS NULL OR length(change_summary) <= 4000),
    created_at         TEXT    NOT NULL CHECK (created_at GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]')
);

CREATE INDEX ix_biz_audit_object ON biz_audit_event(domain, object_type, object_id, created_at);
CREATE INDEX ix_biz_audit_event ON biz_audit_event(business_event_id);
CREATE INDEX ix_biz_audit_time ON biz_audit_event(created_at);
