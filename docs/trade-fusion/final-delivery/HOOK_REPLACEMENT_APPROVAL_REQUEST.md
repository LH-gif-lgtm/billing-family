# Git Hook 替换验证与审批请求

日期：2026-11-13  
状态：**APPROVED_AND_INSTALLED（V7.2）**。  
真实 `.git/hooks/pre-commit` 已替换；旧 Mimosa Hook 已备份，可回滚。  
安装记录：`HOOK_REPLACEMENT_INSTALL_RECORD.md`；证据
`evidence/security-refactor/hook-install-20261113-212251/`。

## 1. 变更范围（批准后才会实施）

- 仅替换仓库 `.git/hooks/pre-commit`（新 hook 调用
  `tools/security/BillingSecurityGate.mjs`）。
- 旧 hook 备份到 `.git/billing-security-hook-backup/<timestamp>/pre-commit`；
  记录 SHA-256。
- 不修改源码、Schema、真实账本、正式发行目录或 Mimosa 原始证据。
- 不删除旧 hook 备份，不绕过原 Git Hook 的历史。

## 2. 脚本

| 用途 | 脚本 |
|---|---|
| 安装 | `tools/security/Install-BillingSecurityHook.ps1` |
| 回滚 | `tools/security/Uninstall-BillingSecurityHook.ps1` |
| 门禁 | `tools/security/BillingSecurityGate.mjs` |
| SQL 检查 | `tools/security/R7SqlCheck.java` |
| 本地规则 | `tools/security/semgrep/java-security.yml` |
| 验证 | `tools/security/Test-BillingSecurityHookReplacement.mjs` |

安装（批准后）：

```powershell
powershell -NoProfile -ExecutionPolicy Bypass `
  -File tools/security/Install-BillingSecurityHook.ps1 `
  -Repo <repo> -Apply -ApproveToken I_APPROVE_G0_SECURITY_HOOK_REPLACEMENT
```

回滚：

```powershell
powershell -NoProfile -ExecutionPolicy Bypass `
  -File tools/security/Uninstall-BillingSecurityHook.ps1 `
  -Repo <repo> -BackupDir <receipt.backupDir>
```

安装脚本默认 dry-run；无批准 token 不修改 hook。

## 3. 临时仓库验证结果

命令：

```powershell
node tools/security/Test-BillingSecurityHookReplacement.mjs
```

实测：

```text
hook install: PASS; old hook backed up
normal commit: accepted
SQL injection: denied; HEAD unchanged
weak crypto: denied; HEAD unchanged
symlink: denied; HEAD unchanged
tool missing: denied; HEAD unchanged
incomplete SQL output: denied; HEAD unchanged
corrupt hook: denied; HEAD unchanged
hook rollback: PASS; old hook hash restored
fresh checkout spaces/Chinese: safe accepted; unsafe denied
HOOK_REPLACEMENT_CONTROLS_VERIFIED realRepoHookUnchanged=true
```

覆盖：

- 新 Hook 安装；
- 正常提交通过；
- SQL 注入拒绝；
- 弱加密拒绝；
- 符号链接拒绝；
- 安全工具缺失拒绝（fail-closed）；
- 不完整 SQL 输出拒绝（coverage incomplete）；
- Hook 自身损坏拒绝；
- 旧 Hook 备份与恢复（SHA-256 一致）；
- Windows 路径含空格/中文的全新 clone：安全提交通过、SQL 注入拒绝；
- 全新 checkout 使用仓库内 `tools/security`，不依赖用户工作区未跟踪文件；
- 真实仓库 hook 哈希前后不变。

证据：

- `evidence/security-refactor/hook-replacement-20261113T130258/TEST_LOG.txt`
- 同目录 `SHA256SUMS.txt`（门禁、SQL 检查、规则、安装/回滚/验证脚本）

## 4. 已知边界

- 新 Hook 只扫描 staged Java；非 Java 配置/二进制不在静态规则范围
  （路径/符号链接仍检查）。
- 本地 Semgrep 规则有限；R7SqlCheck 不是完整污点分析。
- 依赖 CVE 仍由独立清单/策略控制，正式 CVE 扫描需联网 CI。
- 新证据没有 Mimosa sealed ledger 的同等不可覆盖性。
- 因此 Hook 替换只解决“提交前门禁的独立性与可维护性”，不把 G0-1
  自动变成 PASS。

## 5. 审批结果

```text
APPROVE_HOOK_REPLACEMENT = YES
范围：仅 .git/hooks/pre-commit；保留备份；可回滚；不触碰真实数据/发行物。
```

- 已安装新 Hook：SHA-256 `9c0e1771...`
- 旧 Mimosa Hook：`373de4fe...`，双备份
- 首次真实提交：`7070d16`，输出 `BSG_OK staged=1 java=0`
- 安装后失败关闭复核：`HOOK_REPLACEMENT_CONTROLS_VERIFIED`
- 回滚脚本与命令见 `HOOK_REPLACEMENT_INSTALL_RECORD.md`

**Hook 替换不等于 G0-1 PASS，也不等于 Gate 0 PASS。**
