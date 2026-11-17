# V6.1 恢复状态机与灾难恢复独立审计

- 日期：2026-11-17
- 测试：`RestoreRecoveryGuardTest` **12 / 0 / 0 / 0**；`FaultInjectionRecoveryTest` 5/0；
  `BackupRestoreTest` 19/0；`StorageFaultInjectionTest` 3/0；`PathBoundarySecurityTest` 10/0。
- 范围：隔离临时 SQLite；未触碰真实账本。

## 1. 状态机与文件事实

`RestoreState` 持久化阶段：`PREPARING → STAGED → SWITCH_PENDING → SWITCHED → COMMITTED`，
失败为 `ROLLED_BACK` 或 `RECOVERY_REQUIRED`；`RestoreRecoveryGuard` 在打开数据库前处理残留。

| 状态/场景 | 下次启动行为 | 是否建空账本 | 原库保护 | 测试 |
|---|---|---|---|---|
| 无主库、无残留（首次运行） | 正常初始化 | 是（合法首次） | — | `firstRunIsAllowed...` |
| 主库缺失 + `.replaced_`、无状态 | **失败关闭** | **否** | `.replaced_` 保留 | `missingLiveWithReplacedFailsClosed` |
| PREPARING + 主库有效 | 保留主库、清状态 | 否 | 是 | `validLiveWithPreparingStateIsKept` |
| STAGED + 主库缺失 + staging 有效 | 提升 staging | 否 | 旧库保留 | `stagedDatabaseIsPromoted...` |
| STAGED + staging 损坏 + `.replaced_` 有效 | 回退旧库 | 否 | 是 | `invalidStagingFallsBackToReplaced` |
| SWITCH_PENDING + 主库缺失 + staging 有效 | 完成切换 | 否 | 旧库保留 | `stagedDatabaseIsPromoted...` |
| SWITCHED + 主库有效 | 接受新库、清状态 | 否 | 旧库保留 | `switchedWithValidLiveIsAccepted` |
| COMMITTED + 主库有效 | 接受并清状态 | 否 | — | `committedMarkerIsAccepted` |
| ROLLED_BACK + 主库有效 | 清理状态 | 否 | — | `rolledBackMarkerWithValidLiveIsCleared` |
| 状态文件损坏 | 失败关闭 | 否 | 保留 | `corruptMarkerFailsClosed` |
| 无状态但存在 staging | 失败关闭 | 否 | 保留 | `orphanStagingFailsClosed` |
| 多个 `.replaced_` | 按状态记录选最新 | 否 | 保留 | `multipleReplacedUsesStateReference` |
| 主库损坏 + staging 有效 | 隔离损坏库、采用 staging | 否 | 损坏库保留 `.unusable_` | `invalidLiveIsQuarantined...` |

## 2. 恢复主流程

- PRE_RESTORE 快照 → staging 复制 → staging 完整性/Schema/余额校验 → SWITCH_PENDING →
  关闭连接 → 原库改名 `.replaced_` → staging 转正 → 复核 → 审计记录 → COMMITTED；
- 失败：删除半成品、改回旧库、重开连接（桌面端要求重启）；
- Schema：拒绝 0 或高于当前支持版本；旧版本允许后由启动迁移；
- 恢复后旧连接关闭、会话失效、必须重启重新登录。

## 3. 备份/恢复正确性（本轮复核）

| 检查 | 结果 |
|---|---|
| 正常备份→恢复 145 账单 | PASS（便携验收） |
| 损坏备份拒绝、原库不变 | PASS |
| 错误确认词拒绝 | PASS |
| 跨账本/他人备份 | PASS（owner SID + UUID） |
| 恢复后重启数据一致 | PASS |
| 损坏实时库 exit 2、文件保留 | PASS（便携验收） |
| 坏 data.dir exit 5 | PASS |
| busy/locked 失败关闭、释放后恢复 | PASS |

## 4. 未覆盖/限制

- **进程在真实切换瞬间被强杀**：以文件/状态矩阵模拟覆盖；未用外部强杀逐毫秒注入；
- **磁盘满**：未安全注入（NOT_VERIFIED）；
- **系统重启**：以关闭/重开模拟；未真实重启主机；
- **恢复中其他阶段强杀**：设计有 staging/回滚，但未逐阶段强杀。

## 5. 结论

V6.1 确认 V6.0 的恢复安全修复有效：主库缺失且存在恢复残留时不再创建空账本；
staging 损坏回退旧库；提交/回滚状态可识别。剩余为环境级故障注入，未伪装为 PASS。
