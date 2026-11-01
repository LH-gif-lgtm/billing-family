# H1 历史导入授权诊断与修复

> 日期：2026-11-01
> 分支：`phase5-professional-reports`
> 状态：**工具与自动化测试完成；未对真实账本执行 apply；未修改任何真实备份。**
> Schema：V2，未变更；未新增表/索引/触发器。

---

## 1. 问题

P5-0 修复了“新导入”的交易授权，但修复前已经落库的导入交易可能只有
`txn.import_batch_id`，没有 `resource_access(TXN, id)`。这些交易：

- 余额与统计基础表里仍然存在；
- 授权列表、报表、导出、智能分析看不到它们；
- 不能通过“删除”修正（财务记录禁止物理删除）；
- 不能简单补成管理员，否则会把别人的私人导入暴露给管理员。

---

## 2. 数据证据与限制

### 2.1 现有结构

| 结构 | 事实 |
| --- | --- |
| `txn.import_batch_id` | 导入交易指向批次，有外键与索引 |
| `import_batch` | 批次状态、文件名、时间、导入行数、备份文件名 |
| `import_batch_item` | **不存在**；没有逐行导入明细表 |
| `resource_access` | 只有当前授权，没有历史版本 |
| `privacy_grant` | 只有授权/撤销时间，没有“导入当时”的可见性快照 |
| `audit_log` | `IMPORT` 成功记录含 `after_json.batchId` 与 `operator=identity:<id>` |

因此，修复只能依赖：

1. 批次状态；
2. 唯一成功导入审计中的操作者；
3. 当前账户授权（只用于判断“是否安全”，不用于反推历史授权）。

### 2.2 明确不能做的事

- 不能仅凭“当前管理员”确定 owner；
- 不能仅凭账户当前可见性反推导入时的隐私授权；
- 不能把无审计、审计被截断、多审计、身份已删除的记录自动补成某个人；
- 不能修改 `txn.member_id`（那是“谁花的钱”，不是安全 owner）；
- 不能自动修复失败/已撤销批次；
- 不能在真实账本上自动执行 apply。

---

## 3. 判定规则

自动修复必须同时满足：

| 条件 | 不满足时 |
| --- | --- |
| 批次 `status=SUCCESS` | 标记“需人工”，不写 |
| 该批次仅有一条 `IMPORT` 成功审计 | 标记“需人工”，不写 |
| 审计 `after_json.batchId` 与批次精确相等 | 标记“需人工”，不写 |
| `operator` 是 `identity:<数字>` 且身份仍存在 | 标记“需人工”，不写 |
| 身份对应成员仍存在 | 标记“需人工”，不写 |
| 账户有 `resource_access(ACCOUNT)` | 标记“需人工”，不写 |
| 账户 `FAMILY`，或账户 owner = 历史操作者 | 标记“需人工”，不写 |

满足后：

- `owner_member_id` = 历史导入操作者的成员；
- `visibility` = 账户 `FAMILY` → `FAMILY`，否则 → `PRIVATE`；
- `household_id` = 账户所属 household；
- 只对缺失的 TXN 授权插入；已有授权一律不覆盖。

这与 P5-0 的新导入规则一致，但 owner 来自历史证据，不来自当前会话。

---

## 4. 工具

### 4.1 命令

```bat
java -cp "app/*;billing.jar" com.billing.cli.BillingCli import-repair diagnose
java -cp "app/*;billing.jar" com.billing.cli.BillingCli import-repair dry-run
java -cp "app/*;billing.jar" com.billing.cli.BillingCli import-repair apply REPAIR_IMPORT_ACCESS
```

| 命令 | 写数据 | 生成快照 | 写审计 |
| --- | --- | --- | --- |
| `diagnose` | 否 | 否 | 否 |
| `dry-run` | 否 | 否 | 否 |
| `apply` | 仅缺失授权 | 有可修复项时先生成 | 有写入时写一条 `IMPORT_REPAIR` |

退出码：

- `0`：没有无法判断的记录（或修复后没有）；
- `1`：仍有需要人工处理的记录；
- `2`：执行失败。

### 4.2 执行顺序

```text
诊断
  → 校验确认词
  → 生成 PRE_IMPORT_REPAIR 快照并校验
  → 写事务内重新诊断
  → 逐条 saveAccess（已存在则跳过）
  → 同一事务写 IMPORT_REPAIR 审计
  → 提交
  → 再次诊断并打印剩余
```

### 4.3 备份与回滚

- 快照由 `DbSnapshot` 生成并做只读完整性校验；测试中再次校验通过。
- 快照文件形如：
  `backup/backup_YYYY-MM-DD_HHmmss_PRE_IMPORT_REPAIR.db`
- 事务失败时 `resource_access` 与审计一起回滚；快照保留。
- 人工回滚：**关闭程序**，先把当前 `data/billing.db`（以及 `-wal`/`-shm`）移到安全位置，
  再把 PRE_IMPORT_REPAIR 快照复制为 `data/billing.db`，然后启动程序并执行 `check --full`。
  不要在程序打开数据库时覆盖文件。
- 该快照不是“备份列表”中的登记备份；它是最小安全回退点，不参与自动清理。

---

## 5. 测试

`src/test/java/com/billing/service/HistoricalImportRepairServiceTest.java`：

| 用例 | 覆盖 |
| --- | --- |
| H1-01 | 两笔历史导入缺授权 → 诊断 → 错误确认词不改数据 → 修复 → 报表/授权导出可见 → 幂等 |
| H1-02 | 没有导入审计 → 只报告，不猜测，不生成快照 |
| H1-03 | 账户非家庭可见且操作者不是账户所有者 → 拒绝用当前账户权限推断 |
| H1-04 | 事务内插入授权后抛异常 → 回滚；之后可正常修复 |

实测：

```text
Tests run: 4, Failures: 0, Errors: 0, Skipped: 0
BUILD SUCCESS
```

同时断言：

- 修复后 `ReportQueryService.summary` 支出增加 400.00；
- `AuthorizedFinanceQueryService.exportTransactions` 能看到该批次交易；
- 快照 `DbSnapshot.verify(...).integrityOk() == true`；
- 修复审计只写一条；
- 重复执行不重复写审计、不再生成快照。

---

## 6. 真实数据状态

- 未对 `data/billing.db`、`dist/Billing/data/billing.db` 或任何真实备份执行 `apply`。
- 未修改真实账本、真实备份、正式 dist、Phase 4 标签。
- 已对 `data/billing.db` 的临时副本执行只读 `dry-run`：
  `导入交易 0 笔；缺少授权 0 笔；可自动修复 0 笔；无法判断 0 笔；EXIT=0`。
  该副本只用于验证 CLI 路径，不包含历史导入样本；apply 行为由临时 JUnit 库覆盖。
- 若用户要在自己的账本上使用：先关闭程序，复制整个数据目录到独立位置，
  在副本上运行 `diagnose`/`dry-run`，确认输出后再决定是否对原账本 `apply`。
- 仍需人工确认的记录（无审计/多审计/权限冲突）不会被工具自动处理。

---

## 7. 残余

1. `import_batch` 没有逐行明细，无法定位“同一批次里某一行来自哪个操作者”；
2. 历史隐私授权没有版本，工具只能区分“账户家庭可见/操作者是账户 owner/冲突”；
3. CLI 修复审计归属为 `local`，因为离线维护没有登录会话；界面没有暴露该修复入口；
4. 未在真实数据上执行 apply（安全边界要求，非技术失败）。
