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
