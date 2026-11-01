# Billing V2.0 第五阶段项目状态审计

> 任务：`PHASE5-PLANNING-00`（只读项目状态审计，A–K）
> 审计日期：2026-11-01（Asia/Shanghai）
> 审计基线：`phase4-local-intelligence` / `488713a66df6e619b7a96385ed75ebd6d4eab161`
> 审计方式：读取 Git、源码、SQL、FXML/CSS、测试源码、既有测试报告、发行资产与文档；**未修改任何产品代码、测试、Schema、pom、配置、dist 或 Git 历史**。
> 结论性质：规划审计，不是第五阶段需求批准，也不是新的安全认证。

---

## 1. 结论摘要

### 1.1 第四阶段发行基线

- 工作区干净，HEAD 为 `488713a`；annotated tag `billing-phase4-final` 的对象为 `d294e597…`，peeled commit 为 `488713a`。
- 旧 tag `billing-phase4-complete` 仍指向 `92f4f0d`，未被移动。
- 正式 `dist/Billing` 的 `app/billing.jar` 为 `a10e6148…`，`Billing.exe` 为 `91278cf4…`，与最终候选 JAR 一致。
- 既有最终回归记录为 **93 套件 / 922 项 / 0 失败 / 0 错误 / 2 跳过**；2 项跳过均为 F-4 的 T12-A/T12-B 符号链接测试（Windows 无 `SeCreateSymbolicLinkPrivilege`）。本轮没有重新执行测试。
- 第四阶段“封存标签 + 发行包”事实成立；但**发行元数据与文档仍滞后**（见 §5、第六份文档）。

### 1.2 总体判断

**现有产品可以继续作为第五阶段的技术基线，但不能把现有“财务分析”页直接当作“专业报表”交付。**

原因不是报表页面不存在，而是：

1. 生产报表只覆盖月度收支、分类排行、成员合计、日趋势、12 个月汇总和账户余额列表；**账户报表的期初/收入/支出/转账/调整列是安全降级占位符，只显示期末余额**。
2. 同比、季度、自定义日期范围、成员×分类交叉、账户资金流、预算偏差、年度分类/账户/预算结构、TOP N、报表级导出/打印/PDF、后台执行与取消均未实现或未接入 UI。
3. 报表、导出、智能分析至少存在两套统计实现（旧 `StatsQueries/ReportService` 与新的授权仓储）；生产 UI 已改走授权路径，但旧路径仍公开装配，缺少“同一数据下两套聚合结果必须相等”的自动化门禁。
4. 审计发现一个**管理员导入路径的权限/可见性缺陷候选**：静态链路显示导入账单没有建立 `resource_access`，且预览按全量账户解析；这会使导入账单在授权 UI/报表中不可见，并可能绕过账户可见性写入他人 PRIVATE 账户。该问题尚未在隔离测试中复现，但代码路径明确，必须在第五阶段开始前定性。

### 1.3 风险定级口径

本文使用：

- **P0**：当前可达的未授权数据泄露、数据破坏或核心功能不可用。
- **P1**：明确违反核心产品/权限边界，或专业报表必需能力缺失；通常需要管理员/特定操作，或尚未阻断基本记账。
- **P2**：产品、体验、文档或交付缺口，有替代路径。
- **P3**：低风险优化或一致性改进。

**当前结论：未发现普通成员/访客可直接利用的 P0 生产查询旁路；发现 1 个管理员导入路径的 P1 权限/可见性缺陷候选。** 如果产品定义要求“管理员在任何路径都不得触碰他人 PRIVATE 账户”，该候选应升为 P0。

---

## 2. A：Git、标签、发行包基线

### 2.1 Git 事实

| 项 | 值 |
| --- | --- |
| 分支 | `phase4-local-intelligence` |
| HEAD | `488713a66df6e619b7a96385ed75ebd6d4eab161` |
| 工作区/暂存区 | 干净（0 个变更） |
| 最终标签 | `billing-phase4-final`（annotated） |
| 标签对象 | `d294e597499de67123e7a8beffee42ac9538b20a` |
| 标签目标 | `488713a66df6e619b7a96385ed75ebd6d4eab161` |
| 旧标签 | `billing-phase4-complete` → `92f4f0d` |
| 空白/格式检查 | `git show --check` 无诊断；`git diff --check` 无输出 |

标签提交信息明确记录：最终 HEAD、922 项回归、F-3/F-4 提交、T12 残余、正式 JAR SHA-256。标签本身是当前最可靠的发行事实来源；仓库内没有同等完整的独立“第五阶段前发布说明”文档。

### 2.2 发行包事实

| 文件 | SHA-256 |
| --- | --- |
| `dist/Billing/app/billing.jar` | `a10e614836ff4271b35b1d8e220648135338aec61e7fd7024330bdc51edc8f3b` |
| `dist/Billing/Billing.exe` | `91278cf485faa282b419a3a6664b1fd1a237b4578129c6870ec88ea6ae27c053` |
| `dist/Billing/app/Billing.cfg` | `dc7923206e1fa33488ff1a50087c69df9a7329523a8eae1df5bc7d1a75beab2e` |

- 正式 dist 共 213 个文件：`app/` 41 个（39 个 JAR）、`runtime/` 151 个；另有 data/backup/config/export/logs。
- 旧 dist 保留在 `dist/Billing.pre-final-20261101`；另有 `%TEMP%\Billing-Phase4-PreRelease-Backup\Billing` 的 214/214 文件备份。
- 最终候选 `%TEMP%\Billing-Phase4-Final-Release-Candidate\Billing` 的 JAR 与正式 dist 相同（`a10e6148…`）。
- 本审计只核对文件身份与数量，**没有读取或改动真实账本、备份内容**。

### 2.3 发行元数据不一致（已确认）

| 事实 | 证据 |
| --- | --- |
| Maven 项目版本仍为 `2.0.0-phase4-rc1` | `pom.xml:10` |
| JAR 内 `billing-version.properties` 与 Manifest 均为 `2.0.0-phase4-rc1` | `dist/Billing/app/billing.jar` 内资源/Manifest |
| EXE 的 `FileVersion/ProductVersion` 为 `2.0.0`，`Billing.cfg` 的 `jpackage.app-version=2.0.0` | `Billing.cfg`、Windows `VersionInfo` |
| Git 标签名为 `billing-phase4-final` | `git show billing-phase4-final` |

因此“最终标签/最终 JAR 身份”一致，但“产品版本字符串”仍是 RC1。第五阶段发布前必须决定：把 `2.0.0-phase4-rc1` 作为历史事实保留，还是把下一版明确命名为 `2.1.0`（推荐），并同步 About、EXE 元数据、文档与 tag 说明。

### 2.4 文档目录

- 既有文档采用 `docs/phase4/` 目录；没有 `docs/phase5/`。
- 本审计按同一惯例在 `docs/phase5/` 生成七份文档；未创建其他目录，未修改既有文档。
- 七份文档均为**未跟踪文件**，没有 Git commit。

---

## 3. B：架构与代码规模

### 3.1 规模

| 项 | 实测 |
| --- | --- |
| 生产 Java 文件 | 263 个，41,695 行 |
| 测试 Java 文件 | 110 个，30,823 行 |
| FXML | 17 个 |
| Markdown 文档 | 95 个 |
| Schema | V1 13 表 / 29 索引 / 8 触发器 / 2 视图；V2 7 表 / 5 索引；合计 **20 表 / 34 索引 / 8 触发器 / 2 视图** |
| 测试 | 93 套件 / 922 项 / 0 失败 / 0 错误 / 2 跳过 |

> Schema 计数按迁移脚本静态统计。`Migrator` 的 V1 描述文字写“30 个索引”，与实际 29 个不一致；这是文档/描述漂移，不是结构差异。

### 3.2 分层与装配

- UI：JavaFX Controller + ViewModel + FXML + CSS；架构测试禁止 UI 直接访问数据库。
- Service：`FamilyFinanceService` 是家庭财务读写的统一门面；`AuthorizedFinanceQueryService` 是交易查询门面；`AuthorizedExportService` 是导出门面；`PrivilegedOperationsService` 是高危操作门面。
- Repository：`AuthorizedTxnRepository` 和 `AuthorizedFamilyFinanceRepository` 在 SQL 内实现可见性谓词；`TxnRepository`、`AccountRepository`、`StatsQueries` 等是遗留的全量数据访问。
- Security：`AccessContext` 是不可变身份快照；`AuthenticationService` 负责会话有效性/二次验证；`AccessControlService` 负责资源级查看/修改/授权；`SecuritySession` 负责单桌面身份切换与敏感状态清理。
- 数据库：`Migrator` 带脚本指纹、前置备份、版本降级拒绝；`IntegrityChecker` 做结构/余额/外键体检；`TxManager` 管理事务。
- 智能：`IntelligenceService` 是同步只读门面，八个引擎位于 `intelligence/engine`，通过 `AuthorizedAnalysisDataSource` 读取授权数据。

装配顺序集中在 `AppServices.create()`。这是优点：依赖方向、F-4 启动修复、安全服务顺序都在一处；也是第五阶段最需要保持的边界。

### 3.3 生产报表链路（关键事实）

```text
ReportsController
  → ReportViewModel
    → FamilyFinanceService（actor 显式传入）
      → AuthorizedFamilyFinanceRepository / AuthorizedFinanceQueryService
        → AuthorizedTxnRepository
          → v_txn_detail + resource_access / privacy_grant
```

这条链路是当前唯一应被第五阶段复用的报表读取路径。它已经解决了“交易行级可见性”，但**没有提供账户资金流聚合**，也没有比较期、预算偏差、跨维度交叉等读模型。

旧链路：

```text
ReportService / DashboardService
  → StatsQueries / TxnRepository / AccountRepository
    → 无 AccessContext、无 resource_access 谓词
```

旧链路仍被 `AppServices` 装配并公开，测试也大量使用；生产 UI 的 `ReportsController` 和 `DashboardController` 已不走旧链路（`DashboardViewModel` 仍有测试专用旧构造器）。第五阶段如果复用旧链路，会把“报表功能”变成权限回归。

### 3.4 已知结构性问题

| 问题 | 证据 | 影响 |
| --- | --- | --- |
| 两套聚合实现 | `StatsQueries` 与 `AuthorizedFamilyFinanceRepository` 各自维护 totals/category/daily/member SQL | 口径可能漂移；没有同数据 parity 测试 |
| 遗留服务仍公开 | `AppServices.reportService()`、`dashboardService()`、`txns()`、`accounts()` 等 | 新代码可能误走无授权路径 |
| UI 依赖仓储 DTO | `ReportViewModel` 直接使用 `AuthorizedFamilyFinanceRepository.AggregateRow` | 分层泄漏，报表契约不稳定 |
| 大控制器/服务 | `IntelligenceCenterController` 1,194 行、`DashboardController` 790 行、`TransactionService` 808 行、`ImportService` 722 行 | 改动认知成本高，测试/审查成本高 |
| 报表刷新同步 | `ReportsController.onShow()` 在 FX 线程直接 `viewModel.refresh()` | 大账本可能卡顿；无进度/取消 |
| 报表时钟不统一 | `ReportViewModel` 初始/“回到本月”使用 `LocalDate.now()`，未注入 `Clock` | 月初边界与测试可重复性弱于 Dashboard/Intelligence |

这些不是“必须先重写全应用”的理由；第五阶段应**隔离旧链路、新增授权报表读模型、把报表组装从 Controller 中移出**，而不是全面重构。

---

## 4. C–I：能力快照

详细证据分别见：

- [模块清单](BILLING_V2_PHASE5_MODULE_INVENTORY.md)
- [报表缺口分析](BILLING_V2_PHASE5_REPORTING_GAP_ANALYSIS.md)
- [数据权限审计](BILLING_V2_PHASE5_DATA_PERMISSION_AUDIT.md)
- [UI/UX 审计](BILLING_V2_PHASE5_UI_UX_AUDIT.md)
- [发行准备度审计](BILLING_V2_PHASE5_RELEASE_READINESS_AUDIT.md)
- [开发路线图草案](BILLING_V2_PHASE5_DEVELOPMENT_ROADMAP_DRAFT.md)

### 4.1 报表（C）

| 需求组 | 现状 | 结论 |
| --- | --- | --- |
| A 月度/年度汇总 | 已具备月度/年度 totals 与 12 个月行 | 年度只到收支汇总，不含分类/账户/预算结构 |
| A 季度/自定义范围/同比/环比 | 季度无；自定义范围仅后端 `DateRange`；同比无；环比仅在智能月度总结 | 与“专业报表”差距最大的一组 |
| B 分类排行/占比 | 已具备支出/收入一级分类排行、占比、笔数、下钻 | 无月/年变化、TOP N、年度分类结构 |
| C 收入来源 | 已具备收入分类排行 | 无稳定性、结构变化 |
| D 账户 | **仅期末余额；期初/收入/支出/转账/调整全部显示 `—`** | 授权 UI 下不可用；旧 `ReportService.accountStats` 不能直接接回 |
| E 成员 | 已具备收入/支出/净额/支出占比 | 无成员×分类、贡献结构、历史对比 |
| F 预算 | 预算页有当前周期执行/分级/剩余 | 报表页无预算执行/偏差/超支原因；年度预算执行未成报表 |
| G 年度总账 | 年度收支 + 12 个月明细 | 无年度分类结构、账户年度变化、预算年度执行 |

### 4.2 数据口径与权限（D）

- `StatsScope` 统一定义“正常、计入统计、转账、余额调整”；授权仓储的聚合 SQL 都带 `status='NORMAL' AND exclude_from_stats=0` 等条件。
- 转账、余额调整、作废账单不计入收支；预算已用额按 `txn_time` 归属周期；这些有服务/仓储测试覆盖。
- 管理员不自动获得他人 PRIVATE：`AuthorizedFamilyFinanceRepository.visible()` 与 `AuthorizedTxnRepository.ACCESS` 在 SQL 内同时判断 owner/visibility/grant；`FamilyFinanceAuthorizationTest` 验证了管理员看不到成员私人账户、预算、目标、交易，且导出不含私人标记。
- 生产 UI 的报表/导出/智能中心都使用 actor 显式传入的授权路径；F-3 修复了导出点击时 actor 绑定。
- **但导入路径是例外候选**：见 §5.1。
- 报表层面的细粒度隐私测试仍不完整：服务层 totals/export 有测试，但分类/日/成员聚合、`ReportViewModel` 表格、报表页导出的管理员/成员矩阵没有直接断言。

### 4.3 Excel/CSV/打印（E）

- CSV：UTF-8 BOM、CRLF、转义、时间戳命名、不覆盖；上限 20,000 行。
- XLSX：SXSSF 流式、单 sheet“账单”、所有值为文本、上限 20,000 行；无金额数字格式、冻结表头、列宽、汇总页。
- 导出内容仅为**账单明细**；报表页“导出本月”也是明细，不是屏幕汇总；没有报表模板、汇总 sheet、PDF、图片或打印。
- 生产代码中不存在 `PrinterJob`、PDF 库或打印布局；`docs/V2_4B_SIX_PHASE_CHECKLIST.md` 的专业报表清单仍全部未勾。

### 4.4 UI/UX（F）

- 17 个 FXML、15 个 `NavItem` 枚举项、实际 14 个侧边栏菜单项（`NEW_TXN` 被提为顶部主按钮）；3 个分组。
- “家庭成员”和“家庭中心”两个菜单项都指向 `family_center.fxml`，是重复入口。
- 报表页五个页签结构可复用；成员/分类表格、饼图/折线图样式、`EmptyState`、主题 token、下钻到账单列表都可复用。
- 报表页缺：自定义范围/季度/年度选择器、比较期、TOP N、范围/口径/更新时间条、报表级导出/打印、后台进度/取消、账户报表真实数据。
- 账户页“本月变化”的加载函数已清空，`AccountsController` 注释仍声称来自旧 `ReportService`；用户手册仍写“本月变化/余额构成六项”，与当前生产 UI 不一致。
- 趋势页 FXML 写“没有账单的那天是 0”，但生产 ViewModel 只映射有账单的日期；日趋势缺零填充。

### 4.5 智能分析（G）

- 已实现并接入：异常消费、疑似重复扣款、周期支出候选、分类推荐、月末预测、预算建议、月度总结、财务健康（7 项指标）。
- 八类引擎版本均为 v1；结果带状态、证据、置信度、算法版本，不自动写账。
- 未实现/不足：
  - **漏记账提醒**：没有独立检测器；月度总结只有异常/重复两类 reminder。
  - **目标完成情况**：健康指标的 `health.goal-completion` 明确返回“数据不足”，授权储蓄目标尚未接入分析数据源。
  - **账户风险提醒**：没有账户维度风险引擎。
  - **反馈持久化**（“不是重复/忽略”）：未实现；UI 明确提示尚未提供。
- 智能能力可支撑“报表解读/摘要”，不能替代确定性报表；第五阶段不应把智能中心改造成报表主数据源。

### 4.6 Windows 交付（H）

- jpackage `app-image` 便携目录；jlink 精简运行时；无需 JDK、无需联网；单实例锁；数据目录回退显式提示。
- 迁移前自动备份、版本降级拒绝、F-4 备份路径迁移修复、恢复失败回滚。
- 交付包事实：99 MB（`du` 实测），不是旧文档的 91 MB；`app/` 中仍包含 JUnit/opentest/apiguardian 等测试依赖（`package.bat` 的 `copy-dependencies` 默认包含 test scope）。
- `Billing.exe` **未签名**（`Get-AuthenticodeSignature` = `NotSigned`）；无安装器、无自动更新、无卸载器；用户需整目录拷贝。
- 版本元数据见 §2.3；文档版本/测试数/Schema 大量滞后（见 §5.3）。

### 4.7 测试与质量（I）

- 93 套件 / 922 项 / 0 失败 / 0 错误 / 2 跳过；测试源码 30,823 行。
- 强项：金额/余额效应、事务、权限 SQL、会话竞态、导出 actor 绑定、备份路径边界、智能授权、UI 布局/主题/对比度、F-4 迁移。
- 薄弱：
  - 报表专项性能（10 万笔）没有测试；现有性能测试主要是智能模块。
  - 报表聚合的授权矩阵不完整（分类/日/成员/账户）。
  - 报表 UI 核心等价测试仍在用旧 `DashboardService` 旧构造器；生产授权 Dashboard 的 KPI 路径缺少同等级断言。
  - 导入权限/可见性没有测试；现有导入测试用的是无过滤 `TxnRepository`。
  - 无 CI、无远端构建签名；安全扫描仍为 partial/inconclusive。

---

## 5. 关键发现（按优先级）

### 5.1 P1（候选 P0）：管理员导入路径绕过资源级授权，并可能让导入账单不可见

**静态链路（已核对源码，本轮未运行复现）：**

```text
ImportExportController（仅 ADMIN 可用）
  → ImportExportViewModel.refreshPreview()
    → ImportService.preview(file, mapping, headerRow)
      → indexAccounts() = accounts.findAll()          ← 全量账户，无可见性过滤
      → parseRow() 解析文件中的“账户”列，得到 accountId
  → ImportExportViewModel.execute(actor, profileId)
    → PrivilegedOperationsService.executeImport(actor, preview, profileId)
      → 仅 requireActiveSession + requireAdmin + requireRecentVerification
    → ImportService.execute(actor, preview, profileId)
      → TransactionService.importRows(rows, batchId)
        → TxnRepository.insert(txn) + applyEffects(...)  ← 没有 AccessControlService.assign
```

**两个后果：**

1. **导入账单没有 `resource_access` 行。** 生产账单列表/报表/导出/智能数据源都通过 `AuthorizedTxnRepository`，其 SQL 要求 `EXISTS (SELECT 1 FROM resource_access ...)`；没有 access 行的导入账单不会出现在授权 UI 中。导入批次本身和余额效应存在，但“账单”对用户不可见。
2. **文件中的账户名可以解析到任意账户。** `ImportService.indexAccountsByName()` 只过滤“可记账/启用”，不过滤可见性；因此管理员导入的 CSV 若写了他人 PRIVATE 账户名，预览/写入可落到该账户，绕过“管理员不自动获得他人私人数据”的边界。默认账户选择器走 `FamilyFinanceService.accounts()`，但文件账户列不走。

**测试为什么没发现：**

- `ImportExportServiceTest` 断言使用 `txns.search(...)`（无过滤 `TxnRepository`），不是 `FamilyFinanceService.transactions()`。
- `ImportWizardE2eTest` 用 `services.txns().count()` / `services.txns().search()` 断言 2,000 笔落库，也没有断言 `resource_access` 或授权可见性。
- `FamilyFinanceAuthorizationTest` 没有导入用例。
- 现有导入文档没有记录“导入账单如何建立资源归属”。

**定性建议：**

- 若产品要求“管理员也不得触碰他人 PRIVATE”，这是 **P0**；若只要求“普通成员/访客不可越权”，至少是 **P1**。
- 在第五阶段任何报表功能之前，先在与产品代码隔离的测试中复现并确认修复方案；修复属于单独授权，不应在本次只读审计中动手。
- 修复方向应是：导入预览/写入按 actor 可见账户解析；为每条导入账单建立 `resource_access`（owner/visibility 与账户/用户选择一致）；导入测试必须通过 `FamilyFinanceService.transactions()` 和 `AuthorizedExportService` 断言可见性；补管理员/成员/访客负向矩阵。

### 5.2 P1：账户报表没有可用的授权资金流

- `ReportViewModel.refresh()` 把账户行构造为：期初 `—`、收入 `—`、支出 `—`、转入/转出 `—`、调整 `—`、期末 = 当前余额。
- `ReportViewModel.toAccountRow(AccountStat)` 能生成完整行，但从未被调用；`AccountStat` 来自旧 `ReportService.accountStats()`，没有任何 `AccessContext`。
- 旧 `StatsQueries.accountFlows()` 与 `ReportService.accountStats()` 能看到全量账户/交易；直接接回生产 UI 会泄露他人私人流水，也会用“当前余额 − 净变化”反推期初，形成隐私反推风险。
- 因此账户报表不是“差一个 UI 绑定”，而是**缺一个授权账户资金流读模型**：必须只聚合当前 actor 可见的交易，明确区分“账户实体可见”与“账户内私人交易不可见”，并对不可见流水导致的期初/期末不可解释性给出产品语义（例如只显示可见范围、或明确标记“不含不可见流水，无法对账”）。不能在 UI 里用 `余额 − 可见流水` 自行反推。

### 5.3 P1/P2：发行元数据与文档滞后

已确认的具体漂移：

| 文档/事实 | 文档声称 | 实际 |
| --- | --- | --- |
| `README.md:72-75` | 13 表/29 索引/8 触发器/2 视图，schema v1，483 项测试，约 28,000 行，91 MB | 20 表/34 索引/8 触发器/2 视图，schema v2，922 项测试，41,695 行，99 MB |
| `docs/PACKAGING.md:96-103` | POI 5.2.5、Logback 1.5.8、schema v1、91 MB | POI 5.4.1、Logback 1.5.34、schema v2、99 MB |
| `docs/PROJECT_STATUS.md:25` | 第四阶段没有正式标签，待用户确认 | `billing-phase4-final` 已存在并指向 `488713a` |
| `docs/CHANGELOG.md:22-23` | 封存标签待批准、dist 仍是旧发布 | 标签与正式 dist 均已更新 |
| `docs/V2_FIVE_PHASE_ROADMAP.md:23` | 第四阶段 D/E/F 未开始 | 第四阶段已完成并封存 |
| `docs/使用说明.md:220-233` | 账户卡有“本月变化”，详情有六项余额构成 | 生产账户页本月变化加载为空；详情只显示“当前可见余额” |
| `docs/使用说明.md:310-315` | 财务分析账户页“期初 + 变化 = 期末” | 生产 UI 的期初/收支/转账/调整均为 `—` |
| `docs/ACCEPTANCE_CRITERIA.md` / `docs/TEST_PLAN.md` | 483/567/783 等历史测试数 | 当前 922；历史数只能作为历史，不应作为当前承诺 |

这不是“文档小瑕疵”：用户手册会直接教用户看一个不存在的数字；README 会把测试规模和 Schema 说错；`PROJECT_STATUS` 会让接手者误判阶段状态。第五阶段发布前应统一更新，且不得改写历史验收记录，应新增“当前状态”段落。

### 5.4 P2：日趋势没有按 FXML 承诺补零

- `reports.fxml:100-109` 明确写“本月每日收支（没有账单的那天是 0）”。
- `ReportViewModel.refresh()` 使用 `reports.dailyTotals(actor, month)`，该仓储 SQL 只 `GROUP BY date(v.txn_time)`，没有账单的日期不会返回行；ViewModel 直接映射为 `TrendPoint`。
- 旧 `ReportService.dailyTrend()` 有补零逻辑，但生产报表不使用它。
- 结果是折线图只连接有数据的日期，可能把 9 月 1 日和 9 月 15 日直接相连；用户会误读“中间没有消费”还是“中间没有数据”。`StatsReportTest.dailyTrendIsCompleteAndSumsUp()` 只验证旧 `ReportService`，没有覆盖生产 `ReportViewModel`。

### 5.5 P2：账户页“本月变化”与手册不一致

- `AccountsController.loadMonthStats()` 现在是空方法，`monthStats` 永远为空；`monthChangeLabel()` 因此永远不显示。
- 类注释仍声称“本月变化来自 `ReportService.accountStats`，与账户报表同一口径”。
- 用户手册仍写“账户卡片含本月变化”，并称详情六项余额构成；生产详情在 authorized 分支只显示一行“当前可见余额”，以便不通过余额变化反推私人流水。
- 安全取舍本身合理，但产品必须二选一：要么恢复“仅可见流水”的明确统计，要么更新 UI/文档，明确告诉用户“因隐私原因不显示本月变化/六项构成”。不能保留一个已删掉的数据承诺。

### 5.6 P2：导航重复入口

- `NavItem.MEMBER`（“家庭成员”）与 `NavItem.FAMILY`（“家庭中心”）都指向 `/fxml/family_center.fxml`，`ShellController.groupedOrder()` 不做去重，因此侧边栏同时出现两个入口。
- `ShellUiTest` 的 DisplayName/注释仍写“12 个模块”，但断言实际使用 `NavItem.values().length - 1`（当前 14 个菜单项），测试名与事实不一致。
- 对用户是“两个菜单打开同一页”的困惑；对开发者是“菜单数量”认知错误。第五阶段 UI 整理时应合并为一个入口（建议保留“家庭中心”，把成员管理作为其中区域），并同步测试名与 README。

### 5.7 P2：生产总览丢失“预算提醒”语义

- 旧 `DashboardService.Snapshot` 有 `budgetAttention`/`budgetSummary`，旧测试 `DashboardAndReportUiTest.dashboardHighlightsThingsToDo()` 验证“预算提醒需要关注”。
- 生产授权 `DashboardViewModel.reloadAuthorized()` 只加载 `visibleBudgets`，卡片“预算”的值是**可见预算数量**，不是需要关注的预算数；`alertText` 只汇总待确认账单。
- 卡片样式为 `kpi-normal`，`needsAttention()` 为 false，因此预算卡不可点击；用户无法从首页直接看到“有几项预算超支”。
- 这不是权限泄露，而是**生产路径的功能/语义回归**；旧测试使用 legacy `DashboardService` 构造器，未覆盖生产授权路径。第五阶段应与报表/首页统一，恢复“预算提醒”或明确删除该承诺。

### 5.8 P2：报表刷新在 FX 线程同步执行，且无性能基线

- `ReportsController.onShow()`：`loading.set(true)` 后立即在同一 FX 线程调用 `viewModel.refresh()`；`loadingOverlay` 的显示要等 FX 线程让出后才能绘制，因此大账本下可能“先卡住、再显示遮罩”。
- 一次 `refresh()` 至少有：1 次月度 totals、2 次分类、1 次日聚合、1 次账户列表、1 次成员聚合、2 次年度 totals、12 次月度 totals（年度行），外加分类路径读取；没有缓存/批量/后台任务。
- 没有报表专项 10 万笔性能测试；现有 `Phase4*PerformanceTest` 是智能分析。第五阶段若增加同比/交叉/账户流，查询数量会进一步上升。

### 5.8 P3：其他一致性/维护性问题

- `Migrator` 的 V1 描述文字“30 个索引”，实际 29 个。
- `ReportViewModel` 的 Javadoc 说“所有金额来自 `ReportService`”，实际来自 `FamilyFinanceService`；`toAccountRow` 是死代码。
- `AnalysisType` 注释仍写“Only the first three are implemented in phase 4B”，但枚举已有八类。
- 正式 dist 的 `app/` 包含 JUnit/opentest4j/apiguardian 等测试依赖（见第六份文档）。
- `Billing.exe` 未数字签名。

---

## 6. 十六问结论速览

> 详细论证见路线图与专项文档；这里给出决策所需的短答案。

1. **离专业报表差什么？最关键 3 个缺口？** 缺授权账户资金流读模型、缺比较/交叉/年度结构/预算偏差等报表能力、缺报表级导出/打印/性能/范围契约。现有页面是“分析摘要”，不是“专业报表”。
2. **现有报表能否支撑第五阶段？保留/重构/新建？** 保留授权服务与 UI 外壳；隔离旧 `ReportService/DashboardService`；新建授权报表读模型和专业报表组装层，不直接扩展现有五页签。
3. **成员/账户/预算/年度现状与缺口？哪些 P0/P1/P2？** 成员只有月度合计；账户只有期末余额；预算只有当前执行；年度只有 12 个月收支。P1：账户资金流、年度结构、预算偏差、比较期；P2：TOP N、零填充、文档。
4. **数据模型是否支撑同比/环比/季度/自定义范围/成员×分类/账户余额变化？要 Schema V3 吗？** 现有表可计算这些，核心报表**不需要 Schema V3**；只有“保存报表定义/持久反馈/退款模型”才需要新 Schema，应另立批准门禁。
5. **统计口径是否统一？是否有页面/导出/智能不一致风险？** 口径定义统一在 `StatsScope`，但存在两套实现；生产授权 SQL 有转账/调整/作废排除，旧 `StatsQueries` 是另一套。缺 parity 测试，存在漂移风险。
6. **权限是否覆盖报表与导出？管理员能否看私人？还有旁路吗？** 生产报表/导出/智能走 actor 授权路径；管理员不自动看私人，服务测试已验证 totals/export。**导入路径是 P1 例外候选**；旧报表服务是潜在旁路，生产 UI 当前未调用。
7. **Excel/CSV/打印现状与缺口？** CSV/XLSX 仅账单明细；BOM/流式/20k/不覆盖已具备；无报表汇总导出、打印布局、PDF/图片、模板。打印/PDF 完全未实现。
8. **UI/UX 支撑与缺口？哪些可复用/需重做？** 五页签、表格、图表、EmptyState、下钻、主题可复用；缺筛选/范围/比较/范围声明/异步/打印。账户页和报表账户页需重做数据语义；导航需合并重复入口。
9. **八类智能能力哪些可支撑报表？哪些占位？是否纳入第五阶段？** 八类引擎可提供解释性摘要/预测，但不能替代确定性报表；漏记账提醒、账户风险、目标完成率缺失/不足。建议保持在智能中心，只把“可复核的摘要”作为报表附注，不纳入主报表口径。
10. **目标完成/账户风险/漏记账提醒是否已有？建议第几阶段？** 目标完成：Dashboard 有储蓄目标进度，健康指标明确数据不足；账户风险：无；漏记账：无。建议目标完成在数据源接入后做（P5 后可），账户风险/漏记账更后，且不要混入核心报表。
11. **Windows 交付/升级/回滚现状？具备发布条件吗？还缺什么？** app-image 便携包可运行，数据迁移/回滚/单实例/F-4 有效；但无安装器/自动更新/签名，版本仍是 rc1，dist 含测试依赖，文档滞后。**不建议直接称“2.0 最终版”发布**；第五阶段需清理并决定签名/安装器。
12. **测试/质量够不够？最薄弱环节？必须补什么？** 922 项很强，但报表专项性能、报表聚合权限矩阵、生产 Dashboard 等价、导入 access/可见性、打印/PDF、手动桌面残余是薄弱点；必须补同数据 parity、100k 性能、导入授权、报表导出总计一致。
13. **现有架构阻碍？优先重构/隔离什么？** 不阻碍，但需隔离旧报表服务、把报表组装移出 Controller、补授权账户流读模型；不要重写整个 Service 层。优先隔离/退役旧 `ReportService/DashboardService` 的公开路径。
14. **建议范围（必做/应做/可做/不做）？** 必做：P5-0 基线/决策/导入修复、授权报表读模型、A/B/C/E/G 核心、D/F、报表导出、性能/权限测试、发布收尾。应做：打印、多 sheet、比较期、年度结构。可做：PDF（依赖决策）、图片、保存视图。不做：联网、云 AI、自动写账、无批准的 Schema V3、全量 BI。
15. **怎么拆任务/里程碑/验收门禁？3–4h/day 估算？** 见第七份文档：P5-0–P5-6；保守合计约 **132–172 小时**（开发+测试+文档+验收），按每天 3.5–4 小时、每周 5 天约 **7.5–9.8 周**；含导入修复/PDF/签名安装器约 156–220 小时，约 9–12.5 周。
16. **是否建议现在进入 P5-1？前置条件/风险/需用户决策？** **不建议立即进入 P5-1。** 先完成 P5-0：确认导入 P1 的定性与修复授权、账户报表隐私语义、版本/发行策略、报表范围/PDF/安装器决策；然后才可启动 P5-1。P5-0 不应自动写产品代码。

---

## 7. 审计边界与未验证项

- 没有修改产品代码、测试、SQL、Schema、Migrator、pom、配置、UI、资源、插画、正式/候选 dist 或 Git 历史。
- 没有启动第五阶段，没有执行 P5-1，没有自动修复任何发现。
- 没有运行新的 Maven 回归；922 项来自既有最终记录与本地 Surefire XML，报告本身不绑定提交。
- 没有重新执行真实桌面 UI 验收；UI 结论来自 FXML/Controller/ViewModel/测试/既有截图。
- 没有读取真实账本、PIN、真实备份内容，没有接触 `%LOCALAPPDATA%` 真实数据。
- 没有执行新的 Mimosa 全量扫描；既有扫描仍为 partial/inconclusive，不能称安全认证通过。
- 导入 P1 是**静态代码路径结论**，未在隔离数据库做运行时复现；这正是 P5-0 应补的第一步。

---

## 8. 本轮停止点

七份文档生成后停止，等待用户确认：

1. 是否接受本审计对导入路径的 P1/P0 定性，并授权单独的复现/修复任务；
2. 第五阶段正式需求基线与范围（必做/应做/不做）；
3. 账户报表的隐私语义（可见流水聚合 vs 仅余额 vs 明确不可对账）；
4. 版本/发行策略（2.1.0、签名、安装器、PDF 依赖）；
5. 是否授权进入 P5-1。

**在获得上述授权前，不启动第五阶段开发。**
