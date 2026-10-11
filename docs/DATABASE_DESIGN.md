# Billing 数据库设计（ER + 表结构 + DDL + 迁移）

> 配套文档：[DESIGN.md](DESIGN.md) · [BUSINESS_RULES.md](BUSINESS_RULES.md) · [SAFETY_RULES.md](SAFETY_RULES.md)
>
> 本文是**数据库的唯一权威定义**。阶段 3 落地时，§3 的 DDL 将**逐字**成为 `src/main/resources/db/migration/V1__init.sql`，§5 的种子数据成为 `V1__seed_categories.sql`。任何表结构改动必须先改本文再改代码。

---

## 1. 命名与存储约定（全库强制）

| 约定 | 规则 | 理由 |
| --- | --- | --- |
| 表名 | 单数、小写下划线 | 一致性 |
| 账单表名 | **`txn`**（不是 `transaction`） | `TRANSACTION` 是 SQL 关键字，用 `transaction` 作表名必须处处加引号，且与 JDBC 的 `Transaction` 概念混淆 |
| 主键 | 一律 `id INTEGER PRIMARY KEY`（rowid 别名） | SQLite 最紧凑高效的写法；不需要 UUID（单机无分布式需求） |
| 金额字段 | `INTEGER`，单位**分**，字段名以 **`_minor`** 结尾 | INV-4。整数加减与 `SUM()` 完全精确，无任何浮点误差 |
| 时间字段 | `TEXT`，`yyyy-MM-dd HH:mm:ss`（本地时间，秒精度） | 字典序 = 时间序，可直接比较/索引/`ORDER BY`；家庭单机单时区最直观 |
| 日期字段 | `TEXT`，`yyyy-MM-dd` | 预算周期、固定账单到期日 |
| 布尔字段 | `INTEGER` 0/1 + `CHECK (x IN (0,1))` | SQLite 无 bool 类型 |
| 枚举字段 | `TEXT` + `CHECK (x IN (...))` | 可读性远好于数字码，导出/排查时无需查字典 |
| 审计字段 | 每张业务表都有 `created_at` / `updated_at`（`TEXT NOT NULL`） | 追溯 |
| 逻辑状态 | `status` 字段表达，**不使用物理删除** | INV-3 |
| 外键 | 全部显式声明 + `ON DELETE RESTRICT`（默认行为也显式写出） | 数据库层拦截误删 |
| 金额上限 | 单笔 `<= 9,999,999,999` 分（¥99,999,999.99） | 防溢出与误输入（G-02） |

**关于"为什么不用 TEXT/REAL 存金额"**：`REAL` 是 IEEE 754 双精度，`0.1+0.2≠0.3`，对账必然出错（直接违反 INV-4）；`TEXT` 虽保留字面值，但 `SUM()` 会隐式转成浮点，等于绕一圈回到同一个坑。**整数分是 SQLite 上唯一正确且高效的货币表示。**

**关于"为什么不存 UTC / 时间戳整数"**：
1. 本程序不联网、不同步、不跨时区，UTC 带来的唯一收益（跨时区一致）在家庭场景不存在；
2. `TEXT` 本地时间在 SQLite 命令行、Excel 导出、日志排查时可直接阅读，运维成本最低；
3. 报告按月分组时 `substr(txn_time,1,7)` 即可得到 `yyyy-MM`，无需时区换算函数。
   该约束在文档中显式声明（见 DESIGN.md §13.6），避免日后有人"顺手改成 UTC"造成新旧数据混存。

---

## 2. ER 设计

### 2.1 关系总览（Mermaid）

```mermaid
erDiagram
    account              ||--o{ txn                 : "account_id 付款/转出账户"
    account              ||--o{ txn                 : "target_account_id 转入账户"
    category             ||--o{ txn                 : "category_id 收支分类"
    member               ||--o{ txn                 : "member_id 消费成员"
    category             ||--o{ category            : "parent_id 父子分类(最多两级)"
    category             ||--o{ budget              : "分类预算"
    account              ||--o{ recurring_rule      : "固定账单默认账户"
    category             ||--o{ recurring_rule      : "固定账单分类"
    member               ||--o{ recurring_rule      : "固定账单成员"
    recurring_rule       ||--o{ recurring_occurrence: "到期草稿"
    recurring_occurrence ||--o| txn                 : "confirmed_txn_id 确认后生成"
    import_batch         ||--o{ txn                 : "import_batch_id 来源批次"
    audit_log            }o--|| txn                 : "target_type='TXN' 逻辑关联"
    backup_record        ||--o{ audit_log           : "逻辑关联"
```

### 2.2 关系清单（文字版，含基数与删除策略）

| 关系 | 基数 | 外键 | 删除策略 | 说明 |
| --- | --- | --- | --- | --- |
| account → txn（account_id） | 1 : N | `txn.account_id` | RESTRICT | 有账单的账户禁止物理删除，只能停用 |
| account → txn（target_account_id） | 1 : N | `txn.target_account_id` | RESTRICT | 仅转账使用 |
| category → txn | 1 : N | `txn.category_id` | RESTRICT | 仅收支使用（转账为 NULL） |
| member → txn | 1 : N | `txn.member_id` | RESTRICT | 可空（"未指定"） |
| category → category | 1 : N | `category.parent_id` | RESTRICT | 自关联，最多两级；父子 `txn_type` 必须一致 |
| category → budget | 1 : N | `budget.category_id` | RESTRICT | 可空 = 总预算 |
| account/category/member → recurring_rule | 1 : N | 三个外键 | RESTRICT | 固定账单的默认值 |
| recurring_rule → recurring_occurrence | 1 : N | `recurring_occurrence.rule_id` | RESTRICT | `UNIQUE(rule_id, due_date)` 保证生成的幂等性 |
| recurring_occurrence → txn | 1 : 0..1 | `recurring_occurrence.confirmed_txn_id` | RESTRICT | `UNIQUE` 保证一笔草稿只能确认一次 |
| import_batch → txn | 1 : N | `txn.import_batch_id` | RESTRICT | 支持"整批撤销" |
| audit_log / backup_record | 独立 | — | — | 通过 `target_type` + `target_id` 逻辑关联，不用物理外键（审计必须能在目标被改动后仍存在） |

### 2.3 设计要点（为什么这样设计）

1. **转账只有一行**（`account_id` + `target_account_id`）：INV-2 由数据结构保证，半笔转账在模型上无法表达。见 DESIGN.md §6.2 与 D-2。
2. **无物理外键连接审计表**：审计日志要能记录"对象已不存在"这类事实（例如数据库被外部替换后），物理外键会造成写入失败。
3. **`txn` 与 `recurring_occurrence` 单向关联**（`occurrence.confirmed_txn_id`）：避免两表互相引用形成循环外键，使 DDL 建表顺序清晰、`VACUUM INTO`/`dump` 无隐患。
4. **余额不存"汇总表"**：`account.balance_minor` 是缓存列，权威定义是视图 `v_account_ledger_balance`（§4.1）。避免了汇总表与流水不一致时无人能判断谁对。
5. **导入档案独立成表**：家庭用户会反复导入同一来源（微信/支付宝月账单），列映射必须可复用，否则每次导入都要重配一遍列。

---

## 3. 完整表结构（DDL，可直接执行）

```sql
-- =============================================================================
--  Billing — V1__init.sql
--  数据库：SQLite 3.35+   编码：UTF-8
--  连接层强制 PRAGMA：journal_mode=WAL, synchronous=FULL, foreign_keys=ON,
--                     busy_timeout=5000, temp_store=MEMORY, cache_size=-8000
--  约定：金额单位=分(INTEGER, *_minor)；时间=TEXT 'yyyy-MM-dd HH:mm:ss'(本地)
--  本文件在执行时被包在一个事务里，失败整体回滚。
-- =============================================================================

-- -----------------------------------------------------------------------------
-- 1. schema_version : 数据库结构版本（迁移与降级检测的唯一依据）
-- -----------------------------------------------------------------------------
CREATE TABLE schema_version (
    version      INTEGER PRIMARY KEY,          -- 1,2,3...
    description  TEXT    NOT NULL,
    script_name  TEXT    NOT NULL,             -- 'V1__init.sql'
    checksum     TEXT    NOT NULL,             -- 脚本 SHA-256，检测被篡改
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
    is_system          INTEGER NOT NULL DEFAULT 0 CHECK (is_system IN (0,1)),   -- 禁止改名/停用/删除（如"其他""余额调整"）
    is_hidden          INTEGER NOT NULL DEFAULT 0 CHECK (is_hidden IN (0,1)),   -- 不出现在记账选择器（如"余额调整"）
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
CREATE UNIQUE INDEX ux_member_default ON member(is_default) WHERE is_default = 1;  -- 全局最多一个默认成员

-- -----------------------------------------------------------------------------
-- 6. import_profile : 导入列映射档案（复用"微信月账单"这类固定格式）
-- -----------------------------------------------------------------------------
CREATE TABLE import_profile (
    id           INTEGER PRIMARY KEY,
    name         TEXT NOT NULL CHECK (length(name) BETWEEN 1 AND 60),
    source_format TEXT NOT NULL CHECK (source_format IN ('XLSX','XLS','CSV')),
    mapping_json TEXT NOT NULL,          -- {amount:"F", date:"A", category:"D", account:"B", ...}
    options_json TEXT,                   -- {charset:"GBK", delimiter:",", hasHeader:true, dateFormat:"yyyy/MM/dd"}
    created_at   TEXT NOT NULL,
    updated_at   TEXT NOT NULL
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
    backup_file   TEXT,                  -- 导入前自动快照文件名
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
    CHECK (txn_type = 'INCOME' OR category_id IS NOT NULL)   -- 支出必须有分类；收入可留空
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
    submit_token    TEXT,             -- 幂等令牌：防重复点击/重放（唯一索引兜底）
    created_at      TEXT    NOT NULL,
    updated_at      TEXT    NOT NULL,

    -- 类型与字段一致性（三层保护中的数据库层）
    CHECK (txn_type <> 'TRANSFER' OR (target_account_id IS NOT NULL AND category_id IS NULL)),
    CHECK (txn_type =  'TRANSFER' OR  target_account_id IS NULL),
    CHECK (txn_type =  'TRANSFER' OR  category_id IS NOT NULL),
    CHECK (account_id <> IFNULL(target_account_id, -1)),      -- 转入转出不可同一账户
    -- 作废一致性：作废必须有原因与时间；未作废不得残留作废信息
    CHECK (status <> 'VOID'   OR (void_reason IS NOT NULL AND voided_at IS NOT NULL)),
    CHECK (status <> 'NORMAL' OR (void_reason IS NULL AND voided_at IS NULL)),
    -- 来源一致性：导入/固定账单/余额调整必须带对应标记
    CHECK (source <> 'IMPORT'     OR import_batch_id IS NOT NULL)
);

CREATE INDEX ix_txn_time        ON txn(txn_time DESC, id DESC);            -- 默认列表排序
CREATE INDEX ix_txn_account     ON txn(account_id, txn_time DESC);         -- 账户流水
CREATE INDEX ix_txn_target      ON txn(target_account_id, txn_time DESC) WHERE target_account_id IS NOT NULL;
CREATE INDEX ix_txn_category    ON txn(category_id, txn_time) WHERE category_id IS NOT NULL;
CREATE INDEX ix_txn_member      ON txn(member_id) WHERE member_id IS NOT NULL;
CREATE INDEX ix_txn_type_time   ON txn(txn_type, status, txn_time);        -- 统计主力索引
CREATE INDEX ix_txn_status_time ON txn(status, txn_time);
CREATE INDEX ix_txn_batch       ON txn(import_batch_id) WHERE import_batch_id IS NOT NULL;
CREATE INDEX ix_txn_dup_probe   ON txn(amount_minor, account_id, txn_time);-- 重复检测
CREATE UNIQUE INDEX ux_txn_submit_token ON txn(submit_token) WHERE submit_token IS NOT NULL;

-- -----------------------------------------------------------------------------
-- 10. recurring_occurrence : 固定账单到期"待确认"草稿
--     绝不自动入账：必须经用户确认才生成正式 txn（见 DESIGN.md §6.6）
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
    id            INTEGER PRIMARY KEY,
    period_type   TEXT    NOT NULL CHECK (period_type IN ('MONTH','YEAR')),
    period_key    TEXT    NOT NULL,     -- '2026-09' 或 '2026'
    category_id   INTEGER          REFERENCES category(id) ON DELETE RESTRICT,  -- NULL = 总预算
    amount_minor  INTEGER NOT NULL CHECK (amount_minor > 0 AND amount_minor <= 9999999999),
    warn_percent  INTEGER NOT NULL DEFAULT 80  CHECK (warn_percent  BETWEEN 1 AND 200),
    alert_percent INTEGER NOT NULL DEFAULT 100 CHECK (alert_percent BETWEEN 2 AND 300),
    severe_percent INTEGER NOT NULL DEFAULT 120 CHECK (severe_percent BETWEEN 3 AND 500),
    status        TEXT    NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE','INACTIVE')),
    remark        TEXT    CHECK (remark IS NULL OR length(remark) <= 200),
    created_at    TEXT    NOT NULL,
    updated_at    TEXT    NOT NULL,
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
    action      TEXT    NOT NULL,    -- TXN_CREATE/TXN_UPDATE/TXN_VOID/TXN_UNVOID/ACCOUNT_*/CATEGORY_*/
                                     -- MEMBER_*/BUDGET_*/RECURRING_*/IMPORT_*/EXPORT/BACKUP_CREATE/
                                     -- BACKUP_DELETE/RESTORE/MIGRATION/DB_CHECK/BALANCE_ADJUST/
                                     -- BALANCE_RECALC/SETTING_UPDATE/DATA_CLEANUP
    target_type TEXT,                -- TXN/ACCOUNT/CATEGORY/MEMBER/BUDGET/RECURRING/IMPORT_BATCH/
                                     -- BACKUP/DB/SETTING
    target_id   INTEGER,
    before_json TEXT,                -- 变更前快照（Jackson 序列化，超长截断到 8KB）
    after_json  TEXT,                -- 变更后快照
    result      TEXT    NOT NULL CHECK (result IN ('SUCCESS','FAILURE')),
    error_code  TEXT,
    message     TEXT,
    operator    TEXT    NOT NULL DEFAULT 'local',   -- 预留多用户；v1 固定 'local'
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
    trigger_action TEXT,             -- 触发来源：IMPORT / BATCH_VOID / RECALC / RESTORE / MIGRATION ...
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
```

### 3.1 DDL 之外的数据库级保护（触发器）

```sql
-- =============================================================================
--  触发器：把最关键的安全规则下沉到数据库层（第三层保护）
-- =============================================================================

-- T-1 财务记录禁止物理删除（INV-3 / G-19）
CREATE TRIGGER trg_txn_no_delete
BEFORE DELETE ON txn
BEGIN
    SELECT RAISE(ABORT, '财务记录禁止物理删除，请使用作废');
END;

-- T-2 账单类型必须与分类类型一致（§8.2）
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

-- T-6 有账单引用的账户禁止物理删除
-- 注意：SQLite 的 DELETE 触发器只能引用 OLD，引用 NEW 会直接报 "no such column: NEW.id"
CREATE TRIGGER trg_account_no_delete
BEFORE DELETE ON account
WHEN EXISTS (SELECT 1 FROM txn WHERE account_id = OLD.id OR target_account_id = OLD.id)
BEGIN
    SELECT RAISE(ABORT, '该账户已有账单记录，不能删除，请改为停用');
END;
```

> **维护口子（唯一例外）**：`DbMaintenanceService` 的修复流程如需绕过上述触发器，必须在显式维护事务中 `DROP TRIGGER` → 执行 → 重建触发器 → 写 `audit_log`（`action=DATA_CLEANUP`），并强制事前预快照。业务代码中**不允许**出现任何绕过写法，阶段 16 的架构测试会检查 `DROP TRIGGER` 只出现在 `db/` 与 `service/DbMaintenanceService.java` 中。

> **触发器实现注意（设计阶段实测发现，务必遵守）**
> 1. **DELETE 触发器只能引用 `OLD`**。写成 `NEW.id` 会在运行时报 `no such column: NEW.id`，保护逻辑完全失效，且用户看到的是原始 SQL 报错而非友好文案。
> 2. **`BEFORE DELETE` 触发器只对"实际存在的行"逐行触发**。`DELETE FROM txn` 在空表或条件不命中时不会触发任何触发器，因此"禁止删除"的验证用例必须先插入数据再删除，否则会得到"删除成功"的假通过。
> 3. 上述触发器是**兜底**而非主防线：Service 层仍必须先做检查并抛出带友好文案与错误码的业务异常，只有当有人绕过 Service 直接写库时，触发器才会以原始消息介入。
> 4. 种子数据中的 `exclude_from_stats=1` 是**统计正确性的承载字段**（INV-5）：两个「余额调整」分类（收入侧与支出侧）都必须带上该标记，漏掉任意一个都会让"余额调整"被算进本月收入或支出。种子脚本必须有专门的断言测试（见 [TEST_PLAN.md](TEST_PLAN.md)）。

---

## 4. 视图

### 4.1 `v_account_ledger_balance` —— 余额的权威定义（INV-1）

```sql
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
```

用途：
- **数据体检**：`SELECT * FROM v_account_ledger_balance WHERE discrepancy_minor <> 0` —— 一条 SQL 找出所有余额与流水不符的账户（这是"余额可解释"的自动验证）。
- **账户详情页"余额构成"**：复用同一 CASE 逻辑按项分解（`BalanceBreakdown`）。
- Java 侧的 `LedgerEffects.effects()`（DESIGN.md §7.2）与视图必须保持**语义等价**，二者的一致性由测试保证（见 TEST_PLAN）。

### 4.2 `v_txn_detail` —— 账单列表/导出的统一取数视图

```sql
CREATE VIEW v_txn_detail AS
SELECT t.id, t.txn_type, t.amount_minor, t.txn_time, t.remark, t.status,
       t.source, t.void_reason, t.voided_at, t.import_batch_id,
       t.created_at, t.updated_at,
       t.account_id,  a.name  AS account_name,  a.type AS account_type,
       t.target_account_id, ta.name AS target_account_name,
       t.category_id, c.name  AS category_name, c.parent_id AS category_parent_id,
       pc.name AS category_parent_name, c.exclude_from_stats,
       t.member_id,   m.name  AS member_name,
       -- 统一的方向视图：转账渲染成"转出/转入"两行时使用
       CASE WHEN t.txn_type = 'INCOME'  THEN  t.amount_minor
            WHEN t.txn_type = 'EXPENSE' THEN -t.amount_minor
            ELSE 0 END AS signed_amount_minor
FROM txn t
JOIN      account  a  ON a.id = t.account_id
LEFT JOIN account  ta ON ta.id = t.target_account_id
LEFT JOIN category c  ON c.id = t.category_id
LEFT JOIN category pc ON pc.id = c.parent_id
LEFT JOIN member   m  ON m.id = t.member_id;
```

---

## 5. 种子数据（首次运行 / migration 时写入）

### 5.1 支出分类（含图标）

| 一级 | 二级 |
| --- | --- |
| 🍚 餐饮 | 早餐、午餐、晚餐、买菜、外卖 |
| 🚌 交通 | 公交、地铁、打车、加油、停车 |
| 🏠 居住 | 房租、水费、电费、燃气、物业、宽带 |
| 🛒 购物 | 日用品、衣物、家电、数码、其他 |
| 🏥 医疗 | 药品、门诊、体检 |
| 📚 教育 | 学费、书籍、培训班 |
| 🎮 娱乐 | 电影、游戏、聚会 |
| ✈️ 旅游 | 交通、住宿、门票 |
| 🎁 人情 | 红包、礼物、请客 |
| 🐾 宠物 | 粮食、医疗 |
| 📱 通讯 | 话费、会员 |
| 📦 其他 | （系统分类，不可删改） |

### 5.2 收入分类

| 一级 | 二级 |
| --- | --- |
| 💰 工资 | 月薪、加班费 |
| 🎉 奖金 | 年终奖、绩效 |
| 💼 兼职 | — |
| 📈 投资 | 利息、分红 |
| 🧧 红包 | — |
| 📦 其他 | （系统分类） |

### 5.3 系统分类（`is_system=1`，用户不可改名/停用/删除）

| 名称 | 类型 | is_hidden | exclude_from_stats | 用途 |
| --- | --- | --- | --- | --- |
| 其他 | EXPENSE | 0 | 0 | 兜底分类，导入时无法匹配分类的落地项 |
| 其他 | INCOME | 0 | 0 | 同上 |
| 余额调整 | INCOME | 1 | **1** | 余额调整（增加方向），不出现在记账选择器 |
| 余额调整 | EXPENSE | 1 | **1** | 余额调整（减少方向） |

> 注意「其他」在支出/收入各一个（`ux_category_name` 以 `txn_type` 分隔，允许同名）；「购物 → 其他」是二级分类，与顶级「其他」不冲突（唯一索引包含 `parent_id`）。

### 5.4 首次运行初始化（`FirstRunInitializer`，单事务）

```sql
-- 1) 默认账户：现金
INSERT INTO account(name, type, initial_balance_minor, balance_minor, status, sort_order, created_at, updated_at)
VALUES ('现金', 'CASH', 0, 0, 'ACTIVE', 1, :now, :now);
-- 2) 默认成员：我
INSERT INTO member(name, status, is_default, sort_order, created_at, updated_at)
VALUES ('我', 'ACTIVE', 1, 1, :now, :now);
-- 3) 分类树（§5.1 / §5.2 / §5.3）
-- 4) 默认设置（§5.5）
-- 5) schema_version 记录 + app_setting: first.run.completed=true
```

### 5.5 默认设置项（写入 `app_setting`）

| key | 默认值 | 类型 | 说明 |
| --- | --- | --- | --- |
| `ui.theme` | `LIGHT` | STRING | `LIGHT` / `DARK` |
| `ui.font.scale` | `1.0` | DECIMAL | 0.9–1.5 |
| `txn.list.page.size` | `50` | INT | 分页大小 |
| `txn.amount.warn.minor` | `100000000` | INT | 单笔超过 ¥1,000,000 提示确认 |
| `txn.amount.warn.multiple` | `10` | INT | 超过同分类近期均值的倍数则提示 |
| `txn.duplicate.window.hours` | `24` | INT | 重复检测时间窗 |
| `txn.duplicate.remark.similarity` | `60` | INT | 备注相似度阈值（%） |
| `date.future.warn.days` | `1` | INT | 超过未来 N 天警告 |
| `date.min.year` | `2000` | INT | 早于该年份警告 |
| `txn.negative.balance.warn` | `true` | BOOL | 余额转负时提示 |
| `backup.daily.enabled` | `true` | BOOL | 启用每日自动备份 |
| `backup.keep.auto` | `30` | INT | 自动备份保留份数 |
| `backup.keep.preop` | `20` | INT | 预操作快照保留份数 |
| `backup.keep.prerestore` | `10` | INT | 恢复前快照保留份数 |
| `db.last.auto.backup.date` | — | STRING | 每日备份去重 |
| `db.last.integrity.check.at` | — | STRING | 上次完整性检查时间 |
| `error.seq.<年份>` | `0` | INT | 错误码序号（如 `error.seq.2026`） |
| `first.run.completed` | `false` | BOOL | 首次运行标记 |

---

## 6. Schema 版本与迁移

### 6.1 迁移机制（`db/Migrator.java` —— 与实际实现一致）

```
1. 读取当前库的 MAX(schema_version.version)；schema_version 表不存在（空库）→ 0
2. 取程序内置的最高版本（Migrator.SCRIPTS 清单，按版本升序，含每个脚本的 SHA-256）
3. 若 数据库版本 > 程序支持版本
      → 拒绝启动：「该数据由更新版本的 Billing 创建…请使用较新版本的程序打开」
      （防止降级写坏数据；绝不自动"降级"）
4. 若 数据库版本 < 程序版本
      → 先做 PRE_MIGRATION 备份（非空库；备份失败则中止迁移）
      → 逐个脚本按序执行，每个版本一个事务：
           读取资源 → 校验内容 SHA-256（与清单中的指纹比对，不一致立即拒绝）
           → 拆句（SqlScriptSplitter）→ 逐条校验首关键字白名单
           → 逐条 addBatch → executeBatch
           → INSERT INTO schema_version（记录版本、说明、文件名、**本次建成的结构指纹**、耗时）
           COMMIT
5. 结构指纹的两种用途（职责分离，实施时容易搞混）：
   · 脚本是否被改动 → 由清单里钉住的 SHA-256 与资源内容比对，在**执行前**发现（测试在构建期守住）；
   · 数据库结构是否被改动 → 由 IntegrityChecker 比对"记录的结构指纹 vs 当前结构指纹"，
     作为**体检问题**报给用户（不阻断启动，避免误报导致用不了账本）。
6. 所有迁移脚本必须"可重复执行安全"（使用 IF NOT EXISTS 或幂等语句），以支持断电中断后重跑
7. 脚本书写约定：触发器体的最后一行必须是**顶格的 END;**（拆句器据此判断触发器结束）；
   脚本内不得包含事务控制语句（BEGIN/COMMIT），事务边界由 Migrator 控制
```

> **实现约束（实测得出，见 DESIGN.md §20）**：sqlite-jdbc 的 `Statement.execute` 一次只执行第一条语句，
> 因此整份脚本不能一次提交；而触发器体内含分号，必须专门拆句。这两点叠加会把"脚本只执行了一半"
> 表现为"静默少建对象"，所以对真实脚本的对象数量断言是不可省的测试。

### 6.2 迁移脚本命名与规范

```
V1__init.sql         首次建库（本文 §3 + §3.1 + §4 全文 + §5 分类种子，共 118 条语句）
V2__add_tag.sql      示例：v2 增加标签
V3__add_attachment.sql  示例：v3 增加附件
```

规范：
1. **只做增量**：新增表/新增列（`ALTER TABLE ... ADD COLUMN`）/新增索引；不允许 `DROP TABLE`、不允许删除列（SQLite 3.35 前不支持 DROP COLUMN，且删列有数据丢失风险）。废弃列用"保留但不再使用"处理。
2. 新增列必须带默认值或允许 NULL，否则旧数据插入会失败。
3. 脚本内**不写** `BEGIN/COMMIT`（由 `Migrator` 控制事务边界）。
4. 大表结构调整（需要重建表）必须：新建 → 拷贝 → 校验行数 → 改名，全过程在迁移事务内。
5. 每个迁移脚本必须配套：① 迁移前用真实数据做一次演练；② 迁移后一致性核对测试；③ 在 `Migrator.SCRIPTS` 中登记并填入真实 SHA-256（`MigratorTest` 会给出应填的值）；④ 在 `docs/CHANGELOG.md` 记录。

### 6.3 v2 标签扩展的预留路径（示例，本次不实现）

```sql
-- V2__add_tag.sql （示意）
CREATE TABLE tag (
  id INTEGER PRIMARY KEY,
  name TEXT NOT NULL CHECK (length(name) BETWEEN 1 AND 20),
  color TEXT,
  created_at TEXT NOT NULL,
  updated_at TEXT NOT NULL
);
CREATE UNIQUE INDEX ux_tag_name ON tag(name);

CREATE TABLE txn_tag (
  txn_id INTEGER NOT NULL REFERENCES txn(id) ON DELETE RESTRICT,
  tag_id INTEGER NOT NULL REFERENCES tag(id) ON DELETE RESTRICT,
  PRIMARY KEY (txn_id, tag_id)
);
```

关键点：**纯新增表 + 新增关联表，不改动 `txn` 任何既有列，不触碰任何历史数据**，因此迁移风险接近零。这正是 v1 可以放心不做标签的原因。

---

## 7. 典型查询（全部参数化，供阶段 5 直接使用）

```sql
-- 7.1 账单列表分页（排序字段由白名单枚举映射，禁止拼接用户输入）
SELECT * FROM v_txn_detail
 WHERE (:ignoreStatus = 1 OR status = :status)
   AND (:ignoreType   = 1 OR txn_type = :txnType)
   AND (:ignoreDate   = 1 OR txn_time >= :fromTime)
   AND (:ignoreDate   = 1 OR txn_time <  :toTime)
   AND (:ignoreAcct   = 1 OR account_id = :accountId OR target_account_id = :accountId)
   AND (:ignoreCat    = 1 OR category_id = :categoryId
                          OR category_parent_id = :categoryId)   -- 选一级分类含其子分类
   AND (:ignoreMember = 1 OR member_id = :memberId)
   AND (:ignoreAmount = 1 OR amount_minor BETWEEN :minMinor AND :maxMinor)
   AND (:ignoreKw     = 1 OR remark LIKE :kw ESCAPE '\')
 ORDER BY txn_time DESC, id DESC          -- ← 由白名单决定，非用户字符串
 LIMIT :limit OFFSET :offset;

-- 7.2 筛选条件下的合计（与列表同条件，供"- 合计 ¥X"显示）
SELECT txn_type, COUNT(*) AS cnt, SUM(amount_minor) AS total_minor
  FROM v_txn_detail
 WHERE ... 同上条件 ...
 GROUP BY txn_type;

-- 7.3 本月收入/支出/结余（Dashboard 顶栏 + 总览）
SELECT
  IFNULL(SUM(CASE WHEN t.txn_type='INCOME'  AND c.exclude_from_stats=0 THEN t.amount_minor END),0) AS income_minor,
  IFNULL(SUM(CASE WHEN t.txn_type='EXPENSE' AND c.exclude_from_stats=0 THEN t.amount_minor END),0) AS expense_minor
FROM txn t LEFT JOIN category c ON c.id = t.category_id
WHERE t.status='NORMAL' AND t.txn_time >= :monthStart AND t.txn_time < :monthEnd;
-- 结余 = income_minor - expense_minor；转账因 txn_type 被天然排除（INV-5）

-- 7.4 分类占比（饼图）
SELECT IFNULL(pc.name, c.name) AS group_name, SUM(t.amount_minor) AS total_minor
FROM txn t
JOIN category c ON c.id = t.category_id
LEFT JOIN category pc ON pc.id = c.parent_id
WHERE t.status='NORMAL' AND t.txn_type='EXPENSE' AND c.exclude_from_stats=0
  AND t.txn_time >= :from AND t.txn_time < :to
GROUP BY IFNULL(pc.id, c.id)
ORDER BY total_minor DESC;

-- 7.5 最近 N 天趋势（折线图，一次查询返回两列）
SELECT substr(t.txn_time,1,10) AS day,
       IFNULL(SUM(CASE WHEN t.txn_type='INCOME'  AND c.exclude_from_stats=0 THEN t.amount_minor END),0) AS income_minor,
       IFNULL(SUM(CASE WHEN t.txn_type='EXPENSE' AND c.exclude_from_stats=0 THEN t.amount_minor END),0) AS expense_minor
FROM txn t LEFT JOIN category c ON c.id = t.category_id
WHERE t.status='NORMAL' AND t.txn_time >= :from AND t.txn_time < :to
GROUP BY day ORDER BY day;

-- 7.6 分类预算使用额（含子分类）
SELECT IFNULL(SUM(t.amount_minor),0)
FROM txn t JOIN category c ON c.id = t.category_id
WHERE t.status='NORMAL' AND t.txn_type='EXPENSE' AND c.exclude_from_stats=0
  AND (c.id = :categoryId OR c.parent_id = :categoryId)
  AND t.txn_time >= :periodStart AND t.txn_time < :periodEnd;

-- 7.7 账户余额构成（账户详情页）
SELECT
  IFNULL(SUM(CASE WHEN t.txn_type='INCOME'   THEN  t.amount_minor END),0) AS income_in,
  IFNULL(SUM(CASE WHEN t.txn_type='EXPENSE'  THEN -t.amount_minor END),0) AS expense_out,
  IFNULL(SUM(CASE WHEN t.txn_type='TRANSFER' AND t.account_id        = :id THEN -t.amount_minor END),0) AS transfer_out,
  IFNULL(SUM(CASE WHEN t.txn_type='TRANSFER' AND t.target_account_id = :id THEN  t.amount_minor END),0) AS transfer_in,
  IFNULL(SUM(CASE WHEN t.txn_type='INCOME'  AND c.exclude_from_stats=1 THEN  t.amount_minor END),0)
+ IFNULL(SUM(CASE WHEN t.txn_type='EXPENSE' AND c.exclude_from_stats=1 THEN -t.amount_minor END),0) AS adjust_net
FROM txn t LEFT JOIN category c ON c.id = t.category_id
WHERE t.status='NORMAL' AND (t.account_id = :id OR t.target_account_id = :id);

-- 7.8 数据体检：余额与流水不符的账户
SELECT account_id, account_name, cached_balance_minor, computed_balance_minor, discrepancy_minor
FROM v_account_ledger_balance WHERE discrepancy_minor <> 0;

-- 7.9 数据体检：孤儿引用 / 一致性
PRAGMA foreign_key_check;
SELECT COUNT(*) FROM txn WHERE txn_type='TRANSFER' AND (target_account_id IS NULL OR category_id IS NOT NULL);
SELECT COUNT(*) FROM txn WHERE status='VOID' AND (void_reason IS NULL OR voided_at IS NULL);
SELECT COUNT(*) FROM recurring_occurrence WHERE status='CONFIRMED' AND confirmed_txn_id IS NULL;
SELECT COUNT(*) FROM budget WHERE warn_percent >= alert_percent OR alert_percent >= severe_percent;
```

---

## 8. 容量与性能预估

| 项目 | 预估 | 结论 |
| --- | --- | --- |
| 家庭年记账量 | 约 3,000–8,000 笔/年 | 10 年 ≈ 8 万笔 |
| `txn` 表 8 万行磁盘占用 | 约 15–25 MB（含 9 个索引） | 完全无需分表/归档 |
| 单笔插入事务耗时 | < 5 ms（WAL + synchronous=FULL，SSD） | 记账体验无感 |
| 月报表（8 万行，走 `ix_txn_type_time`） | < 50 ms | 远优于 500ms 目标 |
| 账单列表首屏（分页 50，走 `ix_txn_time`） | < 20 ms | 优于 1s 目标 |
| 全量 `integrity_check` | 8 万行约 1–3 秒 | 手动触发可接受；启动只做 `quick_check` |
| 备份文件大小 | ≈ 数据库大小（`VACUUM INTO` 后更紧凑） | 30 份 ≈ 数百 MB，可接受 |

**索引设计说明**：每个索引都对应 §7 中的一条具体查询，不做"以防万一"的索引（写入放大与磁盘占用都是成本）。新增查询若发现慢，先 `EXPLAIN QUERY PLAN` 确认，再决定加索引并记录到本文。

---

## 9. 数据库层测试要点（详见 [TEST_PLAN.md](TEST_PLAN.md)）

| 测试 | 断言 |
| --- | --- |
| DDL 可执行性 | 全新库执行 `V1__init.sql` + 种子，`quick_check` 与 `foreign_key_check` 均无输出 |
| 幂等性 | 重复执行迁移脚本不报错、不产生重复种子数据 |
| INV-3 | `DELETE FROM txn WHERE id=?` 必须抛异常（触发器生效） |
| 金额约束 | 插入 `amount_minor = 0` / `-1` / `10000000000` 必须失败 |
| 转账一致性 | 插入 `txn_type='TRANSFER'` 且 `category_id NOT NULL` 必须失败；`account_id = target_account_id` 必须失败 |
| 分类约束 | 三级分类必须失败；子分类跨类型（收入父/支出子）必须失败 |
| 作废一致性 | `status='VOID'` 而 `void_reason IS NULL` 必须失败 |
| 作废不可改 | 修改 VOID 账单的 `amount_minor` 必须失败 |
| 预算唯一性 | 同月两条总预算（`category_id IS NULL`）必须失败（部分唯一索引生效） |
| 余额视图 | 构造转账/作废/调整混合数据后，`v_account_ledger_balance.discrepancy_minor` 必须全部为 0 |
| 最后一个账户 | 停用唯一 ACTIVE 账户必须失败 |
| PRAGMA 生效 | 每个新连接上 `foreign_keys` = 1、`journal_mode` = wal |
