# PHASE5-TRUST-CLOSURE T2 — Phase 4 旧账本资源授权兼容

日期：2026-11-02
结论：**缺口已定位并给出可复核的受控修复路径；原始账本不能自动修复，保持 UNKNOWN_OWNER**

> **2026-11-02 发行准备修正**：在 `phase5-final-release-readiness` 中，策略已收紧为
> **UNKNOWN_OWNER 永不自动补写**，即使提供 `apply <owner> FAMILY` 确认词也只返回 0 并保持隔离。
> 本文第 5 节记录的“显式 apply 1 FAMILY 补写 155 项”是修正前的合成对照演示，
> **不再代表当前工具行为或推荐操作**。当前结论见
> `docs/release-readiness/PHASE4_COMPATIBILITY_AUDIT.md`。

## 1. 证据来源

- Phase 4 封板：`billing-phase4-final` → `488713a`
- 原始合成账本：`%TEMP%\V3-Phase4-Ledger\data\billing.db`
  - SHA-256：`800d0a78cd6fd19cf063b13606c8ae81320f3a45536dde7c2d960f47665ba063`
  - 145 账单 / 4 账户 / 66 分类 / 4 预算 / 3 固定账单规则 / 3 成员 / 1 身份 / 0 活跃授权
  - `resource_access` 只有 1 行：ACCOUNT 1 / PRIVATE
- 兼容对照副本：`%TEMP%\V3-Phase4-Compat\Billing`
  - 手工补写后：ACCOUNT 2–4 FAMILY、145 TXN FAMILY、4 BUDGET FAMILY、3 RECURRING_RULE FAMILY
  - 2.1.0 打开/导出：145 账单 / 4 账户 / 66 分类 / 4 预算 / 3 规则；余额不变
- 本轮 CLI 修复副本：`%TEMP%\billing-t2-cli\Billing`
  - 由原始账本复制，使用新工具修复，未手工写 access

## 2. 三类缺口的区分结论

### A. Phase 4 `seed-demo` 生成器缺陷 — 已确认

- `V2__family_security.sql` 的迁移会为**迁移时已存在**的 account/txn/budget/recurring_rule 回填 `resource_access`。
- 原始账本是 schema v2，`seed-demo` 在迁移完成后才插入演示数据，因此这些行没有 access。
- 这与“真实迁移漏回填”不同：迁移 SQL 本身有 4 条回填语句。
- 证据：155 项缺失（3 账户 + 145 账单 + 4 预算 + 3 规则），全部没有 owner 证据。

### B. Phase 4 真实账本迁移缺陷 — 未复现

- 本轮没有发现能证明“v1 数据迁移到 v2 时漏写 access”的样本。
- V2 迁移对四种资源都有回填语句；`check --full` 对修复后的账本通过。
- 结论保持 **NOT REPRODUCED**，不把 seed-demo 缺陷扩大解释为迁移缺陷。

### C. 历史导入孤儿 — 已由既有工具覆盖

- `import_batch_id` 非空的缺失账单被归类为 `HISTORICAL_IMPORT_ORPHAN`。
- 该类账单不由本工具处理，继续使用既有 `BillingCli import-repair diagnose|dry-run|apply`（基于批次状态、导入审计、操作者身份、账户授权证据）。
- 本轮未新增历史导入样本；既有实现与测试保留。

## 3. 原始账本为什么不能自动修复

Phase 4 表结构：

- `account`、`budget`、`recurring_rule` **没有 owner 列**；
- 145 笔 `txn.member_id` 全部为 `NULL`；
- 账本内有 3 个成员，无法从数据判断这 155 项属于谁。

因此任何“默认归管理员”“归默认成员”“全部 FAMILY”的自动修复都是猜测。工具对这类行的分类是 `UNKNOWN_OWNER`；单成员家庭才会给出 `NEEDS_CONFIRMATION` 建议值，仍需人工确认。

## 4. 受控修复工具

新增 `LegacyAccessRepairService` 与 CLI：

```
java -cp "app/*" com.billing.cli.BillingCli legacy-access-repair diagnose
java -cp "app/*" com.billing.cli.BillingCli legacy-access-repair dry-run
java -cp "app/*" com.billing.cli.BillingCli legacy-access-repair apply <成员ID> <FAMILY|PRIVATE> REPAIR_LEGACY_ACCESS
```

行为：

| 要求 | 实现 |
| --- | --- |
| 只读扫描 | `diagnose` / `dry-run` 使用短读连接，不写快照/审计/数据 |
| 预览 | 输出每项类型、ID、名称、分类、建议 owner、原因；最多展开 200 行 |
| 不猜 owner | 无 owner 证据 → `UNKNOWN_OWNER`；单成员 → `NEEDS_CONFIRMATION` |
| 显式确认 | 必须提供成员 ID、可见性、确认词 `REPAIR_LEGACY_ACCESS` |
| 备份 | 写入前 `SafetySnapshotService.beforeOperation("LEGACY_ACCESS_REPAIR")` |
| 事务 / 回滚 | 全部写入在 `TxManager.inTransaction` 内；异常抛出后事务回滚 |
| 幂等 | `INSERT OR IGNORE`；已有 access 不覆盖；第二次 apply 插入 0 |
| 审计 | 写入 `LEGACY_ACCESS_REPAIR`，记录 owner、visibility、inserted、ownerConflicts |
| 修复后验证 | 再次 `diagnose()`；返回 remaining；`totalMissing()==0` 才退出 0 |
| 启动自动执行 | 无。仅 CLI 显式调用；启动流程不引用该服务 |

归属冲突：若 `txn.member_id` / `recurring_rule.member_id` 与操作者指定 owner 不同，工具跳过并计入 `ownerConflicts`，不强行改归属。

## 5. 本轮 CLI 实测（原始账本副本）

### 5.1 诊断

```
只读诊断：缺失授权 155 项（账户 3 / 账单 145 / 预算 4 / 固定账单 3）；
可确定归属 0，需用户确认 0，UNKNOWN_OWNER 155，历史导入 0
```

退出码 1。没有任何写入。

### 5.2 显式修复

```
legacy-access-repair apply 1 FAMILY REPAIR_LEGACY_ACCESS
已补写 155 项授权；跳过历史导入 0 项，归属冲突 0 项；
缺失授权 0 项（账户 0 / 账单 0 / 预算 0 / 固定账单 0）
修复前快照：...\backup\backup_2026-11-02_173954_PRE_LEGACY_ACCESS_REPAIR.db
```

结果：

- `resource_access`：ACCOUNT 3 FAMILY + 1 PRIVATE（原 ACCOUNT 1 未被覆盖）；TXN 145 FAMILY；BUDGET 4 FAMILY；RECURRING_RULE 3 FAMILY
- 审计：`LEGACY_ACCESS_REPAIR`，`inserted=155`
- 快照文件存在（446,464 bytes）

### 5.3 幂等

第二次执行：

```
没有需要修复的旧版授权缺口。
```

插入 0，退出码 0。

### 5.4 修复后体检

```
账户数量：4；启用账户：4；分类：66；成员：3；账单：145；作废：1
检查方式：integrity_check
结构统计：表 20 / 索引 34 / 触发器 8 / 视图 2
结构指纹：与记录一致
数据体检通过，未发现问题。
```

## 6. 原始 vs 修复后的 2.1.0 行为

| 账本 | 2.1.0 可见内容 | 结果 |
| --- | --- | --- |
| 原始 `seed-demo` 账本 | 只有「现金 635.00」；其余 3 账户与 145 笔历史不可见 | **FAIL / 兼容风险** |
| 手工补写 access 的兼容副本 | 4 账户、145 账单、66 分类、4 预算、3 规则；余额 工资卡 92,216.40 / 微信 25,068.50 / 支付宝 12,695.50 / 现金 635.00 | PASS（对照） |
| 本轮 CLI 修复副本 | `check --full` 通过；access 与兼容副本同构（ACCOUNT 1 PRIVATE，其余 FAMILY） | PASS（数据/结构） |

说明：本轮 CLI 修复副本没有再次跑一遍完整 GUI 截图；2.1.0 的 GUI 行为证据来自同构的兼容副本（`v3-phase4-dashboard2.png`、`v3-phase4-accounts2.png`、`v3-phase4-report2.png`）。这是已验证的同构对照，不是对 CLI 副本的二次 GUI 验收。

## 7. 自动化测试

`LegacyAccessRepairServiceTest`：

- 删除默认账户与一笔账单的 access；
- 诊断出缺口；账户为 `NEEDS_CONFIRMATION`，账单因带 `member_id` 为 `DETERMINISTIC`；
- 显式修复后缺口为 0，快照存在；
- 新补写的账单为 FAMILY；
- 原有账户的 PRIVATE 授权未被覆盖；
- 第二次修复插入 0。

结果：1/1 PASS。

## 8. 限制 / 未覆盖

- 未构造“事务中途失败”的动态回滚测试；回滚依赖 `TxManager` 的既有事务语义和快照，本轮只做了成功路径与幂等测试。该项为 **PARTIAL**。
- 未在真实用户账本上执行任何修复；所有修复只在 `%TEMP%` 合成副本。
- 未证明所有 Phase 4 真实账本都缺少 owner 证据；工具会逐行分类，`DETERMINISTIC` 行可确定归属，`UNKNOWN_OWNER` 行必须人工确认。
- 修复后的 GUI 未二次截图；同构兼容副本已验收，但不等于对 CLI 副本的独立 GUI 验收。

## 9. 结论

T2 的“区分 A/B/C + 只读诊断 + 显式确认 + 备份/事务/审计/幂等 + 修复后验证”已实现并有真实 CLI 证据。原始账本因缺少 owner 证据，正确结果就是 **UNKNOWN_OWNER，不能自动修复**；这不是工具失败，而是数据事实。T2 整体为 **PASS（受控修复路径）/ PARTIAL（真实迁移缺陷与动态回滚未覆盖）**。
