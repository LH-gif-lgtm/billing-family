# R3 — Phase 4 历史账本兼容与 155 项访问元数据审计

日期：2026-11-02
结论：**A（seed-demo 生成器缺陷）已确认；B（真实迁移漏回填）未复现；C（历史导入孤儿）由既有 import-repair 处理。UNKNOWN_OWNER 不再自动修复，原始账本保持只读隔离。**

## 1. 原始账本

- 路径：`%TEMP%\V3-Phase4-Ledger\data\billing.db`
- SHA-256：`800d0a78cd6fd19cf063b13606c8ae81320f3a45536dde7c2d960f47665ba063`
- 证据：`evidence/r3/raw-sha256.txt`

结构：

| 资源 | 数量 |
| --- | --- |
| 账单 TXN | 145 |
| 账户 ACCOUNT | 4 |
| 预算 BUDGET | 4 |
| 固定账单 RECURRING_RULE | 3 |
| 储蓄目标 | 0 |
| resource_access | 1（ACCOUNT 1 / PRIVATE） |
| privacy_grant | 0 |
| 成员 | 3 |
| 身份 | 1（ADMIN / PENDING） |

## 2. 155 项明细与问题回答

1. **155 项分别是什么？** 145 TXN + 3 ACCOUNT + 4 BUDGET + 3 RECURRING_RULE。
2. **是否全部为交易？** 不是；145 笔交易 + 10 项非交易资源（3 账户 + 4 预算 + 3 固定账单）。
3. **是否存在账户、预算或储蓄目标？** 3 账户、4 预算、0 储蓄目标（储蓄目标表为空）。
4. **能否确认创建者？** 不能。Phase 4 的 account/budget/recurring_rule 没有 owner 列；145 笔 `txn.member_id` 全部为 NULL。
5. **能否确认家庭归属？** 不能。没有 owner/audit 证据支持任何一条属于 FAMILY。
6. **是否存在 PRIVATE 资源？** 原始唯一 access 是 ACCOUNT 1 / PRIVATE；155 项缺失行本身没有 visibility 元数据。
7. **是否存在已撤销成员？** 3 个 member，只有 1 个 identity（ADMIN/PENDING）；另外两个成员没有登录身份。没有证据说明缺失资源属于谁。
8. **是否存在孤立账户？** 无。4 个账户都被账单引用（现金 1、工资卡 45、微信 69、支付宝 47）。
9. **是否有重复授权？** `resource_access(resource_type,resource_id)` 唯一约束；原始只有 1 行，无重复。
10. **账户与交易访问范围是否冲突？** 无法判断；交易没有 access，账户只有 ACCOUNT 1 PRIVATE。

## 3. 三类缺口结论

### A. Phase 4 `seed-demo` 生成器缺陷 — 确认

`DemoDataSeeder`（`488713a`）明确“全部走 Service”，但使用的是 `AccountService` / `TransactionService` 等**不带 TXN 授权写入**的路径；它没有写 `resource_access`。因此演示账本生成后，145 笔交易/3 账户/4 预算/3 规则缺少授权。这是生成器缺陷，不是迁移缺陷。

### B. 真实迁移缺陷 — 未复现

`V2__family_security.sql` 对迁移时已存在的 account/txn/budget/recurring_rule 有 4 条回填语句。没有找到 v1→v2 漏回填样本。保持 **NOT REPRODUCED**。

### C. 历史导入孤儿 — 交给既有工具

`txn.import_batch_id` 非空且缺 access 的行由 `BillingCli import-repair` 依据批次/审计/操作者证据处理。本工具不接管。

## 4. 当前修复策略（已收紧）

| 分类 | 处理 |
| --- | --- |
| DETERMINISTIC（行内 member_id） | 可补写；owner 冲突则跳过 |
| NEEDS_CONFIRMATION（单成员家庭、无 owner 字段） | 必须显式 owner + visibility + 确认词 |
| UNKNOWN_OWNER | **永不补写**；即使显式提供 owner/FAMILY 也返回 0，保持隔离 |
| HISTORICAL_IMPORT_ORPHAN | 交给 import-repair |

关键代码：`LegacyAccessRepairService.repair` 的候选过滤只保留 DETERMINISTIC / NEEDS_CONFIRMATION；`skippedUnknownOwner` 单独计数。

## 5. 原始账本实测

### 5.1 diagnose

```
缺失授权 155 项（账户 3 / 账单 145 / 预算 4 / 固定账单 3）；
可确定归属 0，需用户确认 0，UNKNOWN_OWNER 155，历史导入 0
```

退出码 1。输出：`evidence/r3/raw-diagnose.txt`。

### 5.2 apply 显式 owner/FAMILY

```
没有可安全修复的旧版授权缺口；UNKNOWN_OWNER 保持隔离，未写入任何授权。
```

退出码 1；`resource_access` 仍只有 1 行（ACCOUNT 1 PRIVATE）。输出：`evidence/r3/raw-apply-refused.txt`。

### 5.3 结论

原始账本不能通过本工具补写；2.1.0 打开仍只显示「现金 635.00」。这是**安全的隔离结果**，不是待修复失败。

## 6. 受控迁移测试

`LegacyAccessRepairServiceTest` 3/3 PASS：

1. 单成员：诊断 → 显式修复 → 缺口 0 → 二次 apply 插入 0；已有 PRIVATE 不覆盖。
2. 多成员：UNKNOWN_OWNER 行即使有确认词也插入 0，缺口保持隔离，不产生写入快照。
3. 事务中途失败：第一行已插入、第二行注入异常 → 事务回滚，两行 access 都不存在，修复前快照保留。

## 7. 备份 / 恢复

在原始账本副本上：

- `BillingCli backup` 生成 `backup_2026-11-02_213324_MANUAL.db`；
- `BillingCli restore <file>` 输入确认词「恢复」；
- 恢复前自动生成 `PRE_RESTORE` 快照，原库保留为 `billing.db.replaced_20261102213340`；
- 恢复后 `check --full`：20 表 / 34 索引 / 8 触发器 / 2 视图，结构指纹一致，数据体检通过；
- `stats`：4 账户 / 66 分类 / 3 成员 / 145 账单 / 1 作废。

证据：`evidence/r3/restore-*.txt`。

## 8. 当前兼容性策略

| 场景 | 行为 |
| --- | --- |
| schema v1→v2 正常迁移 | V2 迁移自动回填 4 类 access |
| 单成员家庭缺 access | CLI 显式 owner + visibility + 确认词后修复 |
| 多成员且无 owner 证据 | UNKNOWN_OWNER，只读隔离；不自动公开 |
| 历史导入孤儿 | `import-repair` 依据批次/审计证据 |
| 无安全迁移路径 | 保留原库，工具退出非 0，列出明细；用户可继续使用可见数据 |

## 9. 未覆盖

- 真实 v1→v2 漏回填样本未找到。
- 未在真实用户账本上执行任何修复。
- 原始账本的 GUI 兼容仅验证“只显示现金 635.00”；没有把合成兼容副本当作自动修复结果。
