# PHASE5-TRUST-AND-COMPATIBILITY-CLOSURE-01 — P0 基线

日期：2026-11-02
分支：`phase5-professional-reports`
基线代码 HEAD：`a88e506`（`fix(recurring): preflight recent verification before opening rule editor`）
基线文档 HEAD：`1a152f3`（`docs(acceptance): record V3 final closure and B verdict`）
Phase 4 封板标签：`billing-phase4-final` → `488713a`
Schema：V2（20 表 / 34 索引 / 8 触发器 / 2 视图），本任务未升级 Schema。

## 1. 基线状态

| 项目 | 基线值 | 说明 |
| --- | --- | --- |
| 全量测试（本任务开始前） | 960 tests / 0 failures / 0 errors / 2 skipped | 105 个 Surefire XML |
| V3 F1 矩阵 | 30 PASS / 3 PARTIAL / 0 NOT TESTED | 33 步 |
| 候选包 | `%TEMP%\Billing-2.1.0-V3-Final-Candidate\Billing` | JAR `7ba1b854…b85`，EXE `0bb30c47…`，CFG `b8e92744…` |
| 正式 `dist/Billing` | 未覆盖 | 本任务禁止覆盖 |
| Phase 4 合成账本 | `%TEMP%\V3-Phase4-Ledger\data\billing.db` | SHA-256 `800d0a78…a063`，145 账单 / 4 账户 / 3 成员 |
| Phase 4 兼容副本 | `%TEMP%\V3-Phase4-Compat\Billing` | 手工补写 access 后的对照样本 |
| Mimosa | 最近 diff 扫描 0 findings，但状态仍为 `inconclusive/partial` | 不得写成“安全认证通过” |

## 2. 三个缺口在基线上的实际表现

### T1 — 数据库读取失败 / 旧缓存

- 基线上破坏数据库读取后刷新总览，页面仍然显示 `¥12,000`、`¥2,176` 等旧金额，只弹错误提示，没有隐藏旧快照。
- 账单列表失败时同样保留旧行。
- 因此基线的 T1 结论是 **FAIL**，不是 PARTIAL。

### T2 — Phase 4 旧账本授权兼容

- 原始 `seed-demo` 合成账本只有 1 条 `resource_access`（ACCOUNT 1 / PRIVATE）。
- 另有 3 个账户、145 笔账单、4 个预算、3 条固定账单规则完全没有授权。
- 2.1.0 打开原始账本时只显示「现金 635.00」，其余账户与历史不可见。
- 手工补写 access 后的兼容副本可以显示 4 个账户、145 笔账单、66 个分类、4 个预算、3 条规则，余额不变。
- 原始账本无法从行内字段确定 owner：Phase 4 的 account/budget/recurring_rule 没有 owner 列，145 笔账单的 `member_id` 全为 NULL。因此基线上不能自动修复，也不能猜 owner。
- 基线结论：**PARTIAL / 风险未闭环**。

### T3 — 账单级 TXN 授权 GUI

- 服务层已有 TXN grant/revoke 能力，但家庭中心的“隐私授权”资源下拉只列 ACCOUNT / BUDGET / SAVINGS_GOAL。
- 桌面用户无法为单笔 PRIVATE 账单授权。
- 基线结论：**NOT IMPLEMENTED**。

## 3. 本任务改动范围

未提交改动（相对 `a88e506`）：

- T1：`DashboardController`、`DashboardViewModel`、`TxnListController`、`TxnListViewModel`、`ReportCenterController`、新增 `QueryState`
- T3：`FamilyCenterController` 增加 TXN 资源
- T2：新增 `LegacyAccessRepairService`、`BillingCli legacy-access-repair`、`AuditAction.LEGACY_ACCESS_REPAIR`
- 测试：Dashboard/TxnList/Family/Phase4E 扩展，新增 `LegacyAccessRepairServiceTest`

## 4. 安全与数据边界

- 所有实验均使用 `%TEMP%` 下的独立副本；未修改真实账本、真实备份、`%LOCALAPPDATA%\Billing` 或正式 `dist/Billing`。
- 未创建正式 Phase 5 标签，未 push。
- 未降低 PBKDF2/PIN/会话/授权规则，未自动公开任何成员的 PRIVATE 数据。
- T2 的写入工具必须显式提供成员 ID、可见性和确认词；默认只读诊断。
- Mimosa 的 `inconclusive/partial` 状态保持原样，不宣称安全认证通过。

## 5. P0 结论

基线具备可复现的失败证据：T1 FAIL、T2 PARTIAL、T3 NOT IMPLEMENTED。后续 P1–P6 必须给出新的真实 GUI / CLI / 测试证据，不能用旧候选包或旧截图代替。
