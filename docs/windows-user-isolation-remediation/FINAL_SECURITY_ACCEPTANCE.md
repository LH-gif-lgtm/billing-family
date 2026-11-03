# 最终安全验收（WINDOWS USER DATA ISOLATION V1.0）

- 日期：2026-11-03
- 分支：`security/windows-user-isolation-v1`
- 最终评级：**PARTIAL**（架构与自动化验收全部达成；真实双 Windows 用户登录测试 BLOCKED）

---

## 1. A–H 逐项回答

| 问题 | 回答 |
| --- | --- |
| **A. 是否实现一机一 Windows 用户一套账本？** | **是（代码与自动化层）。** 数据根固定 `%LOCALAPPDATA%\Billing`，程序位置不再决定数据位置；`data.dir` 越界失败关闭。 |
| **B. 是否实现数据库、备份、导出、日志的独立隔离？** | **是（代码与 ACL 授权层）。** 全部落在每用户私有根；启动守卫整树校验 owner/DACL/reparse；跨用户备份恢复被应用层拒绝。 |
| **C. 是否通过真实双用户测试？** | **否，BLOCKED。** 两个沙箱标准账户密码不可用；按纪律未重置密码、未用 JVM 模拟。 |
| **D. 历史账本是否安全迁移？** | **机制已实现并端到端验证；真实 dist 未迁移（受保护资产，且其共享 ACL 下命令会正确拒绝）。** UNKNOWN_OWNER 普通启动一律阻断。 |
| **E. 是否彻底解决打包携带私人数据？** | **是。** 全新 staging、dist 不触碰、卫生门禁实测拦截过违规；干净候选七个数据目录全空。 |
| **F. 是否保留 Billing 2.1.0 原有功能？** | **是。** 992/0/0/2 全绿；备份/恢复/权限/报表/CLI 全链未变。 |
| **G. 是否存在新的 P0/P1？** | 未发现。过程中两次失败均为测试环境/职责收敛问题并已如实修复（见回归报告 §3）。 |
| **H. 是否可以进入最终发行审批？** | **暂缓。** 隔离本体达标，但按任务规则，双用户 BLOCKED ⇒ 评级不得 PASS；建议以 PARTIAL 提交发行评审，并附解除条件。 |

## 2. 十项必要条件核对

| # | 条件 | 结果 |
| --- | --- | --- |
| 1 | 每个 SID 唯一数据根 | PASS（`resolveForUser` + 冒烟：共享目录程序 → 私有数据） |
| 2 | owner_sid 校验 | PASS（不匹配在迁移前拒绝；测试覆盖） |
| 3 | 其他普通用户不能读数据库 | PASS（ACL 授权层 + 守卫拒绝广 ACL；登录级实测 BLOCKED） |
| 4 | 不能读备份 | PASS（同上 + 备份 owner_sid/UUID 应用层拒绝） |
| 5 | 不能读导出和日志 | PASS（同上；导出/日志固定私有目录） |
| 6 | 不同用户可同时运行 | PASS（每用户锁/连接，无全局锁） |
| 7 | 无公共目录数据泄露 | PASS（干净候选冒烟：程序在 `%TEMP%` 仍零数据外溢） |
| 8 | UNKNOWN_OWNER 不自动暴露 | PASS（STRICT 阻断；受控迁移需确认词 + owner 校验） |
| 9 | 打包不带旧用户数据 | PASS（staging + 卫生门禁实测） |
| 10 | 两个真实标准用户完整测试 | **BLOCKED** |

条件 10 未达成 ⇒ 按任务规则最终评级 **PARTIAL**，不得 PASS。

## 3. 本轮边界（未做）

- 未覆盖正式 `dist/Billing`、未创建 Tag、未 push、未签名、未发布安装包；
- 未修改真实账本/备份/ACL、未重置任何账户密码；
- 未把两个 JVM/线程/应用账号包装成双用户 PASS；
- GUI 内迁移向导、跨设备“导入他人账本”受控流程未实现（CLI 迁移已可用）。

## 4. 解除 PARTIAL 的路径

1. 提供两个可登录标准账户（或授权创建一次性测试账户、验收后删除）；
2. 执行 15 步双用户矩阵（含 ACCESS DENIED 证据、双方 SID/UUID/ACL 输出、GUI 截图）；
3. 全部通过后重新出具 `WINDOWS_DUAL_USER_ACCEPTANCE.md` 与本文件，方可评 PASS。

## 5. 交付物索引

实现/设计：`WINDOWS_USER_ISOLATION_IMPLEMENTATION.md`、`WINDOWS_SID_OWNERSHIP_DESIGN.md`、
`WINDOWS_ACL_IMPLEMENTATION_REPORT.md`、`DATA_PATH_SECURITY_REPORT.md`、
`SINGLE_INSTANCE_ISOLATION_REPORT.md`
流程与验收：`LEGACY_DATA_MIGRATION_REPORT.md`、`PACKAGE_HYGIENE_REPORT.md`、
`WINDOWS_DUAL_USER_ACCEPTANCE.md`、`BILLING_REGRESSION_REPORT.md`、本文件。
