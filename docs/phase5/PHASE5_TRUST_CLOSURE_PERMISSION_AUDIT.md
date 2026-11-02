# PHASE5-TRUST-CLOSURE P4 — 跨模块隐私与数据一致性复核

日期：2026-11-02
范围：T1/T2/T3 改动涉及的授权、失败状态、导出/打印、旧账本修复。

## 1. 授权维度

项目有两条独立的授权维度，不能互相替代：

| 维度 | 表 | 作用 |
| --- | --- | --- |
| 账户可见性 | `resource_access(ACCOUNT)` | 成员能看到哪些账户及其余额 |
| 账单可见性 | `resource_access(TXN)` | 成员能看到哪些账单 |
| 临时授权 | `privacy_grant` | owner 把某个资源临时授权给另一个身份，可撤销 |

账单查询谓词（`AuthorizedTxnRepository`）：

- owner 本人；或
- `FAMILY`；或
- `PERSONAL_SHARED` 且当前角色不是 `GUEST`；或
- 存在未撤销、未过期的 `privacy_grant`。

账户查询走独立谓词。T3 的 TXN 授权不会改变账户可见性，也不会把成员 PRIVATE 账户暴露给管理员。

## 2. 本轮改动复核

### T1

- 失败时清空页面快照，不写“最后成功时间”。
- 报告失败/取消后清空 `summaryResult` 并禁用导出/打印；导出任务本身再次校验 actor identity + session generation，旧结果不会交付。
- 未改动任何授权判断；没有把错误状态当成“无权限”或“空数据”处理。

### T2

- 修复工具默认只读；写入必须显式 owner + visibility + 确认词。
- `INSERT OR IGNORE` 不覆盖已有 access；确定性 owner 冲突时跳过。
- 快照 + 单事务 + 审计 + 修复后重新扫描。
- 不在启动流程中调用；不自动授予管理员访问其他成员 PRIVATE 数据。
- 历史导入孤儿继续走既有 `import-repair`，不混入旧版资源修复。

### T3

- 家庭中心只列出当前成员自己拥有的 PRIVATE 账单。
- grant/revoke 仍由 `FamilyCollaborationService` 做 owner、recent verification、grantId 校验。
- 撤销后 `requireView`、列表、详情、报表立即拒绝；T3 自动化测试覆盖。
- 没有新增“管理员自动可见”或“guest 写入”路径。

## 3. 数据正确性

- T1 只改 UI 状态与清空逻辑，不改数据库。
- T2 只补 `resource_access`，不改账单/账户/余额；修复后 `check --full` 通过（20 表 / 34 索引 / 8 触发器 / 2 视图，结构指纹一致）。
- T3 只新增 grant/revoke 行；不改账单归属或金额。
- 新增 `QueryState` 是 UI 状态枚举，不持久化。
- 新增 `AuditAction.LEGACY_ACCESS_REPAIR` 只增加审计动作，不改变既有动作语义。

## 4. 残留风险

| 风险 | 级别 | 说明 |
| --- | --- | --- |
| T1 异步竞态未做毫秒级压测 | P2 | 报告页已有 ticket/generation/actor 四重校验；动态竞态测试仍缺 |
| 外壳状态栏不随单页失败失效 | P3 | “数据库正常 / 待确认账单 N 笔”来自外壳，失败页仍可能显示旧计数；金额与列表已清空 |
| T2 真实迁移缺陷未复现 | P2 | 只确认了 seed-demo 生成器缺陷；没有 v1→v2 漏回填样本 |
| T2 动态回滚未测 | P2 | 事务回滚依赖 TxManager；成功路径与幂等已测 |
| T3 grantee GUI 全链路未逐项点击 | P2 | 服务/报表层已测；CSV/XLSX/打印未在撤销后逐项 GUI 验证 |
| Mimosa 扫描状态 | P2 | 最近 diff 扫描 0 findings，但工具状态仍 `inconclusive/partial`，不是安全认证 |

## 5. 结论

本轮改动没有引入新的越权路径，也没有降低任何认证/授权规则。T1/T2/T3 的核心安全边界保持；上述残留风险均为 P2/P3，不构成新的 P0/P1。
