-- =============================================================================
--  Billing — V1__init.sql
--
--  本文件是 docs/DATABASE_DESIGN.md §3 / §3.1 / §4 的逐字实现，并追加 §5 的分类种子数据。
--  该设计已通过 30 项数据库实测（25 项拒绝用例 + 5 项一致性用例），见
--  docs/DDL_VALIDATION_REPORT.md。修改本文件前必须先走 docs/V1_FROZEN_SPEC.md §3 的
--  变更控制流程；文档是权威定义，本文件是被验证的产物。
--
--  执行方式：Migrator 读取本资源 → 校验内容 SHA-256（钉在代码里）→ 拆句 →
--  逐句校验首关键字白名单 → 通过 JDBC 批量接口在一个事务内提交。
--  说明：语句以"资源 + 内容指纹 + 关键字白名单"的方式受控，运行期不接受任何外部输入。
--
--  数据库：SQLite 3.35+    编码：UTF-8
--  连接层强制 PRAGMA（由 ConnectionManager 施加，不依赖本文件）：
--      journal_mode=WAL, synchronous=FULL, foreign_keys=ON,
--      busy_timeout=5000, temp_store=MEMORY, cache_size=-8000
--
--  约定：金额单位 = 分（INTEGER，字段名以 _minor 结尾）；时间 = TEXT 'yyyy-MM-dd HH:mm:ss'（本地）
--  本文件内不写 BEGIN/COMMIT —— 事务边界由 Migrator 控制（一个版本一个事务，失败整体回滚）。
-- =============================================================================

-- -----------------------------------------------------------------------------
-- 1. schema_version : 数据库结构版本（迁移与降级检测的唯一依据）
-- -----------------------------------------------------------------------------
CREATE TABLE schema_version (
    version      INTEGER PRIMARY KEY,
    description  TEXT    NOT NULL,
    script_name  TEXT    NOT NULL,
    checksum     TEXT    NOT NULL,
    applied_at   TEXT    NOT NULL,
    app_version  TEXT    NOT NULL,
    execution_ms INTEGER NOT NULL DEFAULT 0
);

-- -----------------------------------------------------------------------------
-- 2. app_setting : 应用设置（键值表）。放在数据库内 => 随备份一起迁移
-- -----------------------------------------------------------------------------
CREATE TABLE app_setting (
    key        TEXT PRIMARY KEY,
    value      TEXT,
    value_type TEXT NOT NULL DEFAULT 'STRING'
               CHECK (value_type IN ('STRING','INT','DECIMAL','BOOL','JSON')),
    updated_at TEXT NOT NULL,
    remark     TEXT
);

-- -----------------------------------------------------------------------------
-- 3. account : 账户（现金/银行卡/微信/支付宝/其他）
-- -----------------------------------------------------------------------------
CREATE TABLE account (
    id                    INTEGER PRIMARY KEY,
    name                  TEXT    NOT NULL CHECK (length(name) BETWEEN 1 AND 30),
    type                  TEXT    NOT NULL
                          CHECK (type IN ('CASH','BANK_CARD','WECHAT','ALIPAY','OTHER')),
    initial_balance_minor INTEGER NOT NULL DEFAULT 0
                          CHECK (initial_balance_minor BETWEEN -9999999999 AND 9999999999),
    balance_minor         INTEGER NOT NULL DEFAULT 0
                          CHECK (balance_minor BETWEEN -999999999999 AND 999999999999),
    status                TEXT    NOT NULL DEFAULT 'ACTIVE'
                          CHECK (status IN ('ACTIVE','INACTIVE')),
    sort_order            INTEGER NOT NULL DEFAULT 0,
    remark                TEXT    CHECK (remark IS NULL OR length(remark) <= 200),
    created_at            TEXT    NOT NULL CHECK (created_at GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]'),
    updated_at            TEXT    NOT NULL CHECK (updated_at GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]')
);
-- 仅"启用中"的账户名唯一：允许停用后重新起同名账户，但禁止同时存在两个同名启用账户
CREATE UNIQUE INDEX ux_account_active_name ON account(name) WHERE status = 'ACTIVE';
CREATE INDEX ix_account_status_sort ON account(status, sort_order, id);

-- -----------------------------------------------------------------------------
-- 4. category : 收支分类（两级树）
-- -----------------------------------------------------------------------------
CREATE TABLE category (
    id                 INTEGER PRIMARY KEY,
    name               TEXT    NOT NULL CHECK (length(name) BETWEEN 1 AND 30),
    txn_type           TEXT    NOT NULL CHECK (txn_type IN ('INCOME','EXPENSE')),
    parent_id          INTEGER REFERENCES category(id) ON DELETE RESTRICT,
    level              INTEGER NOT NULL DEFAULT 1 CHECK (level IN (1,2)),
    status             TEXT    NOT NULL DEFAULT 'ACTIVE'
                       CHECK (status IN ('ACTIVE','INACTIVE')),
    exclude_from_stats INTEGER NOT NULL DEFAULT 0 CHECK (exclude_from_stats IN (0,1)),
    is_system          INTEGER NOT NULL DEFAULT 0 CHECK (is_system IN (0,1)),
    is_hidden          INTEGER NOT NULL DEFAULT 0 CHECK (is_hidden IN (0,1)),
    sort_order         INTEGER NOT NULL DEFAULT 0,
    icon               TEXT,
    created_at         TEXT    NOT NULL,
    updated_at         TEXT    NOT NULL,
    CHECK (parent_id IS NULL OR parent_id <> id),
    CHECK (level = 1 OR parent_id IS NOT NULL)
);
-- 同类型、同父、同名唯一（不区分启用状态）：避免分类树里出现两个同名节点造成用户困惑
CREATE UNIQUE INDEX ux_category_name ON category(txn_type, IFNULL(parent_id, 0), name);
CREATE INDEX ix_category_tree ON category(txn_type, IFNULL(parent_id, 0), sort_order, id);

-- -----------------------------------------------------------------------------
-- 5. member : 家庭成员
-- -----------------------------------------------------------------------------
CREATE TABLE member (
    id         INTEGER PRIMARY KEY,
    name       TEXT    NOT NULL CHECK (length(name) BETWEEN 1 AND 30),
    status     TEXT    NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE','INACTIVE')),
    is_default INTEGER NOT NULL DEFAULT 0 CHECK (is_default IN (0,1)),
    sort_order INTEGER NOT NULL DEFAULT 0,
    remark     TEXT    CHECK (remark IS NULL OR length(remark) <= 200),
    created_at TEXT    NOT NULL,
    updated_at TEXT    NOT NULL
);
CREATE UNIQUE INDEX ux_member_name    ON member(name);
CREATE UNIQUE INDEX ux_member_default ON member(is_default) WHERE is_default = 1;

-- -----------------------------------------------------------------------------
-- 6. import_profile : 导入列映射档案（复用"微信月账单"这类固定格式）
-- -----------------------------------------------------------------------------
CREATE TABLE import_profile (
    id            INTEGER PRIMARY KEY,
    name          TEXT NOT NULL CHECK (length(name) BETWEEN 1 AND 60),
    source_format TEXT NOT NULL CHECK (source_format IN ('XLSX','XLS','CSV')),
    mapping_json  TEXT NOT NULL,
    options_json  TEXT,
    created_at    TEXT NOT NULL,
    updated_at    TEXT NOT NULL
);
CREATE UNIQUE INDEX ux_import_profile_name ON import_profile(name);

-- -----------------------------------------------------------------------------
-- 7. import_batch : 导入批次（支持整批撤销 + 留痕）
-- -----------------------------------------------------------------------------
CREATE TABLE import_batch (
    id            INTEGER PRIMARY KEY,
    file_name     TEXT    NOT NULL,
    file_path     TEXT,
    file_sha256   TEXT,
    source_format TEXT    NOT NULL CHECK (source_format IN ('XLSX','XLS','CSV')),
    profile_id    INTEGER REFERENCES import_profile(id) ON DELETE SET NULL,
    total_rows    INTEGER NOT NULL DEFAULT 0,
    imported_rows INTEGER NOT NULL DEFAULT 0,
    warning_rows  INTEGER NOT NULL DEFAULT 0,
    error_rows    INTEGER NOT NULL DEFAULT 0,
    status        TEXT    NOT NULL DEFAULT 'RUNNING'
                  CHECK (status IN ('RUNNING','SUCCESS','FAILED','REVERTED')),
    backup_file   TEXT,
    message       TEXT,
    created_at    TEXT    NOT NULL,
    finished_at   TEXT,
    reverted_at   TEXT,
    revert_reason TEXT
);
CREATE INDEX ix_import_batch_created ON import_batch(created_at DESC);

-- -----------------------------------------------------------------------------
-- 8. recurring_rule : 固定账单规则（房租/宽带/工资…）
-- -----------------------------------------------------------------------------
CREATE TABLE recurring_rule (
    id             INTEGER PRIMARY KEY,
    name           TEXT    NOT NULL CHECK (length(name) BETWEEN 1 AND 60),
    txn_type       TEXT    NOT NULL CHECK (txn_type IN ('INCOME','EXPENSE')),
    amount_minor   INTEGER NOT NULL CHECK (amount_minor > 0 AND amount_minor <= 9999999999),
    account_id     INTEGER NOT NULL REFERENCES account(id)  ON DELETE RESTRICT,
    category_id    INTEGER          REFERENCES category(id) ON DELETE RESTRICT,
    member_id      INTEGER          REFERENCES member(id)   ON DELETE RESTRICT,
    frequency      TEXT    NOT NULL CHECK (frequency IN ('DAILY','WEEKLY','MONTHLY','YEARLY')),
    interval_count INTEGER NOT NULL DEFAULT 1 CHECK (interval_count BETWEEN 1 AND 99),
    start_date     TEXT    NOT NULL CHECK (start_date GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9]'),
    end_date       TEXT             CHECK (end_date IS NULL OR end_date GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9]'),
    next_due_date  TEXT    NOT NULL CHECK (next_due_date GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9]'),
    status         TEXT    NOT NULL DEFAULT 'ACTIVE'
                   CHECK (status IN ('ACTIVE','PAUSED','ENDED')),
    remark         TEXT    CHECK (remark IS NULL OR length(remark) <= 200),
    created_at     TEXT    NOT NULL,
    updated_at     TEXT    NOT NULL,
    CHECK (end_date IS NULL OR end_date >= start_date),
    CHECK (txn_type = 'INCOME' OR category_id IS NOT NULL)
);
CREATE INDEX ix_recurring_status_due ON recurring_rule(status, next_due_date);

-- -----------------------------------------------------------------------------
-- 9. txn : 账单（收入/支出/转账）—— 全系统最核心的表
--    ★ 转账：account_id=转出，target_account_id=转入，category_id 必须为 NULL
--    ★ 禁止物理删除（见触发器 trg_txn_no_delete）
-- -----------------------------------------------------------------------------
CREATE TABLE txn (
    id              INTEGER PRIMARY KEY,
    txn_type        TEXT    NOT NULL CHECK (txn_type IN ('INCOME','EXPENSE','TRANSFER')),
    amount_minor    INTEGER NOT NULL CHECK (amount_minor > 0 AND amount_minor <= 9999999999),
    account_id      INTEGER NOT NULL REFERENCES account(id)  ON DELETE RESTRICT,
    target_account_id INTEGER        REFERENCES account(id)  ON DELETE RESTRICT,
    category_id     INTEGER          REFERENCES category(id) ON DELETE RESTRICT,
    member_id       INTEGER          REFERENCES member(id)   ON DELETE RESTRICT,
    txn_time        TEXT    NOT NULL
                    CHECK (txn_time GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]'),
    remark          TEXT    CHECK (remark IS NULL OR length(remark) <= 200),
    status          TEXT    NOT NULL DEFAULT 'NORMAL' CHECK (status IN ('NORMAL','VOID')),
    void_reason     TEXT,
    voided_at       TEXT,
    source          TEXT    NOT NULL DEFAULT 'MANUAL'
                    CHECK (source IN ('MANUAL','IMPORT','RECURRING','ADJUSTMENT')),
    import_batch_id INTEGER          REFERENCES import_batch(id) ON DELETE RESTRICT,
    submit_token    TEXT,
    created_at      TEXT    NOT NULL,
    updated_at      TEXT    NOT NULL,

    -- 类型与字段一致性（三层保护中的数据库层）
    CHECK (txn_type <> 'TRANSFER' OR (target_account_id IS NOT NULL AND category_id IS NULL)),
    CHECK (txn_type =  'TRANSFER' OR  target_account_id IS NULL),
    CHECK (txn_type =  'TRANSFER' OR  category_id IS NOT NULL),
    CHECK (account_id <> IFNULL(target_account_id, -1)),
    -- 作废一致性：作废必须有原因与时间；未作废不得残留作废信息
    CHECK (status <> 'VOID'   OR (void_reason IS NOT NULL AND voided_at IS NOT NULL)),
    CHECK (status <> 'NORMAL' OR (void_reason IS NULL AND voided_at IS NULL)),
    -- 来源一致性：导入来源必须带批次
    CHECK (source <> 'IMPORT'     OR import_batch_id IS NOT NULL)
);

CREATE INDEX ix_txn_time        ON txn(txn_time DESC, id DESC);
CREATE INDEX ix_txn_account     ON txn(account_id, txn_time DESC);
CREATE INDEX ix_txn_target      ON txn(target_account_id, txn_time DESC) WHERE target_account_id IS NOT NULL;
CREATE INDEX ix_txn_category    ON txn(category_id, txn_time) WHERE category_id IS NOT NULL;
CREATE INDEX ix_txn_member      ON txn(member_id) WHERE member_id IS NOT NULL;
CREATE INDEX ix_txn_type_time   ON txn(txn_type, status, txn_time);
CREATE INDEX ix_txn_status_time ON txn(status, txn_time);
CREATE INDEX ix_txn_batch       ON txn(import_batch_id) WHERE import_batch_id IS NOT NULL;
CREATE INDEX ix_txn_dup_probe   ON txn(amount_minor, account_id, txn_time);
CREATE UNIQUE INDEX ux_txn_submit_token ON txn(submit_token) WHERE submit_token IS NOT NULL;

-- -----------------------------------------------------------------------------
-- 10. recurring_occurrence : 固定账单到期"待确认"草稿
--     绝不自动入账：必须经用户确认才生成正式 txn
-- -----------------------------------------------------------------------------
CREATE TABLE recurring_occurrence (
    id               INTEGER PRIMARY KEY,
    rule_id          INTEGER NOT NULL REFERENCES recurring_rule(id) ON DELETE RESTRICT,
    due_date         TEXT    NOT NULL CHECK (due_date GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9]'),
    amount_minor     INTEGER NOT NULL CHECK (amount_minor > 0 AND amount_minor <= 9999999999),
    status           TEXT    NOT NULL DEFAULT 'PENDING'
                     CHECK (status IN ('PENDING','CONFIRMED','SKIPPED','EXPIRED')),
    confirmed_txn_id INTEGER REFERENCES txn(id) ON DELETE RESTRICT,
    handled_at       TEXT,
    skip_reason      TEXT,
    created_at       TEXT    NOT NULL,
    CHECK (status <> 'CONFIRMED' OR confirmed_txn_id IS NOT NULL),
    CHECK (status <> 'CONFIRMED' OR handled_at IS NOT NULL)
);
-- 幂等的根基：同一规则同一天只会存在一条草稿，重复生成不产生重复数据
CREATE UNIQUE INDEX ux_occ_rule_due ON recurring_occurrence(rule_id, due_date);
CREATE UNIQUE INDEX ux_occ_txn      ON recurring_occurrence(confirmed_txn_id) WHERE confirmed_txn_id IS NOT NULL;
CREATE INDEX ix_occ_status_due      ON recurring_occurrence(status, due_date);

-- -----------------------------------------------------------------------------
-- 11. budget : 预算（月度/年度 · 总预算/分类预算）
-- -----------------------------------------------------------------------------
CREATE TABLE budget (
    id             INTEGER PRIMARY KEY,
    period_type    TEXT    NOT NULL CHECK (period_type IN ('MONTH','YEAR')),
    period_key     TEXT    NOT NULL,
    category_id    INTEGER          REFERENCES category(id) ON DELETE RESTRICT,
    amount_minor   INTEGER NOT NULL CHECK (amount_minor > 0 AND amount_minor <= 9999999999),
    warn_percent   INTEGER NOT NULL DEFAULT 80  CHECK (warn_percent  BETWEEN 1 AND 200),
    alert_percent  INTEGER NOT NULL DEFAULT 100 CHECK (alert_percent BETWEEN 2 AND 300),
    severe_percent INTEGER NOT NULL DEFAULT 120 CHECK (severe_percent BETWEEN 3 AND 500),
    status         TEXT    NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE','INACTIVE')),
    remark         TEXT    CHECK (remark IS NULL OR length(remark) <= 200),
    created_at     TEXT    NOT NULL,
    updated_at     TEXT    NOT NULL,
    CHECK (warn_percent < alert_percent AND alert_percent < severe_percent),
    CHECK ((period_type = 'MONTH' AND period_key GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]')
        OR (period_type = 'YEAR'  AND period_key GLOB '[0-9][0-9][0-9][0-9]'))
);
-- 部分唯一索引解决"SQLite 中 NULL 互不相等导致总预算可重复"的经典陷阱
CREATE UNIQUE INDEX ux_budget_total ON budget(period_type, period_key)             WHERE category_id IS NULL;
CREATE UNIQUE INDEX ux_budget_cat   ON budget(period_type, period_key, category_id) WHERE category_id IS NOT NULL;

-- -----------------------------------------------------------------------------
-- 12. audit_log : 操作日志（权威记录，与业务写入同事务）
-- -----------------------------------------------------------------------------
CREATE TABLE audit_log (
    id          INTEGER PRIMARY KEY,
    event_time  TEXT    NOT NULL,
    action      TEXT    NOT NULL,
    target_type TEXT,
    target_id   INTEGER,
    before_json TEXT,
    after_json  TEXT,
    result      TEXT    NOT NULL CHECK (result IN ('SUCCESS','FAILURE')),
    error_code  TEXT,
    message     TEXT,
    operator    TEXT    NOT NULL DEFAULT 'local',
    app_version TEXT,
    created_at  TEXT    NOT NULL
);
CREATE INDEX ix_audit_time   ON audit_log(event_time DESC);
CREATE INDEX ix_audit_target ON audit_log(target_type, target_id, event_time DESC);
CREATE INDEX ix_audit_action ON audit_log(action, event_time DESC);

-- -----------------------------------------------------------------------------
-- 13. backup_record : 备份登记（数据安全中心的列表来源）
-- -----------------------------------------------------------------------------
CREATE TABLE backup_record (
    id             INTEGER PRIMARY KEY,
    file_name      TEXT    NOT NULL,
    file_path      TEXT    NOT NULL,
    file_size      INTEGER NOT NULL DEFAULT 0,
    sha256         TEXT,
    backup_type    TEXT    NOT NULL
                   CHECK (backup_type IN ('MANUAL','AUTO_DAILY','AUTO_STARTUP','PRE_OPERATION',
                                          'PRE_RESTORE','PRE_MIGRATION')),
    trigger_action TEXT,
    schema_version INTEGER,
    app_version    TEXT,
    txn_count      INTEGER,
    account_count  INTEGER,
    integrity_ok   INTEGER CHECK (integrity_ok IN (0,1)),
    verified_at    TEXT,
    status         TEXT    NOT NULL DEFAULT 'VALID'
                   CHECK (status IN ('VALID','CORRUPT','MISSING','FAILED')),
    note           TEXT    CHECK (note IS NULL OR length(note) <= 200),
    created_at     TEXT    NOT NULL
);
CREATE INDEX ix_backup_created ON backup_record(created_at DESC);
CREATE INDEX ix_backup_type    ON backup_record(backup_type, created_at DESC);

-- =============================================================================
--  触发器：把最关键的安全规则下沉到数据库层（第三层保护）
--
--  实现注意（设计阶段实测得出，务必遵守）：
--   1) DELETE 触发器只能引用 OLD；写成 NEW 会在运行时报 "no such column: NEW.id"，
--      保护逻辑完全失效且用户看到的是原始 SQL 报错。
--   2) BEFORE DELETE 触发器只对"实际存在的行"逐行触发：空表或条件不命中时不会触发，
--      因此验证"禁止删除"的用例必须先造数据。
-- =============================================================================

-- T-1 财务记录禁止物理删除（INV-3 / G-20）
CREATE TRIGGER trg_txn_no_delete
BEFORE DELETE ON txn
BEGIN
    SELECT RAISE(ABORT, '财务记录禁止物理删除，请使用作废');
END;

-- T-2 账单类型必须与分类类型一致
CREATE TRIGGER trg_txn_category_type_insert
BEFORE INSERT ON txn
WHEN NEW.category_id IS NOT NULL
 AND IFNULL((SELECT txn_type FROM category WHERE id = NEW.category_id), '') <> NEW.txn_type
BEGIN
    SELECT RAISE(ABORT, '账单类型与分类类型不一致');
END;

CREATE TRIGGER trg_txn_category_type_update
BEFORE UPDATE OF category_id, txn_type ON txn
WHEN NEW.category_id IS NOT NULL
 AND IFNULL((SELECT txn_type FROM category WHERE id = NEW.category_id), '') <> NEW.txn_type
BEGIN
    SELECT RAISE(ABORT, '账单类型与分类类型不一致');
END;

-- T-3 已作废账单的财务字段不可修改（可先"撤销作废"再改）
CREATE TRIGGER trg_txn_void_immutable
BEFORE UPDATE ON txn
WHEN OLD.status = 'VOID'
 AND (NEW.amount_minor <> OLD.amount_minor
   OR NEW.account_id    <> OLD.account_id
   OR NEW.txn_type      <> OLD.txn_type
   OR NEW.txn_time      <> OLD.txn_time
   OR IFNULL(NEW.target_account_id,-1) <> IFNULL(OLD.target_account_id,-1)
   OR IFNULL(NEW.category_id,-1)      <> IFNULL(OLD.category_id,-1))
BEGIN
    SELECT RAISE(ABORT, '已作废的账单不可修改，请先撤销作废');
END;

-- T-4 分类层级与类型约束
CREATE TRIGGER trg_category_check_insert
BEFORE INSERT ON category
BEGIN
    SELECT CASE
        WHEN NEW.parent_id IS NOT NULL
         AND IFNULL((SELECT level    FROM category WHERE id = NEW.parent_id), 0) <> 1
            THEN RAISE(ABORT, '分类最多两级，不能挂在二级分类下')
        WHEN NEW.parent_id IS NOT NULL
         AND IFNULL((SELECT txn_type FROM category WHERE id = NEW.parent_id), '') <> NEW.txn_type
            THEN RAISE(ABORT, '子分类的收支类型必须与父分类一致')
        WHEN NEW.parent_id IS NULL AND NEW.level <> 1
            THEN RAISE(ABORT, '顶级分类的层级必须为 1')
    END;
END;

CREATE TRIGGER trg_category_check_update
BEFORE UPDATE OF parent_id, level, txn_type ON category
BEGIN
    SELECT CASE
        WHEN NEW.parent_id IS NOT NULL
         AND IFNULL((SELECT level    FROM category WHERE id = NEW.parent_id), 0) <> 1
            THEN RAISE(ABORT, '分类最多两级，不能挂在二级分类下')
        WHEN NEW.parent_id IS NOT NULL
         AND IFNULL((SELECT txn_type FROM category WHERE id = NEW.parent_id), '') <> NEW.txn_type
            THEN RAISE(ABORT, '子分类的收支类型必须与父分类一致')
        WHEN NEW.parent_id IS NULL AND NEW.level <> 1
            THEN RAISE(ABORT, '顶级分类的层级必须为 1')
    END;
END;

-- T-5 必须保留至少一个启用中的账户（否则程序无法记账）
CREATE TRIGGER trg_account_keep_one_active
BEFORE UPDATE OF status ON account
WHEN NEW.status = 'INACTIVE' AND OLD.status = 'ACTIVE'
 AND (SELECT COUNT(*) FROM account WHERE status = 'ACTIVE') <= 1
BEGIN
    SELECT RAISE(ABORT, '至少需要保留一个启用中的账户');
END;

-- T-6 有账单引用的账户禁止物理删除（DELETE 触发器只能用 OLD）
CREATE TRIGGER trg_account_no_delete
BEFORE DELETE ON account
WHEN EXISTS (SELECT 1 FROM txn WHERE account_id = OLD.id OR target_account_id = OLD.id)
BEGIN
    SELECT RAISE(ABORT, '该账户已有账单记录，不能删除，请改为停用');
END;

-- =============================================================================
--  视图
-- =============================================================================

-- 余额的权威定义（INV-1）：任何账户余额必须等于初始余额 + 收入 − 支出 + 转入 − 转出
-- discrepancy_minor 恒应为 0；不为 0 即表示缓存列被破坏，由数据体检报告并修复。
CREATE VIEW v_account_ledger_balance AS
SELECT a.id AS account_id,
       a.name AS account_name,
       a.initial_balance_minor,
       a.balance_minor AS cached_balance_minor,
       a.initial_balance_minor + IFNULL(SUM(
             CASE
               WHEN t.status <> 'NORMAL'                 THEN 0
               WHEN t.txn_type = 'INCOME'  AND t.account_id        = a.id THEN  t.amount_minor
               WHEN t.txn_type = 'EXPENSE' AND t.account_id        = a.id THEN -t.amount_minor
               WHEN t.txn_type = 'TRANSFER' AND t.account_id       = a.id THEN -t.amount_minor
               WHEN t.txn_type = 'TRANSFER' AND t.target_account_id = a.id THEN  t.amount_minor
               ELSE 0
             END), 0) AS computed_balance_minor,
       a.initial_balance_minor + IFNULL(SUM(
             CASE
               WHEN t.status <> 'NORMAL'                 THEN 0
               WHEN t.txn_type = 'INCOME'  AND t.account_id        = a.id THEN  t.amount_minor
               WHEN t.txn_type = 'EXPENSE' AND t.account_id        = a.id THEN -t.amount_minor
               WHEN t.txn_type = 'TRANSFER' AND t.account_id       = a.id THEN -t.amount_minor
               WHEN t.txn_type = 'TRANSFER' AND t.target_account_id = a.id THEN  t.amount_minor
               ELSE 0
             END), 0) - a.balance_minor AS discrepancy_minor
FROM account a
LEFT JOIN txn t ON (t.account_id = a.id OR t.target_account_id = a.id)
GROUP BY a.id;

-- 账单列表/导出的统一取数视图
CREATE VIEW v_txn_detail AS
SELECT t.id, t.txn_type, t.amount_minor, t.txn_time, t.remark, t.status,
       t.source, t.void_reason, t.voided_at, t.import_batch_id,
       t.created_at, t.updated_at,
       t.account_id,  a.name  AS account_name,  a.type AS account_type,
       t.target_account_id, ta.name AS target_account_name,
       t.category_id, c.name  AS category_name, c.parent_id AS category_parent_id,
       pc.name AS category_parent_name, c.exclude_from_stats,
       t.member_id,   m.name  AS member_name,
       CASE WHEN t.txn_type = 'INCOME'  THEN  t.amount_minor
            WHEN t.txn_type = 'EXPENSE' THEN -t.amount_minor
            ELSE 0 END AS signed_amount_minor
FROM txn t
JOIN      account  a  ON a.id = t.account_id
LEFT JOIN account  ta ON ta.id = t.target_account_id
LEFT JOIN category c  ON c.id = t.category_id
LEFT JOIN category pc ON pc.id = c.parent_id
LEFT JOIN member   m  ON m.id = t.member_id;

-- =============================================================================
--  种子数据：收支分类（docs/DATABASE_DESIGN.md §5）
--
--  说明：
--   * 本文件只会在空库上执行一次（由 schema_version 保证），因此使用显式 id，
--     这样父子关系一眼可读、可复核。
--   * ★★★ 两个「余额调整」分类必须都带 exclude_from_stats=1 ★★★
--     否则余额调整会被算进本月收入或支出，直接破坏 INV-5（统计口径唯一）。
--     该字段有专项断言测试（SeedDataTest）。
-- =============================================================================

-- ---- 支出：一级分类 ----
INSERT INTO category(id,name,txn_type,parent_id,level,status,exclude_from_stats,is_system,is_hidden,sort_order,icon,created_at,updated_at) VALUES (1,'餐饮','EXPENSE',NULL,1,'ACTIVE',0,0,0,1,'🍚',datetime('now','localtime'),datetime('now','localtime'));
INSERT INTO category(id,name,txn_type,parent_id,level,status,exclude_from_stats,is_system,is_hidden,sort_order,icon,created_at,updated_at) VALUES (2,'交通','EXPENSE',NULL,1,'ACTIVE',0,0,0,2,'🚌',datetime('now','localtime'),datetime('now','localtime'));
INSERT INTO category(id,name,txn_type,parent_id,level,status,exclude_from_stats,is_system,is_hidden,sort_order,icon,created_at,updated_at) VALUES (3,'居住','EXPENSE',NULL,1,'ACTIVE',0,0,0,3,'🏠',datetime('now','localtime'),datetime('now','localtime'));
INSERT INTO category(id,name,txn_type,parent_id,level,status,exclude_from_stats,is_system,is_hidden,sort_order,icon,created_at,updated_at) VALUES (4,'购物','EXPENSE',NULL,1,'ACTIVE',0,0,0,4,'🛒',datetime('now','localtime'),datetime('now','localtime'));
INSERT INTO category(id,name,txn_type,parent_id,level,status,exclude_from_stats,is_system,is_hidden,sort_order,icon,created_at,updated_at) VALUES (5,'医疗','EXPENSE',NULL,1,'ACTIVE',0,0,0,5,'🏥',datetime('now','localtime'),datetime('now','localtime'));
INSERT INTO category(id,name,txn_type,parent_id,level,status,exclude_from_stats,is_system,is_hidden,sort_order,icon,created_at,updated_at) VALUES (6,'教育','EXPENSE',NULL,1,'ACTIVE',0,0,0,6,'📚',datetime('now','localtime'),datetime('now','localtime'));
INSERT INTO category(id,name,txn_type,parent_id,level,status,exclude_from_stats,is_system,is_hidden,sort_order,icon,created_at,updated_at) VALUES (7,'娱乐','EXPENSE',NULL,1,'ACTIVE',0,0,0,7,'🎮',datetime('now','localtime'),datetime('now','localtime'));
INSERT INTO category(id,name,txn_type,parent_id,level,status,exclude_from_stats,is_system,is_hidden,sort_order,icon,created_at,updated_at) VALUES (8,'旅游','EXPENSE',NULL,1,'ACTIVE',0,0,0,8,'✈️',datetime('now','localtime'),datetime('now','localtime'));
INSERT INTO category(id,name,txn_type,parent_id,level,status,exclude_from_stats,is_system,is_hidden,sort_order,icon,created_at,updated_at) VALUES (9,'人情','EXPENSE',NULL,1,'ACTIVE',0,0,0,9,'🎁',datetime('now','localtime'),datetime('now','localtime'));
INSERT INTO category(id,name,txn_type,parent_id,level,status,exclude_from_stats,is_system,is_hidden,sort_order,icon,created_at,updated_at) VALUES (10,'宠物','EXPENSE',NULL,1,'ACTIVE',0,0,0,10,'🐾',datetime('now','localtime'),datetime('now','localtime'));
INSERT INTO category(id,name,txn_type,parent_id,level,status,exclude_from_stats,is_system,is_hidden,sort_order,icon,created_at,updated_at) VALUES (11,'通讯','EXPENSE',NULL,1,'ACTIVE',0,0,0,11,'📱',datetime('now','localtime'),datetime('now','localtime'));

-- ---- 支出：二级分类 ----
INSERT INTO category(id,name,txn_type,parent_id,level,status,exclude_from_stats,is_system,is_hidden,sort_order,icon,created_at,updated_at) VALUES (12,'早餐','EXPENSE',1,2,'ACTIVE',0,0,0,1,NULL,datetime('now','localtime'),datetime('now','localtime'));
INSERT INTO category(id,name,txn_type,parent_id,level,status,exclude_from_stats,is_system,is_hidden,sort_order,icon,created_at,updated_at) VALUES (13,'午餐','EXPENSE',1,2,'ACTIVE',0,0,0,2,NULL,datetime('now','localtime'),datetime('now','localtime'));
INSERT INTO category(id,name,txn_type,parent_id,level,status,exclude_from_stats,is_system,is_hidden,sort_order,icon,created_at,updated_at) VALUES (14,'晚餐','EXPENSE',1,2,'ACTIVE',0,0,0,3,NULL,datetime('now','localtime'),datetime('now','localtime'));
INSERT INTO category(id,name,txn_type,parent_id,level,status,exclude_from_stats,is_system,is_hidden,sort_order,icon,created_at,updated_at) VALUES (15,'买菜','EXPENSE',1,2,'ACTIVE',0,0,0,4,NULL,datetime('now','localtime'),datetime('now','localtime'));
INSERT INTO category(id,name,txn_type,parent_id,level,status,exclude_from_stats,is_system,is_hidden,sort_order,icon,created_at,updated_at) VALUES (16,'外卖','EXPENSE',1,2,'ACTIVE',0,0,0,5,NULL,datetime('now','localtime'),datetime('now','localtime'));
INSERT INTO category(id,name,txn_type,parent_id,level,status,exclude_from_stats,is_system,is_hidden,sort_order,icon,created_at,updated_at) VALUES (17,'公交','EXPENSE',2,2,'ACTIVE',0,0,0,1,NULL,datetime('now','localtime'),datetime('now','localtime'));
INSERT INTO category(id,name,txn_type,parent_id,level,status,exclude_from_stats,is_system,is_hidden,sort_order,icon,created_at,updated_at) VALUES (18,'地铁','EXPENSE',2,2,'ACTIVE',0,0,0,2,NULL,datetime('now','localtime'),datetime('now','localtime'));
INSERT INTO category(id,name,txn_type,parent_id,level,status,exclude_from_stats,is_system,is_hidden,sort_order,icon,created_at,updated_at) VALUES (19,'打车','EXPENSE',2,2,'ACTIVE',0,0,0,3,NULL,datetime('now','localtime'),datetime('now','localtime'));
INSERT INTO category(id,name,txn_type,parent_id,level,status,exclude_from_stats,is_system,is_hidden,sort_order,icon,created_at,updated_at) VALUES (20,'加油','EXPENSE',2,2,'ACTIVE',0,0,0,4,NULL,datetime('now','localtime'),datetime('now','localtime'));
INSERT INTO category(id,name,txn_type,parent_id,level,status,exclude_from_stats,is_system,is_hidden,sort_order,icon,created_at,updated_at) VALUES (21,'停车','EXPENSE',2,2,'ACTIVE',0,0,0,5,NULL,datetime('now','localtime'),datetime('now','localtime'));
INSERT INTO category(id,name,txn_type,parent_id,level,status,exclude_from_stats,is_system,is_hidden,sort_order,icon,created_at,updated_at) VALUES (22,'房租','EXPENSE',3,2,'ACTIVE',0,0,0,1,NULL,datetime('now','localtime'),datetime('now','localtime'));
INSERT INTO category(id,name,txn_type,parent_id,level,status,exclude_from_stats,is_system,is_hidden,sort_order,icon,created_at,updated_at) VALUES (23,'水费','EXPENSE',3,2,'ACTIVE',0,0,0,2,NULL,datetime('now','localtime'),datetime('now','localtime'));
INSERT INTO category(id,name,txn_type,parent_id,level,status,exclude_from_stats,is_system,is_hidden,sort_order,icon,created_at,updated_at) VALUES (24,'电费','EXPENSE',3,2,'ACTIVE',0,0,0,3,NULL,datetime('now','localtime'),datetime('now','localtime'));
INSERT INTO category(id,name,txn_type,parent_id,level,status,exclude_from_stats,is_system,is_hidden,sort_order,icon,created_at,updated_at) VALUES (25,'燃气','EXPENSE',3,2,'ACTIVE',0,0,0,4,NULL,datetime('now','localtime'),datetime('now','localtime'));
INSERT INTO category(id,name,txn_type,parent_id,level,status,exclude_from_stats,is_system,is_hidden,sort_order,icon,created_at,updated_at) VALUES (26,'物业','EXPENSE',3,2,'ACTIVE',0,0,0,5,NULL,datetime('now','localtime'),datetime('now','localtime'));
INSERT INTO category(id,name,txn_type,parent_id,level,status,exclude_from_stats,is_system,is_hidden,sort_order,icon,created_at,updated_at) VALUES (27,'宽带','EXPENSE',3,2,'ACTIVE',0,0,0,6,NULL,datetime('now','localtime'),datetime('now','localtime'));
INSERT INTO category(id,name,txn_type,parent_id,level,status,exclude_from_stats,is_system,is_hidden,sort_order,icon,created_at,updated_at) VALUES (28,'日用品','EXPENSE',4,2,'ACTIVE',0,0,0,1,NULL,datetime('now','localtime'),datetime('now','localtime'));
INSERT INTO category(id,name,txn_type,parent_id,level,status,exclude_from_stats,is_system,is_hidden,sort_order,icon,created_at,updated_at) VALUES (29,'衣物','EXPENSE',4,2,'ACTIVE',0,0,0,2,NULL,datetime('now','localtime'),datetime('now','localtime'));
INSERT INTO category(id,name,txn_type,parent_id,level,status,exclude_from_stats,is_system,is_hidden,sort_order,icon,created_at,updated_at) VALUES (30,'家电','EXPENSE',4,2,'ACTIVE',0,0,0,3,NULL,datetime('now','localtime'),datetime('now','localtime'));
INSERT INTO category(id,name,txn_type,parent_id,level,status,exclude_from_stats,is_system,is_hidden,sort_order,icon,created_at,updated_at) VALUES (31,'数码','EXPENSE',4,2,'ACTIVE',0,0,0,4,NULL,datetime('now','localtime'),datetime('now','localtime'));
INSERT INTO category(id,name,txn_type,parent_id,level,status,exclude_from_stats,is_system,is_hidden,sort_order,icon,created_at,updated_at) VALUES (32,'其他','EXPENSE',4,2,'ACTIVE',0,0,0,5,NULL,datetime('now','localtime'),datetime('now','localtime'));
INSERT INTO category(id,name,txn_type,parent_id,level,status,exclude_from_stats,is_system,is_hidden,sort_order,icon,created_at,updated_at) VALUES (33,'药品','EXPENSE',5,2,'ACTIVE',0,0,0,1,NULL,datetime('now','localtime'),datetime('now','localtime'));
INSERT INTO category(id,name,txn_type,parent_id,level,status,exclude_from_stats,is_system,is_hidden,sort_order,icon,created_at,updated_at) VALUES (34,'门诊','EXPENSE',5,2,'ACTIVE',0,0,0,2,NULL,datetime('now','localtime'),datetime('now','localtime'));
INSERT INTO category(id,name,txn_type,parent_id,level,status,exclude_from_stats,is_system,is_hidden,sort_order,icon,created_at,updated_at) VALUES (35,'体检','EXPENSE',5,2,'ACTIVE',0,0,0,3,NULL,datetime('now','localtime'),datetime('now','localtime'));
INSERT INTO category(id,name,txn_type,parent_id,level,status,exclude_from_stats,is_system,is_hidden,sort_order,icon,created_at,updated_at) VALUES (36,'学费','EXPENSE',6,2,'ACTIVE',0,0,0,1,NULL,datetime('now','localtime'),datetime('now','localtime'));
INSERT INTO category(id,name,txn_type,parent_id,level,status,exclude_from_stats,is_system,is_hidden,sort_order,icon,created_at,updated_at) VALUES (37,'书籍','EXPENSE',6,2,'ACTIVE',0,0,0,2,NULL,datetime('now','localtime'),datetime('now','localtime'));
INSERT INTO category(id,name,txn_type,parent_id,level,status,exclude_from_stats,is_system,is_hidden,sort_order,icon,created_at,updated_at) VALUES (38,'培训班','EXPENSE',6,2,'ACTIVE',0,0,0,3,NULL,datetime('now','localtime'),datetime('now','localtime'));
INSERT INTO category(id,name,txn_type,parent_id,level,status,exclude_from_stats,is_system,is_hidden,sort_order,icon,created_at,updated_at) VALUES (39,'电影','EXPENSE',7,2,'ACTIVE',0,0,0,1,NULL,datetime('now','localtime'),datetime('now','localtime'));
INSERT INTO category(id,name,txn_type,parent_id,level,status,exclude_from_stats,is_system,is_hidden,sort_order,icon,created_at,updated_at) VALUES (40,'游戏','EXPENSE',7,2,'ACTIVE',0,0,0,2,NULL,datetime('now','localtime'),datetime('now','localtime'));
INSERT INTO category(id,name,txn_type,parent_id,level,status,exclude_from_stats,is_system,is_hidden,sort_order,icon,created_at,updated_at) VALUES (41,'聚会','EXPENSE',7,2,'ACTIVE',0,0,0,3,NULL,datetime('now','localtime'),datetime('now','localtime'));
INSERT INTO category(id,name,txn_type,parent_id,level,status,exclude_from_stats,is_system,is_hidden,sort_order,icon,created_at,updated_at) VALUES (42,'交通','EXPENSE',8,2,'ACTIVE',0,0,0,1,NULL,datetime('now','localtime'),datetime('now','localtime'));
INSERT INTO category(id,name,txn_type,parent_id,level,status,exclude_from_stats,is_system,is_hidden,sort_order,icon,created_at,updated_at) VALUES (43,'住宿','EXPENSE',8,2,'ACTIVE',0,0,0,2,NULL,datetime('now','localtime'),datetime('now','localtime'));
INSERT INTO category(id,name,txn_type,parent_id,level,status,exclude_from_stats,is_system,is_hidden,sort_order,icon,created_at,updated_at) VALUES (44,'门票','EXPENSE',8,2,'ACTIVE',0,0,0,3,NULL,datetime('now','localtime'),datetime('now','localtime'));
INSERT INTO category(id,name,txn_type,parent_id,level,status,exclude_from_stats,is_system,is_hidden,sort_order,icon,created_at,updated_at) VALUES (45,'红包','EXPENSE',9,2,'ACTIVE',0,0,0,1,NULL,datetime('now','localtime'),datetime('now','localtime'));
INSERT INTO category(id,name,txn_type,parent_id,level,status,exclude_from_stats,is_system,is_hidden,sort_order,icon,created_at,updated_at) VALUES (46,'礼物','EXPENSE',9,2,'ACTIVE',0,0,0,2,NULL,datetime('now','localtime'),datetime('now','localtime'));
INSERT INTO category(id,name,txn_type,parent_id,level,status,exclude_from_stats,is_system,is_hidden,sort_order,icon,created_at,updated_at) VALUES (47,'请客','EXPENSE',9,2,'ACTIVE',0,0,0,3,NULL,datetime('now','localtime'),datetime('now','localtime'));
INSERT INTO category(id,name,txn_type,parent_id,level,status,exclude_from_stats,is_system,is_hidden,sort_order,icon,created_at,updated_at) VALUES (48,'粮食','EXPENSE',10,2,'ACTIVE',0,0,0,1,NULL,datetime('now','localtime'),datetime('now','localtime'));
INSERT INTO category(id,name,txn_type,parent_id,level,status,exclude_from_stats,is_system,is_hidden,sort_order,icon,created_at,updated_at) VALUES (49,'医疗','EXPENSE',10,2,'ACTIVE',0,0,0,2,NULL,datetime('now','localtime'),datetime('now','localtime'));
INSERT INTO category(id,name,txn_type,parent_id,level,status,exclude_from_stats,is_system,is_hidden,sort_order,icon,created_at,updated_at) VALUES (50,'话费','EXPENSE',11,2,'ACTIVE',0,0,0,1,NULL,datetime('now','localtime'),datetime('now','localtime'));
INSERT INTO category(id,name,txn_type,parent_id,level,status,exclude_from_stats,is_system,is_hidden,sort_order,icon,created_at,updated_at) VALUES (51,'会员','EXPENSE',11,2,'ACTIVE',0,0,0,2,NULL,datetime('now','localtime'),datetime('now','localtime'));

-- ---- 收入 ----
INSERT INTO category(id,name,txn_type,parent_id,level,status,exclude_from_stats,is_system,is_hidden,sort_order,icon,created_at,updated_at) VALUES (100,'工资','INCOME',NULL,1,'ACTIVE',0,0,0,1,'💰',datetime('now','localtime'),datetime('now','localtime'));
INSERT INTO category(id,name,txn_type,parent_id,level,status,exclude_from_stats,is_system,is_hidden,sort_order,icon,created_at,updated_at) VALUES (101,'月薪','INCOME',100,2,'ACTIVE',0,0,0,1,NULL,datetime('now','localtime'),datetime('now','localtime'));
INSERT INTO category(id,name,txn_type,parent_id,level,status,exclude_from_stats,is_system,is_hidden,sort_order,icon,created_at,updated_at) VALUES (102,'加班费','INCOME',100,2,'ACTIVE',0,0,0,2,NULL,datetime('now','localtime'),datetime('now','localtime'));
INSERT INTO category(id,name,txn_type,parent_id,level,status,exclude_from_stats,is_system,is_hidden,sort_order,icon,created_at,updated_at) VALUES (103,'奖金','INCOME',NULL,1,'ACTIVE',0,0,0,2,'🎉',datetime('now','localtime'),datetime('now','localtime'));
INSERT INTO category(id,name,txn_type,parent_id,level,status,exclude_from_stats,is_system,is_hidden,sort_order,icon,created_at,updated_at) VALUES (104,'年终奖','INCOME',103,2,'ACTIVE',0,0,0,1,NULL,datetime('now','localtime'),datetime('now','localtime'));
INSERT INTO category(id,name,txn_type,parent_id,level,status,exclude_from_stats,is_system,is_hidden,sort_order,icon,created_at,updated_at) VALUES (105,'绩效','INCOME',103,2,'ACTIVE',0,0,0,2,NULL,datetime('now','localtime'),datetime('now','localtime'));
INSERT INTO category(id,name,txn_type,parent_id,level,status,exclude_from_stats,is_system,is_hidden,sort_order,icon,created_at,updated_at) VALUES (106,'兼职','INCOME',NULL,1,'ACTIVE',0,0,0,3,'💼',datetime('now','localtime'),datetime('now','localtime'));
INSERT INTO category(id,name,txn_type,parent_id,level,status,exclude_from_stats,is_system,is_hidden,sort_order,icon,created_at,updated_at) VALUES (107,'投资','INCOME',NULL,1,'ACTIVE',0,0,0,4,'📈',datetime('now','localtime'),datetime('now','localtime'));
INSERT INTO category(id,name,txn_type,parent_id,level,status,exclude_from_stats,is_system,is_hidden,sort_order,icon,created_at,updated_at) VALUES (108,'利息','INCOME',107,2,'ACTIVE',0,0,0,1,NULL,datetime('now','localtime'),datetime('now','localtime'));
INSERT INTO category(id,name,txn_type,parent_id,level,status,exclude_from_stats,is_system,is_hidden,sort_order,icon,created_at,updated_at) VALUES (109,'分红','INCOME',107,2,'ACTIVE',0,0,0,2,NULL,datetime('now','localtime'),datetime('now','localtime'));
INSERT INTO category(id,name,txn_type,parent_id,level,status,exclude_from_stats,is_system,is_hidden,sort_order,icon,created_at,updated_at) VALUES (110,'红包','INCOME',NULL,1,'ACTIVE',0,0,0,5,'🧧',datetime('now','localtime'),datetime('now','localtime'));

-- ---- 系统分类：兜底「其他」（可被用户选择，但不可改名/停用/删除）----
INSERT INTO category(id,name,txn_type,parent_id,level,status,exclude_from_stats,is_system,is_hidden,sort_order,icon,created_at,updated_at) VALUES (200,'其他','EXPENSE',NULL,1,'ACTIVE',0,1,0,99,'📦',datetime('now','localtime'),datetime('now','localtime'));
INSERT INTO category(id,name,txn_type,parent_id,level,status,exclude_from_stats,is_system,is_hidden,sort_order,icon,created_at,updated_at) VALUES (201,'其他','INCOME',NULL,1,'ACTIVE',0,1,0,99,'📦',datetime('now','localtime'),datetime('now','localtime'));

-- ---- 系统分类：「余额调整」——隐藏、不计入收支统计（INV-5 的承载字段）----
INSERT INTO category(id,name,txn_type,parent_id,level,status,exclude_from_stats,is_system,is_hidden,sort_order,icon,created_at,updated_at) VALUES (202,'余额调整','INCOME',NULL,1,'ACTIVE',1,1,1,100,NULL,datetime('now','localtime'),datetime('now','localtime'));
INSERT INTO category(id,name,txn_type,parent_id,level,status,exclude_from_stats,is_system,is_hidden,sort_order,icon,created_at,updated_at) VALUES (203,'余额调整','EXPENSE',NULL,1,'ACTIVE',1,1,1,100,NULL,datetime('now','localtime'),datetime('now','localtime'));
