# R12-07d 候选来源核对报告

日期：2026-11-13
分支：`feature/trade-fusion-p4-r1-closure`
仓库 HEAD：`2979b79`（核对时）
候选：`build/r12-rc/app-image/BillingRC`（构建时间 2026-11-12T20:04:30+08:00）

## 命令与结果

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File tools/release/Verify-RcProvenance.ps1 -CandidateRoot build/r12-rc
# exit 0
```

| 检查 | 结果 |
|---|---|
| 候选构建时间对应的源码提交 | `b8df559`（由 `builtAt` 推导） |
| `b8df559..HEAD` 的 `src/main` + `pom.xml` 差异 | UNCHANGED |
| 正式源码工作区（`src/main`、`pom.xml`） | CLEAN |
| `app/billing.jar` SHA256 | `56d76fc4…1e87` |
| `com/billing/Launcher.class` | PASS |
| 内置运行时（`runtime/bin/server/jvm.dll`，75 MB） | PASS |
| JavaFX base/graphics/controls、sqlite-jdbc | PASS |
| `SHA256SUMS.txt` 219 项 | 0 失败 |
| 结论 | `RC_PROVENANCE_VERIFIED` |

证据原文：`evidence/r12-rc/RC_PROVENANCE.txt`。

## 证明范围

- 当前候选包内的正式 `billing.jar` 与仓库正式源码（`src/main`、`pom.xml`）一致；
  候选不是用旧源码打包后冒充新版本。
- 候选包完整性（哈希清单、启动类、运行时、关键依赖）可复核。

## 未证明 / 限制

- 本次候选的 `MANIFEST.txt` 由旧版构建脚本生成，未记录 `sourceCommit` 与 `inputJarSha256`；
  来源提交由构建时间推导。`Verify-RcProvenance.ps1` 已支持直接读取这两个字段，
  `Build-RcCandidate.ps1` 已改为在后续构建中写入。
- 源码一致不等于安装器验收：`INSTALLER_BUILT` / `INSTALL_LIFECYCLE_VERIFIED` 仍为
  NOT_VERIFIED（本机无 WiX）。
- 未重新执行正式全量测试；正式源码自上一次 1297/0/0/21 全量后无 `src/main`/`pom.xml` 变更。
