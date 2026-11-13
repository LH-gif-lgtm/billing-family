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

- 新 Hook SHA-256：`9c0e1771ea0b6c5d7c6d604e4a0dc43723b6a9afc28edbe44b7a77a61e1f334d`
- 安装时间：2026-11-13T21:22:51+08:00
- 安装回执：`.git/billing-security-hook-backup/20261113-212251/INSTALL_RECEIPT.txt`

## 3. 真实仓库只读冒烟

```text
node tools/security/BillingSecurityGate.mjs --repo .
BSG_OK staged=0 java=0
```

无提交、无源码修改。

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

回滚后校验 `.git/hooks/pre-commit` SHA-256 =
`373de4fe47d1011889b3b282c2fdb27901bb7692f7e976d49d178594c4693f2a`。

## 6. 状态边界

- Hook 已替换；普通提交由 `BillingSecurityGate.mjs` 检查。
- **G0-1 仍 BLOCKED**；本替换不把旧 G0-1 改写为 PASS。
- **Gate 0 仍 BLOCKED**；产品仍 INCOMPLETE。
- 未接真实账本/敏感 Service/正式迁移；未改 Schema V17/发行物。
- 新 Hook 只扫 staged Java；非 Java/配置/二进制仍是已知边界。
