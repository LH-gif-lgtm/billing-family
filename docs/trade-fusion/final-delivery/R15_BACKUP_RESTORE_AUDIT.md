# R15 备份恢复隔离验收（正式实现，临时账本）

2026-11-13，HEAD `a633493`，仅运行正式实现测试；每例使用 JUnit 临时目录（`junit-*`），未触碰真实账本。

## 执行

```text
mvn -B -Dtest='com.billing.backup.*Test' test
Tests run: 65, Failures: 0, Errors: 0, Skipped: 2
BUILD SUCCESS
```

| 测试类 | 数量 | 覆盖 |
|---|---|---|
| BackupRestoreTest | 19 | 备份/恢复/确认/失败登记 |
| BackupPathMigrationReconciliationTest | 24（2 skip） | 路径迁移、对账、符号链接拒绝 |
| PathBoundarySecurityTest | 10 | 路径穿越/边界逃逸 |
| DbSnapshotTest / ConcurrencyTest | 7 | 快照与并发 |
| RestoreAuditAttributionTest | 4 | 恢复审计归因 |
| RestoreOwnershipIsolationTest | 1 | 跨用户所有权隔离 |

## 跳过项

2 项符号链接用例因本机无 `SeCreateSymbolicLinkPrivilege` 跳过（G0-2 仍 BLOCKED）。最小人工验证：

1. 管理员 PowerShell（不修改系统策略）打开仓库；
2. `mvn -B -Dtest=com.billing.backup.BackupPathMigrationReconciliationTest test`；
3. 确认两项符号链接断言执行（非 skip）且 BUILD SUCCESS；
4. 记录输出与 Git SHA。

## 结论

正式备份/恢复核心链（备份完整性、损坏/不兼容拒绝、路径穿越、恢复审计、所有权隔离、失败回滚）在临时账本上通过；
符号链接真实环境验收仍 NOT_VERIFIED。不得将本结果称为 MSI 安装验收或用户真实账本验收。
