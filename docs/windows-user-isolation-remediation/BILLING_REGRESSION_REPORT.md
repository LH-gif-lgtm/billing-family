# Billing 2.1.0 回归报告（V1.0）

- 日期：2026-11-03
- 分支：`security/windows-user-isolation-v1`
- 结论：**992 tests / 0 failures / 0 errors / 2 skipped，BUILD SUCCESS**；既有业务行为未被隔离改动破坏。

---

## 1. 全量结果

```
mvn -B test
Tests run: 992, Failures: 0, Errors: 0, Skipped: 2
BUILD SUCCESS（03:01 min）
```

- 基线为 970/0/0/2；本次新增 22 个隔离测试（路径 4、守卫 9、真实 ACL/JNA 3、
  CLI 锁 1、受控迁移 1、恢复所有权 1、所有权 3，及测试夹具）。
- 2 个 Skipped 为历史 T12 符号链接测试（Windows 权限），保持原状，未改为 PASS。

## 2. 覆盖确认（对照任务第十一条清单）

| 能力 | 状态 |
| --- | --- |
| 登录/PIN、家庭成员、ADMIN/MEMBER/GUEST | 既有安全测试全绿（FamilySecurityTest、SessionRaceSecurityTest、RoleChangeSessionSecurityTest 等） |
| 收入/支出/编辑/转账/作废/撤销作废 | TransactionServiceTest、StatsReportTest 全绿 |
| 搜索、报表、CSV/XLSX、PDF | ReportQueryServiceTest、ExportActorBindingTest、F2 PDF 链路全绿 |
| 预算/固定账单/储蓄目标 | BudgetServiceTest、Recurring 相关全绿 |
| FAMILY/PERSONAL/PRIVATE、TXN 授权/撤销/二次验证 | TxnAuthorizationChainTest、CategoryAuthorizationTest、PrivilegedGuardNegativeTest 全绿 |
| 备份/恢复 | BackupRestoreTest、RestoreAuditAttributionTest、PathBoundarySecurityTest 全绿；恢复新增所有权校验后原流程不变 |
| CLI 体检 | `BillingCli check` 实测通过（结构指纹一致、体检通过） |
| 数据库结构 | 未改 Schema；MigratorTest、SeedDataTest 全绿 |

## 3. 过程中的两次真实失败与修复（非掩盖）

| 现象 | 根因 | 处置 |
| --- | --- | --- |
| `AppLaunchTest` 挂起（10 分钟） | 隔离失败路径弹 Swing 对话框，无人值守冒烟无人可点 | 冒烟模式直接以退出码 5 结束 |
| 首轮全量 2 Errors | `%TEMP%` 广 ACL（沙箱授予其他标准用户 Modify）被恢复路径的重复 ACL 扫描拒绝——**守卫行为正确** | 收敛职责：目录级 ACL 归启动守卫整树校验；恢复只保留文件 owner + 备份内部标记校验。非放宽生产检查 |

## 4. 结论

隔离整改未引入任何既有功能回归；新增校验在合法路径下对正常备份/恢复/CLI/GUI
全链透明。可以进入最终安全验收（受双用户 BLOCKED 约束，见 FINAL_SECURITY_ACCEPTANCE）。
