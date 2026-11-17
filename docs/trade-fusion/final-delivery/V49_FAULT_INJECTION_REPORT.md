# V4.9 故障注入与灾难恢复报告

- 日期：2026-11-17
- 测试：`FaultInjectionRecoveryTest`（4 个用例）
- 结果：**4 / 0 / 0 / 0**
- 安全边界：仅破坏 `@TempDir` 内隔离账本；未触及宿主真实数据目录。

## 1. 注入记录

| # | 注入方式 | 安全范围 | 预期 | 实际 | 数据损坏 | 可恢复 | 证据 |
|---|---|---|---|---|---|---|---|
| F1 | 向 `billing.db` 写入非 SQLite 垃圾字节 | 临时隔离目录 | 打开失败、不覆盖原文件 | `Database.open` 抛异常；文件字节逐字节不变 | 无（仅注入文件） | 是（删除临时目录即可） | `corruptDatabaseIsRejectedWithoutOverwrite` |
| F2 | 安装目录与回退根均为普通文件路径 | 临时隔离目录 | 打开失败、不产生半成品库 | `DbException`；无 `billing.db` | 无 | 是 | `unusableDataRootFailsClosed` |
| F3 | 另一连接持有写事务（模拟 busy/locked） | 临时隔离目录 | 等待超时后明确失败、不写半条；释放后恢复 | 错误含 locked/busy；失败后 0 行；释放后写入成功 | 无 | 是 | `busyDatabaseFailsExplicitlyAndRecovers` |
| F4 | 备份文件内容篡改 | 临时隔离目录 | 恢复前校验拒绝；当前账本不变 | `requireValidRecord`/`restore` 抛业务异常；订单数不变；还原原字节后校验通过 | 无 | 是 | `backupCorruptionAndRestoreGuardsProtectLedger` |
| F5 | 恢复确认词错误 | 临时隔离目录 | 拒绝恢复、数据不变 | 业务异常；订单数仍 2 | 无 | 是 | 同上 |
| F6 | 有效备份恢复 + 重启 | 临时隔离目录 | 回到备份时点；重启后可读 | 订单数 2→1；主数据一致；重启后 1 张订单、单位 1 条、商品 G001 | 无 | 是 | 同上 |

## 2. 关键设计事实

- 程序目录不可写时，`AppPaths` 按便携设计回退到用户数据根；只有安装目录与回退根同时不可用才失败关闭（F2 按此注入）。
- 恢复流程在替换前校验：确认词、备份记录有效性（SHA-256/完整性）、Windows owner SID、账本 UUID、备份目录真实路径；损坏备份在替换前即被拒绝。
- 恢复后按桌面产品语义要求重启；测试模拟重启后业务事实与主数据一致。
- 失败恢复不删除原数据库；损坏库保留原字节以便取证/人工处理。

## 3. 未覆盖/边界

| 项目 | 状态 | 说明 |
|---|---|---|
| 磁盘空间不足 | NOT_VERIFIED | 未安全模拟（避免影响宿主磁盘） |
| 备份目录不可写 | NOT_VERIFIED | Windows ACL 下 `setWritable` 不可靠；由正式 `WindowsSecurity` 启动守卫在真实部署中校验 |
| 恢复过程中进程被强杀 | NOT_VERIFIED | 需子进程强杀；正式 `RestoreService` 有 PRE_RESTORE 快照与失败回滚，历史测试覆盖失败步骤回滚 |
| 异常退出/WAL 崩溃恢复 | PARTIAL | 本轮验证关闭后重开；正式 `CrashTest`/WAL 历史证据沿用 |
| 导出目录不可写 | NOT_VERIFIED | 导出在 GUI 文件选择器后写盘；候选未见异常路径 |

## 4. 结论

本轮可安全执行的故障注入全部通过；失败均**关闭**且不破坏原始数据。未验证项如实保留，不以短测冒充长期/极端故障验收。
