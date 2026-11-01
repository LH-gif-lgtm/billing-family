# PHASE5 执行日志

> 项目：Billing V2.0 / Phase 5
> 分支：`phase5-professional-reports`
> 当前目标版本：2.1.0（P5-6 统一）
> 数据库：Schema V2（不变）
> 日志规则：每个工作包完成后更新；恢复会话先读本文件 + Git 状态。

---

## 2026-11-01 — P5-0 基线校验与导入安全修复

### 基线

| 项 | 值 |
| --- | --- |
| 开工分支 | `phase4-local-intelligence` |
| 开工 HEAD | `488713a66df6e619b7a96385ed75ebd6d4eab161` |
| 最终 tag | `billing-phase4-final` |
| 正式 JAR | `a10e6148…` |
| 正式 EXE | `91278cf4…` |
| 七份审计文档 | 已提交到新分支（commit `6bfed16`） |
| 新分支 | `phase5-professional-reports` |
| 旧 tag | 未移动、未删除 |
| dist | 未修改 |

### 已完成

1. **导入安全红灯复现**
   - 新增 `ImportAuthorizationTest` 4 项；
   - 修复前 1 failure / 2 errors：管理员文件解析到成员 PRIVATE 账户；家庭/私人导入后授权查询为空。
2. **导入修复**
   - `ImportService.preview(actor, …)` 只解析 actor 可见账户；
   - `ImportService.execute` 要求 ADMIN + 近期二次验证，写入前逐行复核账户可见性；
   - 每条导入交易建立 `resource_access`：家庭账户 → FAMILY，其他 → PRIVATE，owner=actor；
   - UI 预览/执行/撤销要求 actor；
   - 导入测试改用授权查询验证，不再只用 `TxnRepository`。
3. **旧报表服务隔离**
   - `T-Arch-13`：生产 UI 禁止旧 `ReportService/DashboardService/StatsQueries`；
   - 旧服务加“历史/测试专用”标记；
   - `BalanceShare` 移入 domain，减少 UI 对旧 DashboardService DTO 的依赖。
4. **统计 parity**
   - 新增 `ReportAggregationParityTest`：同一授权数据下 totals/分类/日趋势/成员与旧 `StatsQueries` 一致。
5. **P5-0 一致性修复**
   - 日趋势（Dashboard/报表）补零；
   - 生产总览恢复“预算提醒”需关注数，不再用可见预算总数冒充；
   - 账户页移除失效“本月变化”/旧注释，文档改为“仅可见余额/不可对账”语义；
   - “家庭成员”变为隐藏别名，侧边栏/命令面板只保留“家庭中心”；
   - `ShellUiTest`/`CommandPaletteTest` 菜单数量断言改为可见项；
   - 日趋势、预算提醒、导入权限新增测试。

### 修改文件

生产：

- `src/main/java/com/billing/app/AppServices.java`
- `src/main/java/com/billing/service/ImportService.java`
- `src/main/java/com/billing/service/ReportService.java`
- `src/main/java/com/billing/service/DashboardService.java`
- `src/main/java/com/billing/repository/StatsQueries.java`
- `src/main/java/com/billing/domain/BalanceShare.java`（新）
- `src/main/java/com/billing/ui/viewmodel/ImportExportViewModel.java`
- `src/main/java/com/billing/ui/viewmodel/DashboardViewModel.java`
- `src/main/java/com/billing/ui/viewmodel/ReportViewModel.java`
- `src/main/java/com/billing/ui/viewmodel/TrendSeries.java`（新）
- `src/main/java/com/billing/ui/shell/NavItem.java`
- `src/main/java/com/billing/ui/shell/ShellController.java`
- `src/main/java/com/billing/ui/shell/CommandPalette.java`
- `src/main/java/com/billing/ui/account/AccountsController.java`

测试：

- `src/test/java/com/billing/security/ImportAuthorizationTest.java`（新）
- `src/test/java/com/billing/service/ReportAggregationParityTest.java`（新）
- `src/test/java/com/billing/service/ServiceTestBase.java`
- `src/test/java/com/billing/service/ImportExportServiceTest.java`
- `src/test/java/com/billing/ui/ImportExportUiTest.java`
- `src/test/java/com/billing/ui/importer/ImportWizardE2eTest.java`
- `src/test/java/com/billing/ui/DashboardAndReportUiTest.java`
- `src/test/java/com/billing/ui/ShellUiTest.java`
- `src/test/java/com/billing/ui/CommandPaletteTest.java`
- `src/test/java/com/billing/arch/ArchitectureTest.java`
- `src/test/java/com/billing/service/StatsReportTest.java`

文档：

- `README.md`
- `docs/使用说明.md`
- `docs/phase5/P5-0-IMPORT-SECURITY-FIX.md`（新）
- 本日志

未修改：Schema / Migrator / pom / dist / tag / 真实账本 / 备份。

### 测试结果

| 范围 | 结果 |
| --- | --- |
| 导入安全 + 导入回归 | 39 / 0 / 0 / 0 |
| P5-0 定向 | 86 / 0 / 0 / 0 |
| 全量 `mvn -B clean verify` | **929 / 0 / 0 / 2 skipped** |
| 构建 | BUILD SUCCESS |
| 跳过 | F-4 T12-A/T12-B（Windows 无符号链接特权，NOT TESTED） |

### 未解决 / 残余

1. **历史孤立导入记录未回填**：V2 之后、本次修复之前导入的交易可能缺少 `resource_access`，仍不可见；需 P5-1 只读诊断 + 用户确认修复工具，不得静默改真实数据。
2. T12-A/T12-B 仍 NOT TESTED。
3. 版本 2.1.0、dist 测试依赖清理、签名/安装器、文档全量统一在 P5-6。
4. 账户报表完整可见资金流在 P5-3。
5. Mimosa 全量扫描仍 partial/inconclusive；不声明安全认证通过。

### 下一步

- 提交 P5-0（代码 + 报告 + 日志）；
- 进入 P5-1：ReportRequest/ReportPeriod/ReportMetadata/ReportResult、授权报表读模型、账户流、比较期、分类/成员/预算/年度聚合、parity 扩展测试；
- 不改 Schema V2；不启动 dist/tag/push。

---

## 2026-11-01 — P5-1 授权报表底层

### 已完成

- 新增 `com.billing.report` 契约：`ReportRequest/ReportPeriod/ReportMetadata/ReportResult`、
  `ReportSummary/ReportComparison/CategoryReport/MemberReport/AccountFlowReport/BudgetVarianceReport/AnnualReport`。
- 新增 `ReportQueryService`：
  - 本月/上月/本季/上季/本年/上年/自定义；
  - 同比/环比、零基数/无数据区分；
  - 收支汇总/平均单笔；
  - 分类排行/占比/TOP N/其他合计/前一期；
  - 成员收入/支出/净额/占比/前一期；
  - 账户可见资金流（仅可见交易，`periodComplete=false`，不反推期初/隐藏流水）；
  - 预算执行/偏差/超支；
  - 年度汇总 + 12 个月 + 分类/成员/账户/预算结构。
- `AppServices` 装配 `ReportQueryService`，暴露 `reportQueryService()`。
- 未新增 SQL（复用现有授权服务/查询），未改 Schema V2。
- 新增测试：`ReportPeriodTest`（3）、`ReportQueryServiceTest`（1 个综合场景）、
  `ReportAuthorizationTest`（管理员/成员私人数据 + 失效会话）、P5-0 parity 继续覆盖。

### 修改文件

生产：

- `src/main/java/com/billing/service/ReportQueryService.java`（新）
- `src/main/java/com/billing/report/*.java`（新，11 个契约）
- `src/main/java/com/billing/app/AppServices.java`（装配）
- `src/test/java/com/billing/service/ServiceTestBase.java`（报表门面）

测试：

- `src/test/java/com/billing/report/ReportPeriodTest.java`（新）
- `src/test/java/com/billing/service/ReportQueryServiceTest.java`（新）
- `src/test/java/com/billing/security/ReportAuthorizationTest.java`（新）

文档：

- `PHASE5_REQUIREMENTS.md`
- `PHASE5_ARCHITECTURE.md`
- `PHASE5_REPORTING_SPECIFICATION.md`
- `PHASE5_STATISTICAL_RULES.md`
- `PHASE5_PERMISSION_MATRIX.md`
- `PHASE5_TEST_PLAN.md`
- `PHASE5_KNOWN_LIMITATIONS.md`
- 本日志

### 测试结果

- P5-1 定向：`ReportPeriodTest` 3/0/0/0、`ReportQueryServiceTest` 1/0/0/0、
  `ReportAuthorizationTest` 1/0/0/0、`ReportAggregationParityTest` 1/0/0/0。
- **全量 `mvn -B clean verify`：934 / 0 failures / 0 errors / 2 skipped；BUILD SUCCESS。**
  （P5-0 为 929；新增 P5-1 期间 3、查询 1、权限 1 = 5。）

### 未解决 / 残余

1. P5-2 UI/异步/进度/取消未开始。
2. 账户资金流 `periodComplete=false`，期初/期末与隐藏交易完整性检查待 P5-3。
3. 历史孤立导入记录未回填。
4. 10 万笔性能未测。
5. 版本/签名/安装器/文档全量在 P5-6。

### 下一步

- 全量回归并提交 P5-1；
- 进入 P5-2：报表工作台、范围/筛选/比较、异步任务、空/无权限/失败态、视觉基线；
- 不改 Schema V2；不启动 dist/tag/push。

---

## 2026-11-01 — P5-2 报表工作台 UI

### 已完成

- `reports.fxml` 升级为专业报表工作台，控制器改为 `ReportCenterController`。
- 页头：期间预设、上一期/下一期/回到本期、自定义起止、比较模式、TOP N、刷新/取消。
- 六个页签：财务总览、分类分析、成员分析、账户分析、预算分析、年度报告。
- 汇总卡：收入/支出/结余/笔数/平均支出；比较期差额/百分比。
- 分类饼图/支出/收入表；成员表；账户可见资金流表；预算偏差表；年度 12 月表 + 趋势图。
- 元数据：标题/范围/比较期/可见范围/生成时间。
- 异步：`FxBackgroundTasks.submitTask`；查询后台执行，加载遮罩，取消按钮；ticket + session generation + actor 复核，旧任务结果丢弃。
- 下钻：分类/账户行双击 → 授权账单列表（完整自然月）。
- 空/无权限/失败/取消状态横幅；空数据不显示为 0。
- 新增 `ReportCenterViewModel` 装载六个报表；查询间检查中断。
- 新增 UI 回归：报表工作台范围/比较切换（`FxmlLoadTest` 11 项）。

### 修改文件

生产：

- `src/main/resources/fxml/reports.fxml`（重写）
- `src/main/java/com/billing/ui/report/ReportCenterController.java`（新）
- `src/main/java/com/billing/ui/viewmodel/ReportCenterViewModel.java`（新）
- `src/main/java/com/billing/ui/FxBackgroundTasks.java`（可取消 Task）

测试：

- `src/test/java/com/billing/ui/FxmlLoadTest.java`（异步等待 + 范围/比较回归）

文档：

- `PHASE5_UI_UX_SPECIFICATION.md`（新）
- 需求/测试/残余状态更新
- 本日志

### 测试结果

- **全量 `mvn -B clean verify`：935 / 0 failures / 0 errors / 2 skipped；BUILD SUCCESS。**
- `FxmlLoadTest` 11 / 0 / 0 / 0；`AllButtonsSmokeTest` 1；`LayoutGeometryTest` 12；
  `DashboardAndReportUiTest` 9。

### 未解决 / 残余

1. 年度分类/账户/预算结构、成员×分类、预算归因、固定/弹性、储蓄率、时间分布 UI 未完成（P5-3）。
2. 报表导出/打印/PDF/图片未完成（P5-4）。
3. 视觉基线截图与人工视觉验收未完成。
4. 取消是协作式的，当前 JDBC 查询不保证立即中断；P5-5 优化。
5. 10 万笔性能未测。
6. 历史孤立导入记录、T12、版本/签名/安装器仍为残余。

### 下一步

- 提交 P5-2；
- P5-3：A–G 细节、年度结构、账户完整性、预算归因、更多下钻与 UI 状态；
- 不做 dist/tag/push。

---

## 2026-11-01 — P5-3 A–G 结构增强 + P5-4 导出/打印

### 已完成

- 年度报告 UI 增加年度支出/收入分类、年度账户资金流、年度预算执行表。
- 成员页增加“成员×分类（可见支出）”交叉表；服务层按授权交易在内存中分组，只读。
- 修复 `AuthorizedTxnRepository` 的枚举槽位绑定缺陷：单值筛选曾用 NULL 补槽，
  在 SQLite `IN (..., NULL)` + `IFNULL` 下会把收入/作废账单放进来；改为空字符串补槽并新增回归。
- 新增 `ReportPackage` 共享结果包；`ReportCenterViewModel` 返回该模型，导出服务不依赖 UI。
- 新增 `ReportExportService`：报表级 CSV（BOM/公式注入防护/不覆盖）、XLSX
  （总览/分类/成员/账户/预算/年度趋势多 Sheet、金额数字格式、冻结表头）。
- 工作台增加“导出 CSV/导出 Excel/打印”；导出使用当前 actor 装载的结果包并校验身份。
- 新增 `ReportPrintService`：JavaFX 一页式正式摘要打印；PDF 走系统 Print to PDF，不新增依赖。
- 新增 `ReportExportServiceTest`，覆盖 CSV BOM、XLSX Sheet/数值、不覆盖、公式注入；
  新增 `AuthorizedTxnFilterTest`，覆盖单状态/单类型筛选。

### 测试结果

- **全量 `mvn -B clean verify`：937 / 0 failures / 0 errors / 2 skipped；BUILD SUCCESS。**
- `ReportExportServiceTest` 1；`AuthorizedTxnFilterTest` 1；`ReportQueryServiceTest` 1；
  `FxmlLoadTest` 11；`LayoutGeometryTest` 12；`AllButtonsSmokeTest` 1。

### 未解决 / 残余

1. 固定/弹性支出、储蓄率、消费时间分布未实现。
2. 预算“超支归因”仍为基础行展示，未形成分类/成员/时间贡献分析。
3. 账户流 `periodComplete=false`，未做隐藏交易完整性布尔检查/期初期末。
4. 打印为单页摘要；多页分页/页码/页眉页脚/完整表格未完成；PDF 依赖系统打印。
5. 报表导出无明细 Sheet（账单明细仍走既有导出）。
6. 视觉基线截图/人工视觉验收、10 万笔性能未完成。
7. 历史孤立导入记录、T12、版本/签名/安装器仍为残余。

### 下一步

- 提交 P5-3/P5-4；
- P5-5：10 万笔性能、权限矩阵、完整回归、视觉验收；
- P5-6：2.1.0 版本统一、打包卫生、候选包/文档；
- 不覆盖 dist/tag/push。

---

## 2026-11-01 — P5-5 性能与安全初测

### 已完成

- 新增 `ReportPerformanceTest`（`@Tag("perf")`）：100,000 笔隔离数据，覆盖 summary/category/member/
  memberCategories/accountFlows/budget/annual/XLSX。
- 实机记录（Windows 10.0.26100，Ryzen 9 8945HX，Java 21）：
  - seed 100k = 10,807 ms；
  - summary 592 ms；category 583 ms；member 583 ms；memberCategories 1,199 ms；
  - accounts 1,012 ms；budget 4 ms；annual 3,327 ms；XLSX 547 ms；
  - 六报表串行约 7.2 s。
- 新增 `PHASE5_PERFORMANCE_REPORT.md`、`PHASE5_SECURITY_REPORT.md`。
- 账户/成员读取上限从 20,000 提升到 100,000，匹配基线；仍保留 `periodComplete=false`。

### 未解决 / 残余

1. 首屏 summary 592ms 未达到 500ms 目标；完整六报表 7.2s 偏长。
2. 年度报告重复查询多，是最大性能项。
3. 未测 JVM 堆/CPU/FX 帧时间；未做 10 万笔 UI 实际交互。
4. 账户流/成员×分类超过 100k 时没有截断标记。
5. 视觉基线截图/人工视觉验收未完成。
6. 历史孤立导入、T12、Mimosa partial 仍为残余。

### 下一步

- P5-6：2.1.0 版本统一、打包卫生、候选包、文档；不覆盖 dist/tag/push。

---

## 2026-11-01 — P5-6 2.1.0 候选发行

### 已完成

- POM/JAR/资源/EXE 版本统一为 `2.1.0`；JAR Manifest 与 `billing-version.properties` 实测 2.1.0。
- `tools/package/package.bat` 依赖复制改为 `-DincludeScope=runtime`，并拒绝 junit/opentest4j/apiguardian。
- 全量回归：**937 / 0 / 0 / 2**，BUILD SUCCESS。
- 在 `%TEMP%\Billing-2.1.0-Release-Candidate-20261101\dist\Billing` 构建 app-image 候选；
  未替换正式 dist、未创建/移动 tag、未 push。
- 候选：190 文件、189 项 SHA256SUMS、31 个运行 JAR、94 MB，无测试依赖。
- EXE `0bb30c47…`、JAR `d7be8a8c…`、CFG `b8e92744…`。
- 隔离启动：Billing 2.1.0 / schema v2；建库、体检 20/34/8/2、自动备份、正常关闭；error.log 0 字节。
- 文档：README/PACKAGING/PROJECT_STATUS/CHANGELOG/ROADMAP/使用说明/Release Notes/Acceptance 更新。

### 未解决 / 残余

1. 正式 dist 未替换，正式 tag 未创建，未 push（等待用户批准）。
2. EXE 未签名；无安装器/自动更新。
3. P5-3/P5-4/P5-5 未满足的最终验收条件仍在：[验收报告](PHASE5_ACCEPTANCE_REPORT.md)。
4. 历史孤立导入、T12、Mimosa partial、视觉基线/人工验收仍在。
5. 候选包启动只验证到窗口打开/关闭；未做 2.1.0 完整人工登录/记账/恢复流程（源码/测试覆盖已有，但未以候选包实走）。

### 下一步

- 等待用户批准：接受残余并发布候选，或继续补齐 P5-3/P5-4/P5-5 后再发行。
- 未获批准前不覆盖 dist、不创建正式 tag、不 push。

---

## 模板（后续阶段追加）

```markdown
## YYYY-MM-DD — P5-N
### 基线
### 已完成
### 修改文件
### 测试结果
### 未解决 / 残余
### 下一步
```

---

## 2026-11-01 — H0–H8 最终加固

### 基线

- 分支 `phase5-professional-reports`，开工 HEAD `47821ff`。
- Phase 4 标签、正式 dist、旧候选未修改。

### 已完成

- H0：`PHASE5_REMAINING_GAP_REGISTER.md`。
- H1：历史导入授权诊断/修复、4 项测试、文档。
- H2：固定/弹性、储蓄率、时间分布、预算归因、periodComplete、3 项测试。
- H3：授权明细 Sheet、多页 A4、页眉页脚/页码/续页表头、打印预览；PDF 评估。
- H4：1K/10K/100K 矩阵、懒加载、缓存键、2 项缓存测试。
- H5：89 张真实 Stage 截图、视觉修复、文档。
- H6：候选 JAR 33/33 业务链、真实窗口登录页冒烟、独立第二套 initdb/check。
- H7：950/0/0/2、独立克隆 950/0/0/2、105 XML、109 安全用例。
- H8：最终候选 `%TEMP%\Billing-2.1.0-Final-Candidate`（187 文件/186 SHA/94MB），
  启动/关闭/CLI 体检通过，最终状态 B。

### 最终候选

- HEAD `26b67ce8eb9a6482fc0e8f9ba3b2059635f04697`。
- EXE `0bb30c47…`；JAR `c2c0b1ff…`；CFG `b8e92744…`；NotSigned。

### 残余

PDF 驱动级验证、H6 完整 GUI 33 步、H5 失败/NO_PERMISSION 视觉态、T12、Mimosa partial、
正式 dist/tag/push 授权。详见 `BILLING_V2_PHASE5_FINAL_COMPLETION_REPORT.md`。
