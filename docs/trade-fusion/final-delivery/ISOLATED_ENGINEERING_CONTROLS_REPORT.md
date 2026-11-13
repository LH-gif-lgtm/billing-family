# 隔离工程安全控制验证报告

日期：2026-11-13  
脚本：`tools/trade/Test-IsolatedEngineeringControls.ps1`  
结果：**`ISOLATED_ENGINEERING_CONTROLS_VERIFIED`**（exit 0）  
证据：`evidence/isolated-controls/20261113-181458/`（最终运行；`20261113-180544/`、`20261113-181026/` 为同套控制的先前运行）

## 1. 边界声明

本套控制是**隔离开发验证**，不是 Gate 0 通过，也不是发行批准：

- 不输出、也不代表 `G0_PASS`；
- 不输出、也不代表 `RELEASE_APPROVED`；
- G0-1 仍 **BLOCKED**；G0-2 仍 **NOT_VERIFIED**；
- 未接入正式敏感 Service/Repository；
- 未读取真实账本、`%LOCALAPPDATA%\Billing`、`data/billing.db` 或真实小管家 MDB；
- 未修改厂商 Mimosa 密封规则，未绕过原 Git Hook。

脚本明确打印：

```text
notice=This suite does not close G0-1/G0-2 and does not approve release.
result=ISOLATED_ENGINEERING_CONTROLS_VERIFIED
note=This result is not G0_PASS and not RELEASE_APPROVED.
```

## 2. 控制项与实测

| # | 控制 | 命令/测试 | 实测结果 | 判定 |
|---|---|---|---|---|
| 1 | Java IR enforce 跨文件污点 | `Repro-G01-JavaFlow.ps1` | sink 2 high（exit 2）；`G01_PIPELINE_REPRODUCED` | PASS |
| 2 | SQL 参数绑定负例 | 同一复现的 `SafeRepository` / 白名单 | safe=0、whitelist=0 | PASS |
| 3 | 敏感读取权限负例 | `ContractPermissionTest` + `VoucherSecurityTest` | 22 tests / 0 skip / 0 fail（含模块、仓库、成本、导出） | PASS |
| 4 | 成本与导出权限 | `ContractPermissionTest` + `VoucherSecurityTest` + `ReportGatewayTest` | 同上；COST/EXPORT 负例通过 | PASS |
| 5 | 仓库隔离 | `AppPathsProductionTest` + 真实账本元数据 | 42 tests / 0 skip；真实账本 ticks/length 不变 | PASS |
| 6 | 同会话撤权 | `RoleChangeSessionSecurityTest` + 集成撤权用例 | 9 项正式 + 集成撤权用例全部通过 | PASS |
| 7 | 路径安全 | `PathBoundarySecurityTest` | 10 tests / 0 skip | PASS |
| 8 | 备份恢复 | `BackupRestoreTest` | 19 tests / 0 skip（损坏拒绝、回滚、残留恢复） | PASS |
| 9 | 修改文件/调用链审查 | `git diff` + Mimosa 单文件扫描 + PowerShell 语法/危险模式 | 26 个变更条目；0 个新增 Java 高危；0 个受保护路径越界；2 个 PowerShell 检查 0 问题 | PASS |
| 10 | G0-2 符号链接状态 | `BackupPathMigrationReconciliationTest` | 该次隔离运行 24 tests / 2 skipped / 0 fail | **该次运行 NOT_VERIFIED**；管理员后续真实执行 2/0/0/0，接收器 `G02_PASS`（见 `evidence/gate0/g02-pass-20261113-1907/`） |

汇总：

```text
modernExit=0 tests=22 skipped=0 failures=0 errors=0
formalExit=0 tests=42 skipped=0 failures=0 errors=0
g02Exit=0 tests=24 skipped=2 failures=0 errors=0
realLedgerMetadataUnchanged=True
changedJavaScanned=0 changedJavaHigh=0
protectedPathProblems=0
```

## 3. 证据文件

| 文件 | 内容 |
|---|---|
| `CONTROLS_SUMMARY.txt` | 逐项控制结果与最终判定 |
| `CONTROLS_SUMMARY.json` | 机器可读汇总 |
| `java-ir-enforce.txt` | Java 合成样例的 deep/sealed/IR enforce 输出 |
| `modern-permission-cost-export.log` | 22 项权限/成本/导出测试 |
| `formal-isolation-session-path-backup.log` | 42 项隔离/撤权/路径/备份测试 |
| `g02-symlink.log` | 24 项，2 项符号链接跳过（G0-2 仍 NOT_VERIFIED） |
| `changed-files.txt` | 本轮变更清单 |
| `real-ledger-metadata.txt` | 真实账本仅元数据（未读写内容）前后对比 |

## 4. 修改文件/调用链审查说明

- 本轮产品/脚本变更未涉及 `src/main`、`pom.xml`、`dist/`、`release-personal/`、
  `data/`；
- 3 个 R6/R7 遗留修改保持原样，未被本套控制修改或提交：
  `TradeGuiE2ETest.java`、`native-save-picker.ps1`、`R6CallGraph.java`；
- 变更的 PowerShell 脚本通过语法解析和危险模式检查（无
  `Invoke-Expression`、`iex`、`DownloadString`、`FromBase64String`、
  `-Verb RunAs`）；
- Java 跨文件调用链由控制 1 的 enforce 正负例覆盖；本轮无新增 Java 源文件，
  所以 `changedJavaScanned=0` 是事实，不是“未检查”；
- 仓库隔离由控制 5 的 `AppPathsProductionTest` 和真实账本元数据前后对比覆盖。

## 5. 判定

```text
ISOLATED_ENGINEERING_CONTROLS_VERIFIED
```

该判定只表示上述隔离控制真实执行并通过；不表示：

- 封印扫描已覆盖 Java 路径分析（G0-1 仍 BLOCKED）；
- G0-2 符号链接已通过（该次非管理员运行 2 项仍 skip；管理员后续独立运行已
  2/0/0/0 并 `G02_PASS`，见 `evidence/gate0/g02-pass-20261113-1907/`）；
- MSI 安装/升级/卸载已验收；
- 真实 MDB 迁移、财务政策或发行已批准。

## 6. 复跑

```powershell
powershell -NoProfile -ExecutionPolicy Bypass `
  -File tools/trade/Test-IsolatedEngineeringControls.ps1
```

成功输出 `result=ISOLATED_ENGINEERING_CONTROLS_VERIFIED` 且 exit 0；
任一强制控制失败则 `ISOLATED_ENGINEERING_CONTROLS_FAILED` 且 exit 1。
