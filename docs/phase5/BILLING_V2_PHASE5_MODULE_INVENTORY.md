# Billing V2.0 第五阶段模块清单

> 任务：`PHASE5-PLANNING-00`（只读）
> 基线：`488713a`；日期：2026-11-01
> 用途：给第五阶段做范围、依赖、复用与缺口判断，不替代需求文档。
> 约束：本轮未修改任何产品文件；本文件只记录事实与审计结论。

---

## 1. 代码与数据规模

| 项 | 实测 |
| --- | --- |
| 生产 Java | 263 文件 / 41,695 行 |
| 测试 Java | 110 文件 / 30,823 行 |
| FXML | 17 |
| CSS | `base.css`、`theme-light.css`、`theme-dark.css` |
| 文档 | 95 个 Markdown |
| 数据库 | V1 13 表 / 29 索引 / 8 触发器 / 2 视图；V2 7 表 / 5 索引；合计 20 表 / 34 索引 / 8 触发器 / 2 视图 |
| 测试 | 93 套件 / 922 项 / 0 失败 / 0 错误 / 2 跳过 |

测试包分布（按 Surefire 用例数）：

| 包 | 用例 | 说明 |
| --- | ---: | --- |
| `ui` | 227 | 页面/布局/主题/交互/控件 |
| `service` | 144 | 交易、账户、预算、固定账单、导入导出、统计 |
| `intelligence` | 126 | 八类引擎、授权、性能、总结/健康 |
| `security` | 104 | 家庭权限、导出 actor、会话竞态、特权守卫 |
| `domain` | 65 | 金额、日期、余额效应、分类/预算模型 |
| `repository` | 65 | 仓储、约束、统计、SQL 性能 |
| `backup` | 63 | 备份、恢复、路径边界、F-4 迁移 |
| `db` | 58 | 连接、迁移、事务、完整性、种子 |
| `app` | 31 | 路径、配置、版本、单实例、启动 |
| `importer` | 15 | CSV/Excel 解析 |
| `recurring` | 10 | 访客固定账单权限 |
| `arch` | 9 | 分层/离线/金额/统计口径架构约束 |
| `support` | 5 | 崩溃/启动辅助 |

2 项跳过：`BackupPathMigrationReconciliationTest.t12InternalSymbolicLinkWithMatchingShaIsRejected`、`t12ExternalSymbolicLinkWithMatchingShaIsRejected`。不是通过。

---

## 2. 分层清单

| 层 | 关键包/文件 | 职责 | 第五阶段相关性 |
| --- | --- | --- | --- |
| 启动/装配 | `app/AppServices`、`AppPaths`、`Launcher`、`BillingApplication` | 目录、配置、日志、单实例、迁移、服务装配、启动安全检查 | 高：发行/升级/权限依赖 |
| 数据库 | `db/Migrator`、`ConnectionManager`、`TxManager`、`IntegrityChecker`、`SchemaFingerprint` | 迁移、事务、体检、备份前快照 | 高：报表性能/迁移决策 |
| 领域 | `domain/*` | Money、Txn、Account、Budget、DateRange、统计 DTO | 高：报表口径 |
| 仓储 | `repository/*` | SQL 与行映射 | **最高**：报表读模型必须在这里授权 |
| 服务 | `service/*` | 业务规则、事务、审计、权限门面 | 最高 |
| 安全 | `security/*` | 会话、角色、资源访问、隐私授权 | 最高 |
| 智能 | `intelligence/*` | 只读分析引擎与授权数据源 | 中：可作为报表附注，不作主数据源 |
| 备份 | `backup/*` | 备份/恢复/路径安全 | 中：发行/升级 |
| 导入 | `importer/*`、`ImportService` | CSV/Excel 解析、预览、批次 | **高**：发现 P1 候选 |
| UI | `ui/*`、`fxml/*`、`css/*` | 页面、ViewModel、控件、主题 | 最高：专业报表 UI |
| CLI/支持 | `cli/*`、`support` | 演示数据、诊断 | 低 |

---

## 3. 页面与导航清单

### 3.1 导航事实

- `NavItem` 有 15 个枚举项；`NEW_TXN` 被提为顶部“记一笔”主按钮，侧边栏显示其余 14 项。
- 分 3 组：日常、分析、系统。
- **重复入口**：`MEMBER`（家庭成员）与 `FAMILY`（家庭中心）都指向 `/fxml/family_center.fxml`；侧边栏同时显示。`ShellUiTest` 的测试名仍写“12 个模块”，与实际 14 项不一致。
- `members.fxml` 是遗留页面：没有 `NavItem` 指向它，生产 `PageLoader` 不会加载；只有 `ColorContrastTest` 还引用它。第五阶段可评估删除/归档。

### 3.2 页面表

| 导航/页面 | FXML | Controller | ViewModel | 主要服务 | 测试 | 状态/缺口 |
| --- | --- | --- | --- | --- | --- | --- |
| 总览 | `dashboard.fxml` | `DashboardController` | `DashboardViewModel` | `FamilyFinanceService`、`IntelligenceService` | `LayoutGeometryTest`、`Phase4EIntelligenceUiTest`、`FxmlLoadTest` | 已可用；首页洞察有后台/竞态门禁；KPI 旧构造器仍被测试使用 |
| 记一笔（顶部） | `txn_edit.fxml` | `TxnEditController` | `TxnEditViewModel` | `FamilyFinanceService`、`TransactionService` | `TxnUiViewModelTest`、`TxnEditInteractionTest` | 已可用；生产走授权 actor |
| 账单 | `txn_list.fxml` | `TxnListController` | `TxnListViewModel` | `FamilyFinanceService`、`AuthorizedTxnRepository` | `TxnListInteractionTest`、`TxnUiViewModelTest` | 已可用；默认正常账单，支持作废/批量；生产走授权构造器 |
| 账户 | `accounts.fxml` | `AccountsController` | `AccountListViewModel`、`AccountDetailViewModel`、`BalanceAdjustViewModel` | `FamilyFinanceService` | `AccountsPageTest`、`ViewModelTest` | 已可用；**本月变化加载为空**；详情仅“当前可见余额” |
| 分类 | `categories.fxml` | `CategoriesController` | 分类相关 VM | `CategoryService` | `CategoryPageRoleGatingTest`、`CategoryAuthorizationTest` | 已可用；写权限/访客禁用 |
| 家庭成员 | `family_center.fxml` | `FamilyCenterController` | FamilyCenter VM | `FamilyCollaborationService`、`FamilyFinanceService` | `FamilyCollaborationUiTest`、`FxmlLoadTest` | 与“家庭中心”重复；功能可用 |
| 家庭中心 | `family_center.fxml` | 同上 | 同上 | 同上 | 同上 | 同上；建议合并入口 |
| 财务分析 | `reports.fxml` | `ReportsController` | `ReportViewModel` | `FamilyFinanceService`、`CategoryService` | `DashboardAndReportUiTest`、`FxmlLoadTest` | **部分**；五页签可渲染，账户列为占位；无比较/范围/打印 |
| 预算 | `budgets.fxml` | `BudgetsController` | `BudgetViewModel` | `FamilyFinanceService`、`BudgetService` | `BudgetAndRecurringUiTest`、`FxmlLoadTest` | 当前周期执行/分级/剩余可用；无报表级偏差/历史 |
| 固定账单 | `recurring.fxml` | `RecurringController` | `RecurringViewModel`、`PendingViewModel` | `FamilyFinanceService`、`RecurringService` | `BudgetAndRecurringUiTest`、`GuestRecurringAccessTest` | 规则/待确认/访客只读可用 |
| 智能财务中心 | `intelligence.fxml` | `IntelligenceCenterController` | 控制器内组装 | `IntelligenceService` | `Phase4EIntelligenceUiTest`（28 项） | 5 标签、8 引擎、只读；目标完成不足/漏记/账户风险缺失 |
| 数据导入 | `import.fxml` | `ImportExportController` | `ImportExportViewModel` | `ImportService`、`PrivilegedOperationsService`、`AuthorizedExportService` | `ImportExportUiTest`、`ImportWizardE2eTest`、`ImportExportServiceTest` | 导入向导可用；**P1 权限/可见性候选**；仅 ADMIN |
| 个人中心 | `profile.fxml` | `ProfileController` | — | `SecuritySession`、`FamilyCollaborationService` | `FxmlLoadTest`、`Profile` 相关 | 凭据/切换/退出 |
| 数据安全 | `security.fxml` | `DataSafetyController` | `DataSafetyViewModel` | `PrivilegedOperationsService`、`BackupService`、`RestoreService` | `Backup*`、`DataSafety` 相关 | 备份/恢复/体检/清理；高危操作二次验证 |
| 设置 | `settings.fxml` | `SettingsController` | — | `SettingService` | `SettingsAndThemeTest`、`ErrorCodesAndSettingsTest` | 主题/字号/备份策略/审计 |
| 登录 | `login.fxml` | `LoginController` | — | `AuthenticationService`、`SecuritySession` | `AppLaunchTest`、`FxmlLoadTest` | 独立登录面 |
| 旧成员页 | `members.fxml` | `MembersController` | — | 旧成员服务 | 仅 `ColorContrastTest` 引用 | 无导航入口；遗留页面 |

### 3.3 页面复杂度

| 类 | 行数 |
| --- | ---: |
| `IntelligenceCenterController` | 1,194 |
| `DashboardController` | 790 |
| `ShellController` | 592 |
| `TxnListController` | 554 |
| `FamilyCenterController` | 429 |
| `TxnEditController` | 427 |
| `RecurringController` | 426 |
| `AccountsController` | 415 |
| `DataSafetyController` | 410 |
| `ReportsController` | 389 |
| `SettingsController` | 335 |
| `BudgetViewModel` | 约 300 |
| `ReportViewModel` | 261 |

报表页面本身不是最大控制器，但它的数据组装全部堆在 `ReportViewModel.refresh()` 中；第五阶段应把“查询/组装/格式化”拆开，而不是让 Controller 继续变大。

---

## 4. 服务清单

### 4.1 报表相关

| 服务 | 关键方法 | 授权 | 现状/限制 |
| --- | --- | --- | --- |
| `FamilyFinanceService` | `totals`、`categoryTotals`、`dailyTotals`、`memberTotals`、`accounts`、`visibleAssets`、`budgets`、`budgetUsages`、`transactions` | 是，`AccessContext` 参数 + `requireActiveSession` | 生产报表主门面；**没有账户资金流聚合** |
| `AuthorizedFinanceQueryService` | `searchTransactions`、`countTransactions`、`exportTransactions`、`analysisTransactions`、`transactionDetail` | 是 | 生产账单/导出/智能查询门面 |
| `AuthorizedExportService` | `exportCsv`、`exportXlsx` | 是 | 先授权取行，再调用只写文件的 `ExportService` |
| `CategoryService` | 分类树/路径/解析 | 部分（写操作带 `SecuritySession`/actor） | 报表用 `pathOf`；分类是家庭成员共享元数据 |
| `MemberService` | 成员读取/管理 | 管理员操作受限 | 报表用 `memberTotals`/名称 |

### 4.2 业务服务

| 服务 | 关键能力 | 说明 |
| --- | --- | --- |
| `TransactionService` | 创建/修改/作废/撤销作废/批量作废/余额调整/导入行 | 生产写路径由 `FamilyFinanceService` 包裹并分配 `resource_access`；`importRows` 不分配 |
| `AccountService` | 账户 CRUD、余额构成、总资产 | 生产读写经 `FamilyFinanceService`；旧无参路径仍在 |
| `BudgetService` | 预算 CRUD、执行、阈值、复制 | 生产经 `FamilyFinanceService.budgetUsages` |
| `RecurringService` | 规则、到期、确认、跳过、过期 | 生产经 `FamilyFinanceService` |
| `CategoryService` | 分类树、停用、系统分类保护 | 生产 UI 直接用于路径/选项 |
| `MemberService` | 成员、默认成员、停用 | 家庭协作/管理 |
| `FamilyCollaborationService` | 身份/角色/授权/切换 | 管理员操作 |
| `ImportService` | 预览、单事务导入、批次撤销、档案 | **无资源级授权**；见权限审计 |
| `ExportService` | CSV/XLSX 写文件 | 只写文件；授权由门面完成 |
| `ReportService` | 旧报表聚合 + 名称补全 | **无 actor**；生产 UI 不使用；测试使用 |
| `DashboardService` | 旧总览快照 | **无 actor**；生产 UI 不使用；测试使用 |
| `BackupService`/`RestoreService` | 备份/恢复/清理/校验 | 生产经 `PrivilegedOperationsService`；F-4 启动路径修复 |
| `IntelligenceService` | 风险/预测/建议/总结/健康 | 授权、只读、可重读；无写库 |

### 4.3 仓储清单

| 仓储 | 授权谓词 | 用途 | 风险/备注 |
| --- | --- | --- | --- |
| `AuthorizedTxnRepository` | `ACCESS`：`resource_access` + owner/visibility/grant | 交易查询/导出/智能 | 正确边界；报表聚合不在此 |
| `AuthorizedFamilyFinanceRepository` | `visible()`：同样语义，按资源类型 | 账户/预算/交易聚合/储蓄目标 | 报表主 SQL；**无账户流** |
| `TxnRepository` | 无 | 列表/统计/导入/旧报表 | 遗留全量；测试大量使用 |
| `StatsQueries` | 无 | 旧报表聚合 | 与授权仓储重复 SQL |
| `AccountRepository` | 无 | 账户读写/余额构成 | 遗留全量；生产读取经授权服务 |
| `CategoryRepository` | 无 | 分类元数据 | 共享元数据，风险较低 |
| `BudgetRepository` | 无 | 预算 CRUD | 生产读取经授权服务 |
| `RecurringRuleRepository`/`RecurringOccurrenceRepository` | 无 | 固定账单 | 生产经授权服务 |
| `ImportBatchRepository`/`ImportProfileRepository` | 无 | 导入批次/档案 | 管理员管理；档案可能含默认账户 ID |
| `BackupRecordRepository` | 无 | 备份记录 | 特权操作；F-4 路径条件更新 |
| `FamilySecurityRepository` | 自身是授权数据源 | 身份/资源/授权 | 安全核心 |
| `AuditLogRepository` | 无 | 审计查询 | 管理员审计页 |

---

## 5. 报表领域模型

| 类型 | 字段/用途 | 现状 |
| --- | --- | --- |
| `PeriodTotals` | 收入/支出/净额/笔数 | 月度/年度 totals |
| `CategoryStat` | 分类 id、路径、金额、笔数、占比 | 分类表/饼图 |
| `MemberStat` | 成员 id、名称、收入/支出/占比 | 旧报表；生产用 `MemberAggregateRow` |
| `AccountStat` | 账户、期初/收入/支出/转入/转出/调整/期末 | 旧报表；生产账户页未用 |
| `TrendPoint` | 标签、收入/支出/净额 | 日/月趋势 |
| `BudgetUsage` | 预算 + 已用 + 分级 + 剩余 | 预算页 |
| `AuthorizedFamilyFinanceRepository.AggregateRow` | key/金额/计数 | 生产分类/日聚合 |
| `MemberAggregateRow` | 成员/收入/支出/笔数 | 生产成员聚合 |
| `AnalysisResult<T>` | 状态/证据/置信度/反馈 | 智能中心 |
| `MonthlySummary` | 实际/环比/分类/预算/固定/提醒/预测 | summary-v1 |
| `HealthReport` | 7 项指标 + 解释 | health-v1 |

**缺口：** 没有“报表请求/报表结果/报表元数据”统一模型；没有比较期、交叉表、预算偏差、报表导出配置。第五阶段应新增规划级模型，而不是继续在 ViewModel 里拼字符串。

---

## 6. 智能模块映射

用户提出的十项能力与现有实现：

| 能力 | 现状 | 证据/说明 |
| --- | --- | --- |
| 消费异常 | 已实现 | `AnomalyDetectionEngine`，`anomaly-v1`，稳健统计 |
| 漏记账提醒 | **未实现** | 没有独立检测器；月度总结只有异常/重复 reminder |
| 重复扣款检测 | 已实现 | `DuplicateDetectionEngine`，`duplicate-v1` |
| 固定支出识别 | 已实现 | `RecurringExpenseDetectionEngine`，`recurring-v1`；只出候选，不自动建规则 |
| 分类建议 | 已实现 | `CategoryRecommendationEngine`，`category-v1`；表单内建议，不自动保存 |
| 预算建议 | 已实现 | `BudgetSuggestionEngine`，`budget-v1`；建议只读，采纳走预算页 |
| 月底预测 | 已实现 | `FinancialForecastEngine`，`forecast-v1`；实际与预测分区 |
| 财务健康报告 | 已实现（7 项） | `HealthIndicatorEngine`，`health-v1`；不合成总分 |
| 目标完成情况 | **部分/数据不足** | Dashboard 有储蓄目标进度；`HealthIndicatorEngine.goalCompletion()` 明确“数据源 v1 未接入” |
| 账户风险提醒 | **未实现** | 无账户维度风险引擎；账户页只有余额/构成 |

八类分析类型在 `AnalysisType` 中已集齐；`AnalysisType` 的“Only first three implemented”注释已过时。智能结果**不应**作为专业报表的金额来源：报表必须是确定性 SQL + 统一口径；智能只做解释/提示。

---

## 7. 导入/导出/备份模块

### 7.1 导入

- 支持 `.xlsx`、`.xls`、`.csv`；CSV 64 MB 上限，编码自动识别 BOM/UTF-8/GBK。
- 五步向导：选文件 → 列映射 → 预览 → 二次验证/确认 → 后台写入。
- 单事务写入、批次记录、整批撤销（作废而非删除）、预快照、审计一条。
- 关键缺口：`ImportService.preview()` 与 `importRows()` 没有资源级授权/归属；见 D 文档 P1。

### 7.2 导出

- CSV：UTF-8 BOM、CRLF、引号转义、时间戳命名、不覆盖、20,000 行上限。
- XLSX：SXSSF 流式单 sheet，文本单元格；20,000 行上限；不覆盖。
- 授权：生产 UI 使用 `AuthorizedExportService`，点击时捕获 actor；F-3 测试 10 项。
- 缺口：只有账单明细；无报表汇总、无多 sheet、无数字格式/冻结/列宽、无 PDF/图片/打印。

### 7.3 备份/恢复

- 手动/每日自动/PRE_MIGRATION/PRE_RESTORE 快照；SHA-256 校验；路径边界；恢复失败回滚；F-4 启动路径迁移修复。
- 高危操作由 `PrivilegedOperationsService` 要求 ADMIN + 5 分钟内二次验证。
- 缺口（第五阶段交付相关）：无安装器/自动更新/签名；备份路径迁移首次启动 SHA 可能变慢（F-4 残余）。

---

## 8. 测试模块清单

### 8.1 测试强度

- 93 套件 / 922 项；0 失败/错误；2 跳过。
- 强项：
  - 金额/余额：`MoneyTest`、`LedgerEffectsTest`、`LedgerViewEquivalenceTest`、`ConsistencyFuzzTest`。
  - 权限：`FamilyFinanceAuthorizationTest`、`CategoryAuthorizationTest`、`ExportActorBindingTest`、`SessionRaceSecurityTest`、`PrivilegedGuardNegativeTest`、`RoleChangeSessionSecurityTest`。
  - 备份/路径：`BackupRestoreTest`、`PathBoundarySecurityTest`、`BackupPathMigrationReconciliationTest`（24 项，2 跳过）。
  - 智能：`IntelligenceAuthorizationTest`、`Phase4CAuthorizationTest`、`Phase4DSummaryHealthTest`、`Phase4EIntelligenceUiTest`、`Phase4F*`。
  - UI/主题：`LayoutGeometryTest`、`DesignSystemTest`、`ColorContrastTest`、`FxmlLoadTest`、`AllButtonsSmokeTest`。
- 薄弱/空白：
  - 报表专项性能（10 万笔）无测试。
  - 报表分类/日/成员聚合的授权矩阵不完整。
  - 生产授权 Dashboard KPI 与报表的等价性测试不完整（`DashboardAndReportUiTest` 多数用旧 `DashboardService`）。
  - 导入 `resource_access`/授权可见性无测试。
  - 打印/PDF/报表模板无测试。
  - 无 CI；无自动签名/安装包测试。

### 8.2 关键测试类

| 测试类 | 用例 | 覆盖 |
| --- | ---: | --- |
| `TransactionServiceTest` | 30 | 记账、校验、作废、余额、审计 |
| `Phase4EIntelligenceUiTest` | 28 | 智能五页、竞态、授权、布局 |
| `TxnRepositoryTest` | 28 | 仓储/筛选/统计 |
| `BackupPathMigrationReconciliationTest` | 24 | F-4（2 skipped） |
| `ImportExportServiceTest` | 23 | 导入导出、批次、失败回滚 |
| `CategoryAuthorizationTest` | 23 | 分类写权限 |
| `DbConstraintsTest` | 23 | 数据库约束 |
| `TxnUiViewModelTest` | 22 | 账单 UI/表单 |
| `Phase4DSummaryHealthTest` | 22 | 总结/健康 |
| `StatsReportTest` | 13 | 旧报表口径（legacy 路径） |
| `DashboardAndReportUiTest` | 8 | Dashboard/报表 UI；多数 legacy 构造器 |

---

## 9. 模块状态矩阵

| 模块 | 功能状态 | 第五阶段动作 |
| --- | --- | --- |
| 记账/账户/分类/预算/固定账单 | 可用 | 保留；补报表读模型，不重写业务 |
| 账单列表/详情/导出 | 可用 | 保留；补报表级导出 |
| 财务分析（五页签） | 部分 | 重构为专业报表中心；保留可复用组件 |
| 智能中心 | 可用（8 引擎） | 保留为分析附注；不纳入核心报表口径 |
| 导入 | 可用但 P1 候选 | **先定性/修复，再谈报表** |
| 备份/恢复 | 可用 | 保留；发行收尾 |
| 家庭权限 | 强 | 保留；报表必须复用 |
| 发行/文档 | 有事实、文档滞后 | 发布前统一 |
| 旧成员页/旧报表服务 | 遗留 | 隔离/归档，禁止新代码依赖 |

---

## 10. 结论

第五阶段不是“给现有报表加几张图”，而是三件事同时发生：

1. **补授权报表读模型**（尤其账户资金流、交叉、比较期、预算偏差）；
2. **把报表从 ViewModel 字符串组装升级为可测试的报表契约/渲染/导出管线**；
3. **清理发行与文档债务，并先处理导入 P1 候选**。

现有服务、权限、UI 组件和测试基础足以支撑，但必须明确“旧 `ReportService`/`DashboardService` 不是第五阶段基础”。
