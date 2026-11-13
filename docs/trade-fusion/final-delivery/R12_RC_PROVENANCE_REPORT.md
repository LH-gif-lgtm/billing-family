# R12-07d 候选来源核对报告

日期：2026-11-13
分支：`feature/trade-fusion-p4-r1-closure`
仓库 HEAD：`7ba77b8`（重建时）
候选：`build/r12-rc/app-image/BillingRC`（构建时间 2026-11-13T12:59:52+08:00）

## 命令与结果

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File tools/release/Verify-RcProvenance.ps1 -CandidateRoot build/r12-rc
# exit 0
```

| 检查 | 结果 |
|---|---|
| `MANIFEST.sourceCommit` | `7ba77b8`（与仓库 HEAD 相同） |
| `MANIFEST.inputJarSha256` | `f97d886b…5d51`（与 app jar 相同） |
| `sourceCommit..HEAD` 的 `src/main` + `pom.xml` 差异 | UNCHANGED |
| 正式源码工作区（`src/main`、`pom.xml`） | CLEAN |
| `app/billing.jar` SHA256 | `f97d886b…5d51` |
| `com/billing/Launcher.class` | PASS |
| 内置运行时（`runtime/bin/server/jvm.dll`，75 MB） | PASS |
| JavaFX base/graphics/controls、sqlite-jdbc | PASS |
| `SHA256SUMS.txt` 219 项 | 0 失败 |
| 结论 | `RC_PROVENANCE_VERIFIED` |

证据原文：`evidence/r12-rc/RC_PROVENANCE.txt`、`evidence/r12-rc/MANIFEST.txt`。

## 证明范围

- 当前候选包内的正式 `billing.jar` 与仓库正式源码（`src/main`、`pom.xml`）一致；
  构建清单记录了源码提交与输入 jar 哈希，可复核。
- 候选包完整性（哈希清单、启动类、运行时、关键依赖）已校验。

## 未证明 / 限制

- 本次重建使用 `-SkipTests`；正式源码自上一次 1297/0/0/21 全量后无
  `src/main`/`pom.xml` 变更（来源核对结果为 UNCHANGED）。这不等于本轮重新执行了全量测试。
- 源码一致不等于安装器验收：`INSTALLER_BUILT` / `INSTALL_LIFECYCLE_VERIFIED` 仍为
  NOT_VERIFIED（本机无 WiX）。
