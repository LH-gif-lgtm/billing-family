# Billing V2.0 — PRIV-BACKUP-ACCEPTANCE-01 备份/恢复/导入与特权操作安全审查

- 审查时间：2026-10-31
- 审查性质：**只读**（未修改任何 Java 代码、测试、Schema、数据库或发行包；未提交 Git）
- 基线：分支 `phase4-local-intelligence`，HEAD `102aa2a`（P1 代码 `c9566a1`、P1 文档 `1584b2c`、SQL 换行修复 `102aa2a`）；工作区干净；标签 `billing-phase4-complete` → `92f4f0d` 未动；`dist/Billing/app/billing.jar` SHA-256 `2045df44…cfb5` 未动
- 结论速览：**未发现可直接越权或破坏数据的 P0 缺陷**；发现 **2 项 P1**（降级管理员会话残留、RESTORE 成功审计归属缺口）与 **6 项 P2** 加固点；服务级自动化覆盖较好但**特权守卫仅 2/10 操作有负例测试**、**桌面端验收完全空白**

---

## 1. 真实特权方法全集（以代码为准）

### 1.1 特权边界 `PrivilegedOperationsService`（11 个公开方法）

| # | 方法 | 守卫 | 二次验证 | 实际落点 |
|---|---|---|---|---|
| 1 | `createBackup(actor, note)` | `authorize()` | ✓ | `backups.backup(actor, MANUAL, "FAMILY_ADMIN", note)` |
| 2 | `restore(actor, recordId, confirmation)` | `authorize()` | ✓ | `restore.restore(actor, recordId, confirmation)`（确认词「恢复」） |
| 3 | `rollbackRestore(actor, replacedFileName, confirmation)` | `authorize()` | ✓ | `restore.rollbackToReplaced(...)`（确认词 + 残留名匹配） |
| 4 | `verifyBackups(actor)` | `authorize()` | ✓ | `backups.verifyAll(actor)` |
| 5 | `cleanupBackups(actor)` | `authorize()` | ✓ | `backups.cleanup(actor)` |
| 6 | `deleteBackup(actor, recordId, reason)` | `authorize()` | ✓ | `backups.deleteManually(actor, recordId, reason)` |
| 7 | `adoptBackup(actor, file, type)` | `authorize()` | ✓ | `backups.adoptOrphan(file, type)`（**actor 被丢弃**） |
| 8 | `executeImport(actor, preview, profileId)` | `authorize()` | ✓ | `imports.execute(actor, preview, profileId)` |
| 9 | `undoImport(actor, batchId, reason)` | `authorize()` | ✓ | `imports.undoBatch(actor, batchId, reason)` |
| 10 | `setDailyBackupEnabled(actor, enabled)` | `authorize()` | ✓ | `settings.setBoolean("backup.daily.enabled", enabled)`（**actor 未下传**） |
| 11 | `auditLogs(actor, page, pageSize)` | `requireActiveSession + requireAdmin`（只读，无二次验证） | — | `audit.query(...)` |

`authorize()` = `requireActiveSession` + `requireAdmin` + `requireRecentVerification`（5 分钟窗口）。

### 1.2 被委托的实现层方法（同一调用链内）

| 类.方法 | 关键内部保护 |
|---|---|
| `BackupService.backup(actor, type, trigger, note)` | 空间检查（3× 库大小）→ `DbSnapshot.create`（checkpoint + VACUUM INTO + 只读校验）→ 登记 → 审计 → 容错清理；失败登记 FAILED 记录 + `audit.failure`（独立事务） |
| `BackupService.reverify / verifyAll` | 每次读取现场核对文件存在性；完整性失败写 `audit.failure`；`list()` 刷新路径以 `reverify(null)` 触发（P1 已归档的双路径） |
| `BackupService.cleanup(actor)` | G-34 六条件（类型白名单 / 最近 N 份 / 最近一次成功备份永不删 / 文件名规范 / **canonical 父目录必须等于备份目录** / 不是当前库文件） |
| `BackupService.deleteManually(actor, recordId, reason)` | 两道保护：非当前库文件 + **canonical 路径必须在备份目录内**（防篡改记录删任意文件）；类型不限（设计意图） |
| `BackupService.adoptOrphan(file, type)` | `DbSnapshot.verify` 不过即拒（坏文件不能登记为可用）；**无目录包含校验**；**无审计** |
| `RestoreService.restore(actor, recordId, confirmation)` | G-33 三重保护：PRE_RESTORE 快照失败即中止 / 强确认词 / 任意失败自动回滚；恢复后 `quick_check` + schema 版本 + **余额一致性核对**；`.replaced_` 命名逐秒避让 |
| `RestoreService.rollbackToReplaced(actor, ...)` | 残留名必须在数据目录的 `replaced_` 列表内；adoptOrphan 临时登记 → 复用 restore → finally 清理临时登记（带 actor） |
| `RestoreService.runStartupBackupIfNeeded / detectClockSkew / detectResidueNotice` | 系统路径（登录前，actor=null）；时钟回拨容忍（G-14）；残留只提示不自动处理（E-32） |
| `ImportService.execute(actor, preview, profileId)` | `preview.canImport` 门槛 → sha256 重复导入提示 → IMPORT 预快照（G-32）→ **单事务**（批次 + 行 + 状态 + 审计）；失败另起事务记 FAILED |
| `ImportService.undoBatch(actor, batchId, reason)` | 幂等（REVERTED 拒绝）+ 状态检查 + IMPORT_REVERT 预快照 → **单事务**（嵌套并入 `voidBatch`） |

### 1.3 守卫语义（AuthenticationService / SecuritySession）

- `requireActiveSession`：DB 会话校验（sessionId + identityId + 12h 时效），null 即拒。
- `requireAdmin`：读 `context.role()`——**登录/再验证时快照的角色**，不查 DB 当前角色。
- `requireRecentVerification`：`lastVerifiedAt + 5min >= now`，否则拒绝；`reverify()` 生成新会话并 `adoptReverified` 发布（旧会话吊销）。
- 登录锁定：5 次失败锁 5 分钟；会话 12 小时。
- `switchTo` / `logout`：generation 自增 + 清敏感状态监听器；`deactivate`/`resetCredential`/`changeCredential` 均吊销相关会话。**`changeRole` 不吊销**（见风险 R-P1-1）。

## 2. 完整调用链（UI → 守卫 → 实现）

```
DataSafetyController / ImportExportController
  → DataSafetyViewModel（privilegedOperations==null 遗留分支仅测试可达；家庭分支 session.requireCurrent()）
    → PrivilegedOperationsService.authorize(actor)   ← 唯一守卫入口
      → BackupService / RestoreService / ImportService / SettingService
        → DbSnapshot / 文件系统 / records / batches / audit
```

备份页两条旁路：`BackupService.list()`（读取路径，内部 reverify(null)）与 `runStartupBackupIfNeeded`（登录前系统路径）——均已在 P1 审计归属矩阵中登记为双路径 `local`。

## 3. 文件系统与数据库事务边界（核心问题 7/8）

| 操作 | 文件动作 | DB 动作 | 一致性机制 |
|---|---|---|---|
| 创建备份 | 写 backupDir 新文件 | insert 记录（文件成功后） | 失败：登记 FAILED + audit.failure（独立事务）；孤儿文件只展示不自动删 |
| 体检 | 只读 | update 状态 | 无文件破坏 |
| 清理 | `Files.delete` → `deleteById` | 先删文件后删记录，**非同事务** | 失败留记录 → 下次 `list()` 标 MISSING 自愈；六条件防误删 |
| 手动删除 | `Files.delete` → `deleteById` | 同上 | 同上 + 双重路径保护 |
| 恢复 | close → rename 当前库 → copy 备份 → verify → 写 RESTORE 行 | 新库内写 RESTORE 行 | 失败自动回滚（删半成品 → rename 回来 → 重开连接）；旧库**永不覆盖**（只改名） |
| 回滚恢复 | 复用 restore | 同上 | finally 清临时登记（容错） |
| 导入 | 无文件写入（读用户文件） | **单事务**（批次+行+状态+审计） | 失败另起事务记 FAILED，数据零写入 |
| 撤销导入 | 无 | **单事务**（嵌套 voidBatch + 批次状态 + 审计） | 幂等拒绝重复撤销 |

## 4. 操作人审计归属（核心问题 9）

| 操作 | 成功行归属 | 失败行归属 | 缺口 |
|---|---|---|---|
| 创建备份（管理员） | `identity:<adminId>` | `identity:<adminId>` | 启动路径=local（已归档双路径） |
| 恢复 | PRE_RESTORE 行=`identity:<adminId>`（写入旧库）；RESTORE 行=**local**（旧签名、写入恢复后的库） | RestoreFailedException 无独立审计行（仅有步骤列表与 WARN 日志） | **R-P1-2** |
| 回滚恢复 | 同恢复 | 同上 | 同上 |
| 体检 | 仅失败行=`actor` | — | `list()` 路径=local（已归档） |
| 清理 / 手动删除 | `identity:<adminId>`（逐文件） | — | 启动内部清理=local（已归档） |
| 纳入管理 | **无审计行** | 校验拒绝无审计 | **R-P2-3** |
| 导入 / 撤销导入 | `identity:<adminId>` | `identity:<adminId>` | — |
| 每日备份开关 | SETTING_UPDATE=**local**（`settings.setBoolean` 旧签名） | — | **R-P2-4** |

结构性说明（文件级恢复的固有属性）：恢复后应用读取的是**备份时点的审计历史**；带身份的 PRE_RESTORE 行随旧库进入 `.replaced_` 文件。恢复操作在"当前活跃审计流"中的痕迹 = 恢复后库中的 `local` RESTORE 行 + `.replaced_` 文件本身。

## 5. 权限矩阵（合成 A=管理员 / B=成员 / D=访客）

判定依据：`authorize()` 三连 + 各实现层检查；"放行"指通过全部守卫进入实现。

| 状态 \ 操作 | 创建备份 | 恢复/回滚 | 体检 | 清理 | 删除 | 纳入管理 | 导入/撤销 | 每日开关 | auditLogs |
|---|---|---|---|---|---|---|---|---|---|
| A 已二次验证 | 放行 | 放行 | 放行 | 放行 | 放行 | 放行 | 放行 | 放行 | 放行 |
| A 未二次验证（>5min） | 拒 | 拒 | 拒 | 拒 | 拒 | 拒 | 拒 | 拒 | **放行**（只读，无二次验证要求） |
| B / D | 拒（非管理员） | 拒 | 拒 | 拒 | 拒 | 拒 | 拒 | 拒 | 拒 |
| 无会话 | 拒（AccessDenied） | 拒 | 拒 | 拒 | 拒 | 拒 | 拒 | 拒 | 拒 |
| 会话过期（>12h） | 拒 | 拒 | 拒 | 拒 | 拒 | 拒 | 拒 | 拒 | 拒 |
| 会话被吊销 | 拒 | 拒 | 拒 | 拒 | 拒 | 拒 | 拒 | 拒 | 拒 |
| 成员被停用 | 拒（会话已被吊销 + canLogin=false） | 拒 | 拒 | 拒 | 拒 | 拒 | 拒 | 拒 | 拒 |
| **管理员被降级（旧会话仍活）** | **放行 ⚠（R-P1-1）** | **放行 ⚠** | **放行 ⚠** | **放行 ⚠** | **放行 ⚠** | **放行 ⚠** | **放行 ⚠** | **放行 ⚠** | **放行 ⚠** |
| 身份切换竞态 | 审计归属=入口捕获 actor（正确）；授权不复查（见 R-P2-6） | 同左 | 同左 | 同左 | 同左 | 同左 | 同左 | 同左 | 同左 |

**R-P1-1 详述**：`changeRole`（FamilyCollaborationService:64 与 AuthenticationService:190）**均不吊销目标成员的会话**，且 `requireAdmin` 读的是 context 内登录时快照的角色。非末位管理员被降级后，其已登录会话在剩余时效（最长 12h）内仍携带 ADMIN 快照角色，完成二次验证（凭据未变）后即可执行全部特权操作。对比：`deactivate`/`resetCredential`/`changeCredential` 都吊销会话——唯独角色变更漏了。末位管理员已有保护（`lastActiveAdministratorCannotBeDemoted`）。

**ViewModel 遗留分支绕过（核心问题 6）**：不可达。9 个 VM 的 `familyFinance == null` / `privilegedOperations == null` 分支仅在单元测试的两参构造器下成立；生产控制器一律注入家庭服务（P1 验收报告 §3.4 双重证据）。特权操作唯一入口是 `PrivilegedOperationsService.authorize()`。

**目标路径限制（核心问题 10）**：清理/手动删除有 canonical 目录校验 ✓；恢复的**记录路径无目录校验**（靠复制后完整性 + 余额核对 + 自动回滚兜底，见 R-P2-5）；纳入管理无目录校验（R-P2-3）；导入文件为用户选取的只读解析对象（不入库路径）。

## 6. 已有测试覆盖与证据清点（核心问题 1–6 逐项来源）

| 测试类 | 用例 | 覆盖内容 | 状态 |
|---|---|---|---|
| `BackupRestoreTest`（19 用例） | T-Bak-01~04b、T-Rst-01~04 | 登记/校验、每日备份去重、时钟回拨、开关、六条件清理（类型白名单/当前库/条件 6 最近成功）、损坏与缺失、孤儿只展示、目录不可用报错、恢复往返一致性（数量与余额）、确认词拒绝、中途失败自动回滚、不可用备份拒绝恢复、残留检测与回滚、旧 schema 版本记录、损坏文件拒绝纳入 | 已有自动化 ✓ |
| `DbSnapshotTest`（6 用例） | 快照生成/解耦/结构/校验失败/命名 | 快照原语 | 已有自动化 ✓ |
| `ImportExportServiceTest`（23 用例） | 预览/导入/撤销/剖析/重复提示 | 导入服务 | 已有自动化 ✓ |
| `FamilySecurityTest`（12 用例） | 锁定、改密吊销、重置（含禁自重置）、停用吊销、切换清敏感态、**高风险守卫（createBackup + setDailyBackupEnabled 两代表 + 6 分钟过期负例）**、reverify 替换、末位管理员不可降级 | 守卫语义 | 已有自动化 ✓（代表性覆盖） |
| 桌面证据 | — | 备份/恢复/导入/特权操作**从未做过桌面端验收** | **完全未覆盖** |

**覆盖缺口**（标记"仅有代码推断"）：① 守卫负例仅测了 2/10 特权操作（restore/rollback/verify/cleanup/delete/adopt/executeImport/undoImport 无 B/D/无会话/未二次验证负例）；② 管理员降级后旧会话行为无任何测试；③ adoptBackup/setDailyBackupEnabled 无审计归属断言；④ 恢复后审计流结构（新库含 local RESTORE 行）无断言。**830 项全量回归不能等同于本专项验收通过**——上述缺口需隔离矩阵实测补齐。

## 7. 发现的风险（分级）

| 编号 | 级别 | 发现 | 影响 | 最小修复 |
|---|---|---|---|---|
| R-P1-1 | **P1**（**已修复，见修复验收文档**） | `changeRole` 不吊销目标会话；`requireAdmin` 读登录时快照角色 | 降级管理员 ≤12h 特权残留窗口（需其二次验证；末位管理员已有保护） | ✅ `AuthenticationService.changeRole` 事务内加 `revokeSessions(identityId, now)`；新增 `RoleChangeSessionSecurityTest` 9 项（红→绿复现） |
| R-P1-2 | **P1**（**已修复，见修复验收文档**） | RESTORE 成功审计行用旧签名（`operator=local`），且写入恢复后的新库 | 最危险操作的成功记录无操作者归属 | ✅ `RestoreService.writeRestoreAudit` 传入入口 actor；新增 `RestoreAuditAttributionTest` 4 项（红→绿复现） |
| R-P2-3 | P2 | `adoptOrphan` 无 canonical 目录校验；`PrivilegedOperations.adoptBackup` 丢弃 actor；零审计 | 记录可指向备份目录外文件（UI 来源受限：孤儿列表选择项）；操作不可追溯 | 服务层加 canonical 包含校验；贯穿 actor；新增 ADOPT 审计动作 |
| R-P2-4 | P2 | `setDailyBackupEnabled` 内层 `settings.setBoolean` 未传 actor | 特权设置的审计行归属为 local | `SettingService.set` 系列 or `setBoolean` 增加 actor 重载 |
| R-P2-5 | P2 | `restore` 不校验记录路径在备份目录内（对比 deleteManually 有） | 被篡改记录可让恢复复制任意文件到库位（复制后完整性+余额核对+自动回滚兜底，现状安全失败） | `requireValidRecord` 加 canonical 目录校验 |
| R-P2-6 | P2 | 特权操作授权仅在入口，实现层无事务内身份复查（对比 CategoryService 的 P0 式复查） | 理论竞态窗口；actor 值传递保证审计归属正确 | 视验收结论决定是否为 restore/delete 引入事务内复查 |
| R-P2-7 | P2 | 清理/删除"先文件后记录"非原子 | 崩溃可留 MISSING 记录（自愈） | 可接受；文档化即可 |
| R-P2-8 | P2 | 守卫负例测试仅 2/10 操作；降级会话无测试 | 回归不捕获守卫回归 | 补负例矩阵测试（见隔离方案） |

**P0：无**。未发现可绕过 `authorize()` 的调用路径；文件删除/恢复均有路径与内容防线；失败路径均有回滚或登记。

## 8. 隔离验收方案（PRIV-BACKUP-ACCEPTANCE-01 实测设计，待批准）

**环境**：`%TEMP%\Billing-priv-acceptance-<date>\`，独立合成账本（AuditFixture 模式：A/B/D 随机 PIN 写 `test-secrets.properties`，不入档）；jar 与回归构建哈希一致；不触碰真实账本/备份/发行包。

**执行矩阵**（每格 = 操作 × 10 状态，共 10 操作 × 10 状态）：
1. 每格记录：预期（§5 矩阵）/ 实际结果 / 业务记录数（txn/account/backup_records）/ 审计行（operator 逐行）/ 相关文件 SHA-256。
2. A 已二次验证路径：完整走 createBackup → verify → cleanup → delete → adopt → executeImport → undoImport → setDailyBackupEnabled → restore → rollbackRestore，每步前后断言文件哈希与审计行归属。
3. 负例路径：B/D/无会话/过期/吊销/停用/未二次验证各状态 × 10 操作，断言"拒绝 + 零业务写入 + 零审计行（或仅拒绝审计）"。
4. 破坏性场景（仅隔离账本）：恢复中途强杀（复制阶段/改名阶段）、回滚中途强杀、备份目录只读/磁盘不足、坏备份文件恢复、重放确认词错误。
5. 一致性断言：恢复后 `DbSnapshot.verify` + 余额核对 + 恢复前后 txn 计数等于备份记录登记值；回滚后逐字节比对 `.replaced_` 与恢复前库。
6. 降级残留实测（R-P1-1 复现）：建第二管理员 → 降级 → 旧会话尝试 createBackup → 记录实际放行/拒绝（验证本报告判定）。
7. 正式数据隔离声明：全程不读不写真实 `%APPDATA%`/数据目录；`-Duser.home` 重定向；结束后保留现场供复核。

## 9. 后续实施建议（需单独授权，本轮未执行）

1. 批准隔离验收方案并执行（§8）→ 产出 PRIV-BACKUP-ACCEPTANCE-01 验收记录。
2. ~~P1 修复轮：R-P1-1（1 行 + 测试）、R-P1-2（1 行 + 归属断言）~~ **已完成**（2026-10-31 定向授权：红测复现 → 最小修复 → 13 项定向测试全绿；详见 `BILLING_V2_PHASE4_PRIVILEGED_P1_FIX_ACCEPTANCE.md`）。
3. P2 加固轮：R-P2-3/4/5（均为小改）+ 守卫负例测试矩阵（R-P2-8）。
4. 桌面端验收：数据安全页 + 导入页的三身份操作矩阵（当前完全空白）。

---

*审查方法：逐文件全文阅读（PrivilegedOperationsService 99 行、BackupService 566 行、RestoreService 404 行、ImportService 关键段、AuthenticationService 225 行、SecuritySession 61 行、FamilyCollaborationService 权限段、DataSafetyViewModel/ImportExportViewModel 关键段）+ 全仓调用方 grep + 测试清点。所有判定均注明代码依据；未运行任何恢复/删除/导入操作。*
