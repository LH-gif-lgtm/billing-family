# Billing V2.0 第五阶段数据与权限审计

> 任务：`PHASE5-PLANNING-00`（只读）
> 基线：`488713a`；日期：2026-11-01
> 范围：报表、导出、统计、智能分析、导入路径的数据可见性与资源归属。
> 约束：不修改代码/测试/Schema；本文是审计结论，不是修复实施。

---

## 1. 结论摘要

1. **生产报表/导出/智能分析的主路径已按 actor 授权**：`ReportsController → ReportViewModel → FamilyFinanceService → AuthorizedFamilyFinanceRepository/AuthorizedTxnRepository`；导出使用 `AuthorizedExportService`；F-3 已把导出 actor 绑定到点击时。
2. **管理员不自动获得他人 PRIVATE**：SQL 可见性谓词与 `FamilyFinanceAuthorizationTest` 验证了账户、预算、目标、交易、统计和导出；`AccessControlService.canView()` 也不因管理员角色自动放行私人资源。
3. **没有发现普通成员/访客可直接利用的生产查询旁路**。旧 `ReportService`/`DashboardService`/`StatsQueries` 仍公开装配，但生产 UI 当前不调用；它们是潜在旁路，不是当前已利用漏洞。
4. **发现 1 个 P1（候选 P0）导入路径缺陷**：`ImportService.preview()` 按全量账户解析，`TransactionService.importRows()` 不建立 `resource_access`；静态链路显示导入账单在授权 UI 中不可见，且管理员可通过文件账户列写入他人 PRIVATE 账户。
5. **报表层面的权限测试不完整**：服务层 totals/export 有覆盖，但分类/日/成员聚合、`ReportViewModel`、报表页导出/打印没有管理员/成员/访客矩阵。
6. **第五阶段任何报表/导出实现必须继续使用 actor 显式传入的授权门面**；不得复用旧 `ReportService/DashboardService/StatsQueries` 的无 actor 方法。

---

## 2. 当前安全模型

### 2.1 身份与角色

- `AccessContext` 是不可变快照：`sessionId/identityId/householdId/memberId/role/authenticatedAt/lastVerifiedAt`。
- `FamilyRole`：`ADMIN`、`MEMBER`、`GUEST`；`canWrite()` 仅 `ADMIN/MEMBER`。
- `AuthenticationService`：`requireActiveSession`、`requireAdmin`、`requireRecentVerification`（5 分钟窗口）。
- `SecuritySession`：单桌面当前身份；切换/退出递增 generation 并清空敏感状态；`switchAndRevoke` 有两级失败阶梯。

### 2.2 可见性

`DataVisibility`：`FAMILY`、`PERSONAL_SHARED`、`PRIVATE`。资源类型：`ACCOUNT/TXN/BUDGET/RECURRING_RULE/SAVINGS_GOAL`。

`AccessControlService.canView()` 的语义：

- 同一 household；
- owner 本人可看；
- `FAMILY` 可看；
- `PERSONAL_SHARED`：非 GUEST 可看；
- `PRIVATE`：只有 owner 或存在未撤销、未过期的 `privacy_grant`（可按资源类型/id 或全类型）可看。

`requireModify()`：必须可写，且 owner 或（ADMIN 且资源为 FAMILY）。管理员不因角色自动修改他人 PRIVATE。

### 2.3 SQL 边界

`AuthorizedTxnRepository.ACCESS`（交易）与 `AuthorizedFamilyFinanceRepository.visible()`（账户/预算/交易聚合/目标）都在 SQL 内判断：

```text
household_id = actor.householdId
AND (owner_member_id = actor.memberId
     OR visibility='FAMILY'
     OR (visibility='PERSONAL_SHARED' AND actor.role <> 'GUEST')
     OR EXISTS (privacy_grant ...))
```

因此未授权行不会在 Java 层被“取出来再过滤”；这是正确的边界设计。

### 2.4 写路径

生产写路径：

- 手工记账/修改/作废/预算/账户/固定账单：`FamilyFinanceService` 先 `requireWriter`/`requireModify`，再调用业务服务，事务内 `AccessControlService.assign()` 建立 `resource_access`。
- 导出：只读，`AuthorizedExportService` 先授权取行。
- 高危：`PrivilegedOperationsService` 要求 ADMIN + 近期二次验证。
- 导入：`PrivilegedOperationsService.executeImport()` 只要求 ADMIN + 近期验证；**没有资源级 `requireView/requireModify`，也没有 `assign()`**（见 §3）。

---

## 3. P1（候选 P0）：管理员导入路径绕过资源级授权/归属

### 3.1 静态调用链

```text
ImportExportController.initialize/onShow
  → 仅 ADMIN 允许管理（ImportExportController:121）
  → ImportExportViewModel.refreshPreview(mapping)
    → ImportService.preview(file, mapping, headerRow)            (ImportService:122)
      → indexAccounts() = accounts.findAll()                     (ImportService:646)
      → indexAccountsByName(...) 只过滤“可选/启用”，不过滤可见性 (ImportService:652)
      → parseRow(...) 从文件“账户”列解析 accountId
  → ImportExportViewModel.execute(actor, profileId)              (ImportExportViewModel:322)
    → PrivilegedOperationsService.executeImport(actor, ...)      (PrivilegedOperationsService:64)
      → 仅 requireActiveSession + requireAdmin + requireRecentVerification
    → ImportService.execute(actor, preview, profileId)            (ImportService:421)
      → TransactionService.importRows(rows, batchId)              (TransactionService:157)
        → TxnRepository.insert(txn) + applyEffects(...)           (TxnRepository:76)
        → 没有 AccessControlService.assign()
```

### 3.2 后果一：导入账单缺少 `resource_access`

生产交易查询：

- `FamilyFinanceService.transactions()` → `AuthorizedFinanceQueryService.searchTransactions()` → `AuthorizedTxnRepository.search()`；
- `AuthorizedTxnRepository.ACCESS` 要求 `EXISTS (SELECT 1 FROM resource_access ...)`。

导入写入只做 `txn` 插入 + 余额效应，没有 `resource_access` 插入。因此：

- 导入账单不会出现在生产账单列表；
- 不会进入报表 totals/category/daily/member；
- 不会进入授权导出；
- 不会进入智能分析；
- 不会出现在“最近账单”/Dashboard。

导入批次、余额、审计仍会变化。用户会看到“导入成功”，但账单在授权 UI 中消失。这是**功能与数据一致性缺陷**。

### 3.3 后果二：文件账户列可落到不可见账户

- 导入向导的“默认账户”下拉走 `ImportExportViewModel.selectableAccounts()` → `FamilyFinanceService.accounts(actor, true)`，是授权的。
- 但 `ImportService.preview()` 的账户解析使用 `accounts.findAll()`，文件里若含“账户”列并写出他人 PRIVATE 账户名，就会解析到该账户 id。
- `ImportService.execute()` 不检查 actor 对该账户的 `requireView`，`TransactionService.importRows()` 也不检查；写入会成功（数据库 `txn.account_id` 外键只要求存在）。
- 结果是管理员可改变他人 PRIVATE 账户余额，而该交易对账户所有者可能不可见（若 `resource_access` 也缺失），形成“余额变了但找不到账”的隐私/完整性问题。

### 3.4 为什么现有测试没有发现

| 测试 | 现有断言 | 缺口 |
| --- | --- | --- |
| `ImportExportServiceTest` | `txns.search(...)`（无过滤 `TxnRepository`） | 未断言 `FamilyFinanceService.transactions()` 可见性 |
| `ImportWizardE2eTest` | `services.txns().count()/search()`（无过滤） | 未断言 `resource_access`/授权导出 |
| `ImportExportUiTest` | 视图模型 + 无过滤 txns | 未覆盖管理员/成员/访客资源范围 |
| `FamilyFinanceAuthorizationTest` | totals/export/预算/固定账单 | 没有导入用例 |
| `PrivilegedGuardNegativeTest` | `executeImport` 的 ADMIN/二次验证守卫 | 不检查被导入账户的资源权限 |

**代码路径 + 测试缺口是确定的；运行时复现尚未执行**（本轮只读）。因此本文把它定为“P1 候选”，而不是宣称已经在真实数据上造成泄露。

### 3.5 建议定性

- 如果产品规则是“管理员也不得触碰他人 PRIVATE”，这是 **P0**：管理员可通过导入改变他人私人账户余额，且导入交易不可见。
- 如果产品只承诺“普通成员/访客不能越权”，这是 **P1**：需要 ADMIN + 二次验证 + 文件账户名，但仍违反“最小权限/可解释数据”原则。
- 无论定级，**第五阶段报表开始前必须先做隔离复现**，并由用户决定是否作为独立热修复（不纳入报表功能）。

### 3.6 修复方向（仅规划，不实施）

1. `ImportService.preview()` 接收 `AccessContext` 或授权账户列表；文件账户列只能解析到 actor 可见且可记账的账户。
2. 导入写入为每条交易建立 `resource_access`：
   - owner：actor 或文件指定成员，需明确产品规则；
   - visibility：按账户/用户请求/默认 PRIVATE；不能默认 FAMILY；
   - 与 `FamilyFinanceService.createTransaction()` 的 `transactionVisibility()` 规则一致。
3. `ImportService.execute()` 在服务层对每个目标账户做 `requireView`/可写检查；不能只靠 UI 默认账户。
4. 增加测试：管理员/成员/访客 × 家庭/个人公开/私人账户 × 文件账户列/默认账户 × 导入后 `FamilyFinanceService.transactions()`/报表/导出可见性。
5. 迁移兼容：已有历史导入批次若缺少 `resource_access`，需要一次性回填/审计；这需要单独迁移方案，不能静默补。

---

## 4. 遗留旁路清单

### 4.1 仍公开的无 actor 服务/仓储

| 入口 | 调用链 | 生产 UI 是否使用 | 风险 |
| --- | --- | --- | --- |
| `AppServices.reportService()` | `ReportService` → `StatsQueries`/`TxnRepository`/`AccountRepository` | 否 | 新代码若调用会绕过授权；测试仍用 |
| `AppServices.dashboardService()` | `DashboardService` → `ReportService`/`TxnRepository` | 否 | 同上 |
| `AppServices.txns()` | `TxnRepository` 全量 | 仅测试/诊断；生产 UI 经服务 | 潜在 |
| `AppServices.accounts()` | `AccountRepository` 全量 | 测试/旧 VM | 潜在 |
| `AppServices.transactionService()` | 业务服务（部分方法无 actor） | 生产 UI 以参数传入授权 VM；旧构造器测试 | 潜在 |
| `AppServices.accountService()` | 账户服务（部分方法无 actor） | 同上 | 潜在 |
| `StatsQueries` 直接构造 | 无 actor 聚合 | 测试 | 潜在 |

**生产 UI 事实核对：**

- `ReportsController:111` 用 `familyFinanceService`；`exportMonth` 用 `authorizedExportService` + `securitySession.requireCurrent()`（点击时）。
- `DashboardController:125` 用 `familyFinanceService` 构造 authorized `DashboardViewModel`。
- `TxnListController:89-91` 用 authorized 构造器（传 `familyFinanceService`/`securitySession`）。
- `TxnEditController:73-76` 用 authorized 构造器。
- `AccountsController:94-99` 传 legacy + authorized；VM 在 `familyFinance != null` 时走授权分支。
- `BudgetViewModel` 在 `familyFinance != null` 时走授权分支。
- `ImportExportController` 的导入是例外（§3）；导出走授权。

**结论：** 没有普通成员/访客可直接利用的当前生产查询旁路；但遗留 API 是“未来代码误用”的高风险面。第五阶段应把旧报表服务标记为 deprecated/测试专用，或加架构测试阻止 UI/新服务调用。

### 4.2 `AccountsController` 的旧注释

- 类注释说“本月变化来自 `ReportService.accountStats`”，但 `loadMonthStats()` 已清空；生产没有调用旧报表。
- 这是文档/注释滞后，不是当前泄露；但它会诱导后续开发者把旧服务接回来。第五阶段应同步删除/改写。

### 4.3 账户页/详情的隐私取舍

- 生产 `AccountDetailViewModel` authorized 分支只显示“当前可见余额”，不显示六项构成；`AccountsController` 不显示本月变化。
- 这避免了通过账户余额变化反推他人私人交易，但产品手册仍承诺六项/本月变化。第五阶段必须先定义：
  - 仅显示可见流水的账户报表（需明确“不可见流水导致不可对账”）；
  - 或只显示余额/不让对账；
  - 不能把旧 `accountStats` 直接接回。

---

## 5. 报表/导出的权限测试矩阵（现状与缺口）

### 5.1 已有覆盖

| 测试 | 覆盖 |
| --- | --- |
| `FamilyFinanceAuthorizationTest` | 管理员看不到成员私人账户/预算/目标；成员 totals/export 可见自己的；管理员 totals/export 排除私人；共享账户可见；私人预算不可覆盖；固定账单归属；访客不可写/成员不可管身份 |
| `ExportActorBindingTest` | 管理员/成员/访客 CSV/XLSX 范围；切换吊销后旧 actor 拒绝；不自动借用新身份；同身份其他会话；导出无审计/无数据副作用 |
| `SessionRaceSecurityTest` | 切换/吊销/失败阶梯；10 个特权操作；导入撤销 actor |
| `PrivilegedGuardNegativeTest` | 10 个特权操作 × S2–S9 守卫矩阵 |
| `CategoryAuthorizationTest` | 分类读/写/访客/角色切换 |
| `IntelligenceAuthorizationTest` | 智能分析授权、撤权、退出、过期、样本上限 |
| `Phase4CAuthorizationTest` | 智能 C 的授权/家族/个人范围 |
| `Phase4EIntelligenceUiTest` | UI 身份切换/退出/撤权/竞态不残留金额 |

### 5.2 缺口

1. **报表分类/日/成员聚合**没有管理员/成员/访客矩阵；只有 totals/export 部分。
2. **`ReportViewModel` 表格**没有“管理员看到成员私人行/金额”负向测试。
3. **报表页“导出本月”**没有独立权限测试（导出服务有，但报表页 actor 捕获没有专项）。
4. **账户报表**没有授权资金流测试（因为功能未实现）。
5. **导入资源归属/可见性**没有测试（§3）。
6. **打印/PDF/图片**没有权限测试。
7. **汇总反推**没有测试：即使明细被过滤，合计/期初/余额变化仍可能泄露私人金额；需要专门设计。
8. **旧 `ReportService`/`DashboardService`** 没有“不得被生产 UI 调用”的架构测试（目前靠人工核对）。

### 5.3 第五阶段必须新增的矩阵

至少覆盖：

| 维度 | 取值 |
| --- | --- |
| 角色 | ADMIN / MEMBER / GUEST |
| 资源可见性 | FAMILY / PERSONAL_SHARED / PRIVATE（他人） / PRIVATE（本人） |
| 授权 | 无 / 有未过期 / 已撤销 / 已过期 |
| 报表 | 月度/分类/成员/账户/年度/预算/交叉 |
| 输出 | 页面 / CSV / XLSX / 打印 / PDF / 图片 |
| 操作 | 查看 / 下钻 / 导出 / 打印 / 导入后查看 |
| 竞态 | 切换/退出/撤权/数据修改后的旧结果 |

验收：未授权值不得出现在任何输出；汇总不得通过差额反推；旧 actor 的异步任务不得写入新报表。

---

## 6. 风险矩阵

| 编号 | 问题 | 等级 | 当前可达性 | 建议 |
| --- | --- | --- | --- | --- |
| D-01 | 导入无 `resource_access`/账户可见性 | **P1 候选 P0** | ADMIN + 二次验证 + 文件账户名 | 先隔离复现；单独修复授权；补迁移/回填决策 |
| D-02 | 报表账户页只有余额，无法对账 | P1（能力） | 所有用户 | 设计授权账户流；不得复用旧 `accountStats` |
| D-03 | 报表聚合授权测试不完整 | P1（质量门禁） | 非直接泄露 | 补矩阵/parity；发布前阻断 |
| D-04 | 旧报表服务公开、无 actor | P2（潜在） | 新代码/测试 | 标记 deprecated/测试专用；加架构测试 |
| D-05 | 成员合计是可见子集但 UI 无说明 | P2（语义） | 管理员/授权用户 | 报表头声明“仅当前身份可见”；不要暗示家庭全量 |
| D-06 | 账户余额/私人流水反推风险 | P2（已用安全降级控制） | 共享账户场景 | 保持只显示可见余额；明确不可对账；不要恢复旧六项 |
| D-07 | 导入测试使用无过滤仓储 | P2（测试） | 测试 | 改用授权门面断言 |
| D-08 | 旧文档承诺六项/本月变化 | P3（文档） | 用户 | 同步 UI/手册 |

> D-01 的等级取决于产品对“管理员是否绝对不可触碰 PRIVATE”的定义；本文不替用户做该产品决策。

---

## 7. 第五阶段权限门禁

在 P5-1 编码前必须满足：

1. D-01 已定性（P0/P1）、复现、修复方案获批；若暂不修复，必须由用户明确接受并写入残余风险。
2. 报表读模型只允许 `FamilyFinanceService`/`Authorized*` 路径；旧 `ReportService/DashboardService/StatsQueries` 不允许被新 UI/服务引用。
3. 报表/导出/打印的 actor 必须在用户动作时捕获，并显式传到服务层；后台任务不得重新读取当前会话。
4. 报表元数据必须声明“当前身份可见数据/数据截止/统计口径/生成时间”。
5. 账户报表必须先定义隐私语义，再实现；禁止用“当前余额 − 可见流水”在 UI/VM 反推期初。
6. 所有汇总/图表/导出/打印共用同一授权查询结果，禁止 UI 自行加减。
7. 导入 P1 修复后，必须验证导入账单在正确 actor 的报表/导出中可见、在他人报表中不可见。

---

## 8. 边界声明

- 本轮没有修改权限代码、SQL、Schema、测试或数据；没有读取真实账本/备份内容。
- D-01 为静态链路结论，未做运行时复现；不得在报告中写成“已经确认发生数据泄露”。
- 旧服务/旧测试的引用不等于生产漏洞；本文已区分“生产 UI 当前可达”与“潜在旁路”。
- 没有任何“扫描通过/安全认证通过”的声明；既有 Mimosa 结果仍为 partial/inconclusive。
