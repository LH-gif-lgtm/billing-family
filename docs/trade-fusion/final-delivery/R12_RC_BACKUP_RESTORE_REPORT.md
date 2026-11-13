# R12-07g 候选级备份/恢复安全报告

日期：2026-11-13
候选：`build/r12-rc/app-image/BillingRC`（sourceCommit `7ba77b8`）
隔离沙箱：`build/r12-rc/backup-sandbox`（仅当前用户 ACL）

## 命令与结果

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File tools/release/Test-RcBackupRestore.ps1
# exit 0
```

| 步骤 | 结果 |
|---|---|
| `seed-demo --force` | exit 0；145 账单 / 4 账户 / 3 成员 / 66 分类 |
| `backup` | exit 0；`backup_2026-11-13_132742_MANUAL.db`，1,409,024 字节 |
| 将备份文件覆盖为 4 KB 损坏内容后 `restore` | exit 2；**拒绝恢复** |
| 拒绝后账本统计 | 145 账单不变；`check` exit 0 |
| 恢复原始备份后 `restore`（输入「恢复」） | exit 0 |
| 恢复后统计 | 145 账单不变；`check` exit 0；数据库 1,409,024 字节 |
| 结论 | `CANDIDATE_BACKUP_RESTORE_TESTED` |

证据原文：`evidence/r12-rc/BACKUP_RESTORE_VERIFICATION.txt`。

## 证明范围

- 候选包内的正式 CLI/备份服务能生成一致性快照；损坏备份被拒绝且原账本保持可用。
- 有效备份可完成恢复，恢复后业务统计与完整性检查一致。
- 源数据为合成数据；沙箱 ACL 仅当前用户可访问。

## 未证明 / 限制

- 未通过图形界面执行备份/恢复（CLI 与界面共用服务，但 UI 操作未自动化）。
- 未覆盖：磁盘满、权限拒绝、进程中断、恢复中途失败回滚、跨用户隔离。
  上述由 R15-01 正式套件在模块层覆盖，不能与本候选级证据互相替代。
- 不是 MSI 安装器验收，也不是真实账本/真实 MDB 迁移验收。
