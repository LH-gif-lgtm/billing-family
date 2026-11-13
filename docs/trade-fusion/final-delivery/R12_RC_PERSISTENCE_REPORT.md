# R12-07 RC 合成业务数据持久化验证

2026-11-13，HEAD `700d2a6`，候选 `build/r12-rc/app-image/BillingRC`（内置 Java 21 Runtime）。
使用正式 SQLite 与正式业务服务，数据目录为受限 ACL 沙箱 `persistence-sandbox`，未触碰真实账本。

## 步骤与结果

1. `BillingCli seed-demo --force`（正式 CLI/Service）写入合成账本。
2. 启动 `BillingRC.exe`，真实 JavaFX 窗口“家庭成员登录”出现。
3. 关闭窗口，进程退出。
4. 重启前后统计一致，完整性检查通过。

```text
seed 后 stats：账户 4、启用 4、分类 66、成员 3、账单 145（作废 1）、备份 0
GUI：guiWindow=True title=家庭成员登录
重启后 stats：账户 4、分类 66、成员 3、账单 145（作废 1）、备份 1（自动备份）
check：schema v17，表 93 / 索引 101 / 触发器 8 / 视图 4；quick_check 通过，结构指纹一致
```

## 边界

- 使用系统 Java 运行同一候选 jar 的正式 CLI（候选 runtime 不含 java.exe），业务代码与候选一致。
- 数据仅位于 `build/r12-rc/persistence-sandbox/LocalAppData/Billing`。
- 未验证：MSI/EXE 安装生命周期、多 Windows 用户、升级回滚、真实旧库迁移。
- 不得据此宣称正式安装或发行通过。

## 2026-11-13 重建候选复验

`Build-RcCandidate.ps1 -SkipTests` 重建（sourceCommit `7ba77b8`），运行
`tools/release/Test-RcPersistence.ps1`，exit 0：

```text
seedExit=0
statsAfterSeed=账户数量=4;启用账户=4;分类数量=66;成员数量=3;账单总数=145;其中作废=1
guiWindow=PASS guiTitle=家庭成员登录
statsAfterRestart=账户数量=4;启用账户=4;分类数量=66;成员数量=3;账单总数=145;其中作废=1
statsStable=True checkExit=0 databaseBytes=1409024
result=CANDIDATE_PERSISTENCE_VERIFIED
```

证据：`evidence/r12-rc/PERSISTENCE_VERIFICATION.txt`。
