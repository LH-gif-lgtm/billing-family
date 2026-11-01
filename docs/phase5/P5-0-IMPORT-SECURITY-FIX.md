# P5-0 导入安全修复报告

> 阶段：P5-0（安全修复与工程准备）
> 分支：`phase5-professional-reports`
> 日期：2026-11-01
> 基线：`phase4-local-intelligence` / `488713a` / `billing-phase4-final`
> 结论：**新导入路径已完成 actor 过滤、写入前可见性复核、交易资源归属和授权查询回归；历史孤立导入记录未自动回填，列为残余。**

---

## 1. 原始问题

审计发现：

```text
ImportService.preview()
  → indexAccounts() = AccountRepository.findAll()       // 全量账户
  → 文件“账户”列可解析到他人 PRIVATE 账户

ImportService.execute()
  → PrivilegedOperationsService（仅 ADMIN + 近期二次验证）
  → TransactionService.importRows()
    → TxnRepository.insert() + 余额效应
    → 没有 AccessControlService.assign()
```

由此可能产生：

1. 导入账单没有 `resource_access`，在生产授权列表/报表/导出/智能分析中不可见；
2. 管理员通过文件账户列把账单写入他人 PRIVATE 账户；
3. 余额发生变化，但授权查询找不到对应交易；
4. 导入撤销/审计与资源归属不一致。

---

## 2. 隔离复现

新增 `src/test/java/com/billing/security/ImportAuthorizationTest.java`，使用独立 `@TempDir` + `TempDb`，构造：

- 管理员 A；
- 普通成员 B；
- B 的 PRIVATE 账户；
- 管理员家庭公开账户；
- 管理员自己的 PRIVATE 账户。

### 2.1 修复前红灯结果

首次执行（actor-aware preview 仍委托旧全量路径）：

```text
Tests run: 4, Failures: 1, Errors: 2, Skipped: 0
- 管理员文件解析到成员 PRIVATE 账户（expected cash id, was private id）
- 家庭账户导入后授权查询为空（IndexOutOfBounds）
- 管理员私人账户导入后授权查询为空（IndexOutOfBounds）
- 普通成员调用特权导入被拒绝（该用例通过）
```

这证明了两件事：

- 预览确实把不可见账户解析为可用账户；
- 导入交易确实没有进入授权查询。

### 2.2 修复后结果

```text
ImportAuthorizationTest: 4 tests / 0 failures / 0 errors / 0 skipped
```

用例：

1. 管理员文件指向成员 PRIVATE 账户 → 回退默认账户、明确警告、成员账户余额不变、导入账单出现在管理员授权查询；
2. 家庭公开账户导入 → `resource_access.visibility=FAMILY`，其他家庭成员可见；
3. 管理员自己的 PRIVATE 账户导入 → `PRIVATE`、owner=管理员，普通成员不可见；
4. 普通成员调用 `PrivilegedOperationsService.executeImport` → `AccessDeniedException`。

---

## 3. 根因

| 层 | 根因 |
| --- | --- |
| 预览 | 使用无 actor 的 `AccountRepository.findAll()`，账户名解析绕过资源可见性 |
| 执行 | `PrivilegedOperationsService` 只校验 ADMIN/二次验证，未校验目标账户资源权限 |
| 写入 | `TransactionService.importRows()` 只做业务校验与余额效应，不建立 `resource_access` |
| 测试 | 导入测试使用无过滤 `TxnRepository.search()`，没有通过授权查询验证可见性；`FamilyFinanceAuthorizationTest` 没有导入用例 |

---

## 4. 修复内容

### 4.1 `ImportService.preview` 改为 actor 感知

```java
public ImportPreview preview(AccessContext actor, Path file, ColumnMapping mapping, int headerRow)
```

- 要求 `actor`，并调用 `AuthenticationService.requireAdmin(actor)`；
- 账户索引来自 `FamilyFinanceService.accounts(actor, false)`，只包含当前身份可见账户；
- 文件账户名找不到、已停用或不可见时，沿用既有 BR-906 行为：警告并回退默认账户；警告文案增加“或当前身份无权使用”；
- 默认账户仍经过 `requireUsableAccount` 的启停/可用性校验。

### 4.2 `ImportService.execute` 写入前复核

- 要求 actor，`requireAdmin` + `requireRecentVerification`；
- 在导入事务内、批次插入后逐行 `AccessControlService.requireView(actor, ACCOUNT, row.accountId())`；
- 不可见账户导致整批回滚，并通过既有 `recordFailure` 留下 `FAILED` 批次（保持“失败也留痕”）；
- 校验位置在批次插入之后、账单写入之前：既能留痕，又不会写入任何交易。

### 4.3 导入交易建立资源归属

对 `TransactionService.importRows()` 返回的每个交易 id：

```text
owner = 本次操作的 actor.memberId()
visibility = 账户 access.visibility == FAMILY ? FAMILY : PRIVATE
accessControl.assign(actor, TXN, txnId, owner, visibility)
```

语义：

- 家庭公开账户上的导入账单 → `FAMILY`，家庭成员可见；
- 管理员自己的私人账户 → `PRIVATE`，仅管理员可见；
- `PERSONAL_SHARED` 或其他账户 → `PRIVATE`（与手工记账在非家庭账户上的默认语义一致）；
- 不允许通过文件里的 `member_id` 把资源所有权直接归给其他成员；
- 归属与交易/批次在同一事务内，`assign` 失败则整批回滚。

### 4.4 UI 调用链

- `ImportExportViewModel.refreshPreview` 使用 `session.requireCurrent()`；
- `execute` / `undo` 不再允许 `null` actor；生产路径继续通过 `PrivilegedOperationsService`；
- `ImportExportUiTest`、`ImportWizardE2eTest` 改为完整授权构造器 + 登录夹具；
- 导入导出测试在导出夹具上改用 `FamilyFinanceService.createTransaction`，确保 TXN 有资源归属。

### 4.5 旧服务隔离与统计 parity

- `ArchitectureTest` 新增 `T-Arch-13`：生产 UI 不得调用 `.reportService()`、`.dashboardService()`、`new ReportService/DashboardService/StatsQueries`；
- `ReportService`/`DashboardService`/`StatsQueries` 增加“历史/测试专用”Javadoc；
- `AppServices.reportService()/dashboardService()` 标记 `@Deprecated(forRemoval = true)`；
- `DashboardViewModel` 旧构造器标记 deprecated；
- 新增 `ReportAggregationParityTest`：同一授权可见数据下，旧 `StatsQueries` 与新授权 `FamilyFinanceService` 的 totals/分类/日趋势/成员聚合逐分一致；
- 新增 `BalanceShare` 到 `domain`，避免 UI 为 DTO 依赖旧 `DashboardService`。

---

## 5. 修改文件

生产：

- `app/AppServices.java`（装配顺序、导入依赖、deprecated 旧 getter）
- `service/ImportService.java`（actor 预览、写入复核、TXN 归属）
- `service/ReportService.java` / `service/DashboardService.java` / `repository/StatsQueries.java`（历史/测试标记）
- `domain/BalanceShare.java`（新）
- `ui/viewmodel/DashboardViewModel.java`（授权预算提醒、趋势补零、BalanceShare）
- `ui/viewmodel/ReportViewModel.java`（趋势补零、死代码/过期注释）
- `ui/viewmodel/TrendSeries.java`（新）
- `ui/viewmodel/ImportExportViewModel.java`（actor 预览/执行/撤销）
- `ui/shell/NavItem.java` / `ShellController.java` / `CommandPalette.java`（家庭中心重复入口）
- `ui/account/AccountsController.java`（移除失效“本月变化”与旧注释）
- `README.md`、`docs/使用说明.md`（账户隐私语义）
- `test/ServiceTestBase.java`、导入/UI/架构/报表测试
- 新增 `security/ImportAuthorizationTest.java`、`service/ReportAggregationParityTest.java`

未修改：Schema、Migrator、pom、`dist`、tag、真实账本/备份。

---

## 6. 测试结果

| 范围 | 结果 |
| --- | --- |
| 导入安全/回归 | 4 + 23 + 10 + 2 = 39 / 0 / 0 / 0 |
| P5-0 定向（含 parity/架构/Dashboard/账户/Shell/命令面板/旧统计） | 86 / 0 / 0 / 0 |
| **全量 `mvn -B clean verify`** | **929 / 0 failures / 0 errors / 2 skipped** |
| 跳过 | F-4 T12-A/T12-B 符号链接（Windows 无创建特权，NOT TESTED） |
| 构建 | BUILD SUCCESS |

新增 7 项：导入安全 4、parity 1、架构 1、授权 Dashboard/趋势 1。

---

## 7. 数据影响与残余

### 7.1 新导入

- 预览不会解析不可见账户；
- 写入前逐行复核；
- 新交易有 `resource_access`；
- 授权列表/报表/导出/智能分析可见性正确；
- 家庭/私人可见性符合账户语义。

### 7.2 历史导入记录

**未自动回填。** Schema V2 迁移会给迁移时已存在的 `txn` 生成 `resource_access`，但在 V2 之后、本次修复之前通过导入产生的交易可能缺少 access 行。它们可能：

- 仍不出现在授权 UI/报表；
- 已经影响账户余额。

本轮没有对历史数据做自动修复，原因：

- 真实用户数据不可在本轮触碰；
- 历史导入的 owner/visibility 需要产品规则（不能仅凭文件里的 `member_id` 推断）；
- 自动回填属于数据迁移，必须单独设计、备份、审计和验收。

**建议：** P5-1 增加只读诊断（报告孤立导入记录数/批次）与经用户确认的修复工具；不得静默修改。

### 7.3 其他残余

- T12-A/T12-B 仍 NOT TESTED；
- 版本 2.1.0、dist 测试依赖清理、签名/安装器、文档全量更新在 P5-6；
- 账户报表完整可见资金流在 P5-3；
- Mimosa 全量扫描仍为 partial/inconclusive，本文不声明安全认证通过。

---

## 8. 结论

**P5-0 导入安全修复通过；新导入路径不再绕过账户可见性，也不产生无归属交易。**

历史孤立导入记录是明确的残余，不是本轮已经修复的事实；在第五阶段后续工作中必须提供诊断/确认修复方案，不能以“新导入已修复”掩盖。
