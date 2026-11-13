# G0-2 符号链接管理员执行手册

日期：2026-11-13
测试源码：`src/test/java/com/billing/backup/BackupPathMigrationReconciliationTest.java`
测试类：`com.billing.backup.BackupPathMigrationReconciliationTest`
方法：
- `t12ExternalSymbolicLinkWithMatchingShaIsRejected`
- `t12InternalSymbolicLinkWithMatchingShaIsRejected`

## 1. 当前事实（非管理员实测）

```text
whoami /priv  → 无 SeCreateSymbolicLinkPrivilege
elevated      → no
mvn -o -B -Dtest='...#t12External...+#t12Internal...' test
→ Tests run: 2, Failures: 0, Errors: 0, Skipped: 2 / BUILD SUCCESS
```

跳过发生在 `createSymbolicLinkOrSkip`：`Files.createSymbolicLink` 抛
`IOException/UnsupportedOperationException/SecurityException` 时用 JUnit Assumptions 跳过。
这是运行环境权限缺失，不是测试通过。

## 2. 管理员操作步骤（用户执行，不由 ZCode 自动提权）

1. 由用户打开“管理员 PowerShell”（右键 → 以管理员身份运行）。
2. 验证特权：

```powershell
whoami /priv | findstr /i SeCreateSymbolicLinkPrivilege
```

必须看到 `Enabled`。若显示 `Disabled`，说明当前令牌未启用该特权；若完全不存在，需由用户决定是否启用 Windows 开发者模式或调整本地安全策略。**ZCode 不修改系统策略。**
3. 进入仓库并运行专用脚本（脚本不自提权，权限不足会拒绝）：

```powershell
cd C:\Users\L.L\Desktop\billing
powershell -NoProfile -ExecutionPolicy Bypass -File tools\trade\Invoke-G02SymlinkTests.ps1 -Run
```

脚本等价命令：

```powershell
mvn -o -B -Dtest="com.billing.backup.BackupPathMigrationReconciliationTest#t12ExternalSymbolicLinkWithMatchingShaIsRejected+t12InternalSymbolicLinkWithMatchingShaIsRejected" test
```

4. 保存脚本输出到 `build/g02-symlink/G02_EVIDENCE.txt`，并归档 surefire 报告。
5. 用接收脚本复核原始结果（不会执行测试，不会提权）：

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File tools\trade\Accept-G02Evidence.ps1 `
  -SurefireXml target\surefire-reports\TEST-com.billing.backup.BackupPathMigrationReconciliationTest.xml `
  -RunLog build\g02-symlink\G02_EVIDENCE.txt `
  -MavenLog build\g02-symlink\mvn-g02.txt
```

`-MavenLog` 为新增参数：助手摘要含 `elevated=True`/`mavenExit=0`，原始 Maven
日志含 `BUILD SUCCESS` 与 `Tests run: 2, Failures: 0, Errors: 0, Skipped: 0`，
两者必须一致。

**2026-11-13 管理员已执行并通过**：`elevated=True`、`Tests run: 2,
Failures: 0, Errors: 0, Skipped: 0`，接收器输出 `G02_PASS`；证据归档
`evidence/gate0/g02-pass-20261113-1907/`（含 SHA256SUMS）。
助手文件记录 `privilegePresent=True privilegeEnabled=False`，但 `elevated=True`
且原始测试零跳过，接收器按实际执行与原始证据判定 PASS；不因
`privilegeEnabled=False` 否定零跳过通过。**G0-2 PASS 不等于 Gate 0 PASS。**

只有输出 `G02_PASS`（tests=2、skipped=0、failures=0、errors=0、两个方法名齐全、
日志含 `elevated=True` 或 `privilegeEnabled=True`、`Tests run: 2, Failures: 0,
Errors: 0, Skipped: 0`、BUILD SUCCESS 且无 Assumption failed）才可更新 G0-2 状态。
当前非管理员实测输出 `G02_REJECTED`（skipped=2），已归档为反向验证。

> 接收脚本强制要求 `-RunLog`，且不再仅凭 `BUILD SUCCESS` 通过；必须同时证明
> 管理员/特权上下文与 2/0/0/0 的 surefire 摘要。原始 Maven 日志不含脚本输出
> 标记时会被拒绝，请传 `Invoke-G02SymlinkTests.ps1 -Run` 保存的
> `build/g02-symlink/G02_EVIDENCE.txt`（或含同样标记的日志）。

## 3. 隔离目录检查

测试使用：
- JUnit `@TempDir`（系统临时目录下的独立目录）
- `TempDb.paths(temp)` → `<temp>/prog` 与 `<temp>/fallback`
- 合成备份文件与合成账本；不读取 `%LOCALAPPDATA%\Billing`、`data/billing.db`、
  `dist/Billing`、`release-personal/Billing`。

执行前后检查：

```powershell
Get-ChildItem "$env:LOCALAPPDATA\Billing" -ErrorAction SilentlyContinue |
  Select-Object FullName,LastWriteTime,Length
git status --short
```

测试不应改变上述路径的内容或时间戳；`git status` 不应出现测试新增文件。
不创建持久符号链接；JUnit 临时目录在测试结束后删除。

## 4. 通过/失败判定

| 结果 | 判定 |
|---|---|
| `Tests run: 2, Failures: 0, Errors: 0, Skipped: 0`，脚本输出 `G02_PASS` | **PASS（G0-2 项）** |
| 任一 `Skipped` | **NOT_VERIFIED**；检查特权，不要改测试或删除 Assumptions |
| 任一 failure/error | **FAIL**；保留 surefire 与 Maven 日志，按缺陷流程修复后重跑 |
| 脚本退出码 3 / `REFUSED_NOT_PRIVILEGED` | 未执行；回到步骤 1 |

只有两项都真实执行并满足断言，才可把 G0-2 标记 PASS；管理员执行本身不改变 Gate 0 其他项。

## 5. 失败回滚

- 测试只写临时目录，失败时无需回滚业务数据。
- 若临时目录残留，删除 `%TEMP%` 下对应 JUnit 临时目录即可；不要删除真实 `%LOCALAPPDATA%\Billing`。
- 不使用 `git reset --hard`、`git clean` 或改写测试来“通过”。
