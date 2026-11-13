# Git Hook 正式替换安装记录

日期：2026-11-13  
授权：`APPROVE_HOOK_REPLACEMENT=YES`（V7.2）  
范围：仅 `.git/hooks/pre-commit` 及本地备份。

## 1. 替换前

- HEAD：`20a3a48`
- 原 Hook SHA-256：`373de4fe47d1011889b3b282c2fdb27901bb7692f7e976d49d178594c4693f2a`
- 独立备份 1：`build/security-hook-backup/pre-commit.mimosa-373de4fe`
- 独立备份 2（安装脚本）：`.git/billing-security-hook-backup/20261113-212251/pre-commit`
- 两份备份 SHA-256 一致。

## 2. 安装

```powershell
powershell -NoProfile -ExecutionPolicy Bypass `
  -File tools/security/Install-BillingSecurityHook.ps1 `
  -Repo . -Apply -ApproveToken I_APPROVE_G0_SECURITY_HOOK_REPLACEMENT
```

- 首次安装 Hook SHA-256：`9c0e1771ea0b6c5d7c6d604e4a0dc43723b6a9afc28edbe44b7a77a61e1f334d`
- 安装时间：2026-11-13T21:22:51+08:00
- 首次安装回执：`.git/billing-security-hook-backup/20261113-212251/INSTALL_RECEIPT.txt`

### 2.1 类路径感知升级（当前）

首次安装后，真实 Java 提交暴露了 R7SqlCheck 需要项目 classpath 的问题。新增：

- `tools/security/Prepare-SecurityGate.ps1`：编译/生成
  `build/security-classpath.txt`；
- 新 Hook 自动读取该文件；缺失时 fail-closed 并提示运行准备脚本。

重新安装：

```powershell
powershell -File tools/security/Prepare-SecurityGate.ps1
powershell -File tools/security/Install-BillingSecurityHook.ps1 -Repo . -Apply `
  -ApproveToken I_APPROVE_G0_SECURITY_HOOK_REPLACEMENT
```

- 当前 Hook SHA-256：`3d0098ac7ee87f78778348abac054ff0310f6adb6ded8f2a5fa564bce3a47320`
- 中间 Hook 备份：`.git/billing-security-hook-backup/20261113-213812/pre-commit`
  （`9c0e1771...`）
- Mimosa 原 Hook 备份仍为 `.git/billing-security-hook-backup/20261113-212251/pre-commit`
  （`373de4fe...`）
- 当前真实提交：`b99da8b`，输出 `BSG_OK staged=9 java=2 sqlSinks=0`
- 证据：`evidence/security-refactor/hook-install-20261113-213812/`

## 3. 真实仓库只读冒烟

```text
node tools/security/BillingSecurityGate.mjs --repo .
BSG_OK staged=0 java=0
```

无提交、无源码修改。

### 3.1 首次真实提交（新 Hook 实际调用）

```text
git commit -m "chore(security): install Billing security hook with verified rollback"
BSG_OK staged=1 java=0
[feature/trade-fusion-p4-r1-closure 7070d16] ...
```

该提交未使用 `--no-verify`、`core.hooksPath` 或任何绕过方式。

### 3.2 安装后失败关闭复核

```text
node tools/security/Test-BillingSecurityHookReplacement.mjs
HOOK_REPLACEMENT_CONTROLS_VERIFIED realRepoHookUnchanged=true
realHookHash=9c0e1771...
```

SQL 注入、弱加密、符号链接、工具缺失、不完整输出、Hook 损坏均拒绝；
备份/恢复与全新 checkout（空格+中文）通过。

### 3.3 证据

`evidence/security-refactor/hook-install-20261113-212251/`：

- `INSTALL_LOG.txt`、`REAL_SMOKE.txt`、`FIRST_REAL_COMMIT.txt`
- `POST_INSTALL_CONTROLS.txt`、`INSTALL_RECEIPT.txt`
- `SHA256SUMS.txt`（旧/新 Hook、安装/回滚脚本、gate、SQL 检查、规则）
- `ROLLBACK.txt`

## 4. 临时仓库验证（安装前已完成）

`HOOK_REPLACEMENT_CONTROLS_VERIFIED`：

- 安装/正常提交通过；
- SQL 注入、弱加密、符号链接拒绝；
- 工具缺失、SQL 输出不完整、Hook 自身损坏均拒绝；
- 旧 Hook 备份/恢复 SHA 一致；
- 全新 checkout（空格+中文路径）安全通过、注入拒绝；
- 真实仓库 Hook 在临时测试中未变。

证据：`evidence/security-refactor/hook-replacement-20261113T130258/`。

## 5. 回滚

```powershell
powershell -NoProfile -ExecutionPolicy Bypass `
  -File tools/security/Uninstall-BillingSecurityHook.ps1 `
  -Repo "C:\Users\L.L\Desktop\billing" `
  -BackupDir "C:\Users\L.L\Desktop\billing\.git\billing-security-hook-backup\20261113-212251"
```

回滚到 Mimosa 原 Hook 后校验 SHA-256 =
`373de4fe47d1011889b3b282c2fdb27901bb7692f7e976d49d178594c4693f2a`。
当前 Hook 为 `3d0098ac...`；中间版本 `9c0e1771...` 备份在 `20261113-213812`。

## 6. 状态边界

- Hook 已替换；普通提交由 `BillingSecurityGate.mjs` 检查。
- **G0-1 仍 BLOCKED**；本替换不把旧 G0-1 改写为 PASS。
- **Gate 0 仍 BLOCKED**；产品仍 INCOMPLETE。
- 未接真实账本/敏感 Service/正式迁移；未改 Schema V17/发行物。
- 新 Hook 只扫 staged Java；非 Java/配置/二进制仍是已知边界。
