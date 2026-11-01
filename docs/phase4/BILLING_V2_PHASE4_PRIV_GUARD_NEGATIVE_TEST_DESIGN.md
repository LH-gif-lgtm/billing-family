# Billing V2.0 — PRIV-GUARD-NEGATIVE-01 特权守卫负例测试设计

- 设计时间：2026-11-01
- 性质：**只读设计审查**（未修改产品代码/测试/Schema；未提交 Git；未运行任何恢复/删除/导入）
- 专项编号：PRIV-GUARD-NEGATIVE-01（对应特权安全审查报告 R-P2-8：守卫负例测试补全）
- 基线实测：分支 `phase4-local-intelligence`，HEAD `4a124af`，工作区干净（0 条目），标签 `billing-phase4-complete` → `92f4f0d`，发行包 SHA-256 前缀 `2045df44` 未动；自动化基线 89 套件 / 865 项全绿（2026-10-31 归档轮实测，含全新克隆复验）

---

## 1. Git 基线与授权边界

实测核对通过（见上）。P0/P1/路径安全/开关审计各专项均已归档（`4187f3e` → `e1152ef` → `c9566a1` → `1584b2c` → `102aa2a` → `b536c1b` → `fa96e43` → `77c4763` → `5930421` → `1aafa40` → `4a124af`）。本轮边界：只读 + 测试方案设计；R-P2-6（授权竞态）仅识别不修复；不做 JavaFX 桌面实测。

## 2. 十个高风险操作的真实调用链

统一守卫：`authorize(actor)` = `requireActiveSession`（DB 会话校验，12h 时效）+ `requireAdmin`（上下文角色快照）+ `requireRecentVerification`（5 分钟窗口），均为**每个方法的第一条语句**——负例拒绝发生在任何业务与文件操作之前。

| # | 操作 | 守卫后落点 | 关键外部效应 |
|---|---|---|---|
| 1 | `createBackup(actor, note)` | `backups.backup(actor, MANUAL, …)` | 写 backupDir 文件 + 登记行 + BACKUP_CREATE 审计 + 内部 cleanup |
| 2 | `restore(actor, recordId, confirmation)` | `requireValidRecord`（R-P2-5 目录校验）→ 强确认词 → `restoreFromFile` | 关连接 → 改名当前库 → 复制 → 校验/余额 → RESTORE 行；失败自动回滚 |
| 3 | `rollbackRestore(actor, replacedFileName, confirmation)` | 残留匹配（数据目录+前缀+精确名）→ **真实路径边界**（复核补充）→ 内容预校验 → 强确认 → `restoreFromFile` | 同上 |
| 4 | `verifyBackups(actor)` | `backups.verifyAll(actor)` | 逐记录 reverify（状态写回；失败行审计） |
| 5 | `cleanupBackups(actor)` | `backups.cleanup(actor)` | 六条件删除文件 + 删登记行 + BACKUP_DELETE 审计 |
| 6 | `deleteBackup(actor, recordId, reason)` | `backups.deleteManually`（双路径保护） | 删文件 + 删记录 + BACKUP_DELETE 审计 |
| 7 | `adoptBackup(actor, file, type)` | `backups.adoptOrphan(file, type)`（R-P2-3 目录校验 + 内容校验） | 登记行（无审计——D2 暂缓） |
| 8 | `executeImport(actor, preview, profileId)` | `preview.canImport` → IMPORT 预快照 → **单事务**（批次+行+审计） | 失败另起事务记 FAILED |
| 9 | `undoImport(actor, batchId, reason)` | 幂等/状态检查 → IMPORT_REVERT 快照 → **单事务**（嵌套 voidBatch + 审计） | — |
| 10 | `setDailyBackupEnabled(actor, enabled)` | `settings.setBoolean(actor, key, enabled)`（R-P2-4 归属） | SETTING_UPDATE 审计 |

**`auditLogs(actor, page, pageSize)`（第 11 个公开方法，只读）**：`requireActiveSession + requireAdmin`（无二次验证）——按任务书单独核查，不计入十操作统计。

## 3. 已有测试清单（复用优先）

| 测试类（用例数） | 与守卫矩阵相关的既有断言 |
|---|---|
| `FamilySecurityTest`（13） | `highRiskOperationsRequireAdminAndRecentVerification`：**createBackup** 与 **setDailyBackupEnabled** 的 S1 正向 + S2 过期负例；`switchClearsSensitiveStateAndDeactivatedSessionCannotBeReused`（S8 通用语义）；`lastActiveAdministratorCannotBeDemoted`；`uiCanPreflight…`、`reverifiedSessionReplaces…` |
| `BackupSettingAuditTest`（12） | **setDailyBackupEnabled** 全链：S1 开/关归属、**S3（B 经 VM）拒绝**、**S4（D 经 VM）拒绝**、**S6 之外的 S7（吊销会话经 VM）拒绝**、外观键/保留份数 local 兼容、启动备份 local |
| `RoleChangeSessionSecurityTest`（9） | **S9 降级旧会话**：旧上下文过不了 `requireActiveSession`、不能执行特权操作（**以 createBackup 为代表**）、多会话全吊销、失败变更不吊销、末位保护 |
| `AuditIdentityTest`（8） | S7 吊销会话写账单被拒且零审计（账单域代表） |
| `CategoryAuthorizationTest`（23） | S7 吊销写分类被拒（分类域代表） |
| `BackupRestoreTest`（19） | 十操作的 **S1 正向控制**（restore/verify/cleanup/delete/rollback 全家）+ 内容级失败路径 |
| `ImportExportServiceTest`（23） | executeImport/undoImport 的 **S1 正向控制** |
| `PathBoundarySecurityTest`（10） | adopt/restore 的路径边界负例（R-P2-3/5，与身份无关） |

## 4. 完整权限负例覆盖矩阵（10 操作 × 10 状态 + auditLogs）

标记：**A** = 已有自动化断言（逐格证据见 §4.1）；**N** = 需要新增测试；**推断** = 仅代码推断（本轮后应消灭）；**R-P2-6** = 竞态类，移交独立评估，不进本轮执行格；**✓** = 预期结果。

预期结果统一：未授权调用抛 `AccessDeniedException`（S2 抛"需要再次验证"业务异常），且**零副作用**（§6 断言）。

| 状态 \ 操作 | 1 createBackup | 2 restore | 3 rollbackRestore | 4 verifyBackups | 5 cleanupBackups | 6 deleteBackup | 7 adoptBackup | 8 executeImport | 9 undoImport | 10 setDailyEnabled |
|---|---|---|---|---|---|---|---|---|---|---|
| S1 A+已验证 | ✓A | ✓A | ✓A | ✓A | ✓A | ✓A | ✓A | ✓A | ✓A | ✓A |
| S2 A 未二次验证 | ✓A | **N** | **N** | **N** | **N** | **N** | **N** | **N** | **N** | ✓A |
| S3 B 成员 | **N** | **N** | **N** | **N** | **N** | **N** | **N** | **N** | **N** | ✓A |
| S4 D 访客 | **N** | **N** | **N** | **N** | **N** | **N** | **N** | **N** | **N** | ✓A |
| S5 无会话（null） | **N** | **N** | **N** | **N** | **N** | **N** | **N** | **N** | **N** | **N** |
| S6 会话过期（>12h） | **N** | **N** | **N** | **N** | **N** | **N** | **N** | **N** | **N** | **N** |
| S7 会话被吊销 | **N** | **N** | **N** | **N** | **N** | **N** | **N** | **N** | **N** | ✓A |
| S8 成员被停用 | **N** | **N** | **N** | **N** | **N** | **N** | **N** | **N** | **N** | **N** |
| S9 降级管理员旧会话 | ✓A（代表） | **N** | **N** | **N** | **N** | **N** | **N** | **N** | **N** | **N** |
| S10 切换后旧上下文 | R-P2-6 | R-P2-6 | R-P2-6 | R-P2-6 | R-P2-6 | R-P2-6 | R-P2-6 | R-P2-6 | R-P2-6 | R-P2-6 |

`auditLogs`（只读，单独列）：S3/S4/S5/S6/S7 负例 = **N**（requireAdmin 拒绝成员/访客；无会话/过期/吊销拒绝）；S1 正向 ✓A（FamilySecurityTest）；S2 不适用（只读无二次验证要求，**设计确认不放行给非管理员即可**）。

**统计（2026-11-01 复核修订）**：100 格中已有自动化 **16 格**（10 正向 + createBackup 负例 2 + setDailyBackupEnabled 负例 4）；S10 十格移交 R-P2-6；**本轮需新增 74 格**（10 操作 × 8 状态，扣除 6 格已有负例）。覆盖缺口与 R-P2-8 的原始判定一致：负例仅 2/10 操作有代表覆盖。

**原报告 15/75 的错误原因**：统计口径把 setDailyBackupEnabled 的 S3（成员经 VM）与 S4（访客经 VM）合并计为 1 格——实际是两个独立测试方法（`BackupSettingAuditTest` B2-④/B2-⑤），各自以不同身份上下文调用了**同一个服务入口** `privilegedOperations.setDailyBackupEnabled`，且各自带拒绝断言与副作用断言（设置值不变 + 无成功审计行），构成两个独立覆盖格。修正后 10 正向 + 6 负例 = 16。

### 4.1 已有覆盖逐格证据表（16 格）

| 操作 | 状态 | 测试类 | 测试方法 | 实际断言 | 是否计入 |
|---|---|---|---|---|---|
| createBackup | S1 | FamilySecurityTest | highRiskOperations… | assertDoesNotThrow(createBackup(admin)) | 计入（仅正向冒烟） |
| restore | S1 | BackupRestoreTest | T-Rst-01 | 成功恢复 + 数据/余额一致 | 计入 |
| rollbackRestore | S1 | BackupRestoreTest | T-Rst-03 | 回滚成功 + 数据一致 | 计入 |
| verifyBackups | S1 | BackupRestoreTest | T-Bak-03 等 | admin 体检通过 | 计入 |
| cleanupBackups | S1 | BackupRestoreTest | T-Bak-02/02b/02c | admin 清理按六条件执行 | 计入 |
| deleteBackup | S1 | BackupRestoreTest | （清理/删除用例族） | admin 手动删除成功 | 计入 |
| adoptBackup | S1 | PathBoundarySecurityTest | adoptOrphanStillAccepts… | 目录内合法孤儿认领成功 | 计入 |
| executeImport | S1 | ImportExportServiceTest | 导入用例族 | admin 导入成功 | 计入 |
| undoImport | S1 | ImportExportServiceTest | 撤销用例族 | admin 撤销成功 | 计入 |
| setDailyBackupEnabled | S1 | FamilySecurityTest + BackupSettingAuditTest | highRisk… / B1-① | assertDoesNotThrow + 归属断言 | 计入（同格双方法） |
| createBackup | S2 | FamilySecurityTest | highRisk… | assertThrows(BusinessException, createBackup(stale)) | 计入（缺副作用断言，新增矩阵统一补齐） |
| setDailyBackupEnabled | S2 | FamilySecurityTest + BackupSettingAuditTest | highRisk… / B2-⑥ | assertThrows(BusinessException, setDailyBackupEnabled(stale)) | 计入（同格双方法；BSAT 含值不变断言） |
| setDailyBackupEnabled | S3 | BackupSettingAuditTest | B2-④ memberVia… | assertThrows(AccessDenied) + 值不变 + 无成功审计行 | 计入（经 VM 调用服务入口，生产链路） |
| setDailyBackupEnabled | S4 | BackupSettingAuditTest | B2-⑤ guestVia… | 同上 | 计入（同上） |
| setDailyBackupEnabled | S7 | BackupSettingAuditTest | B2-⑦ revokedVia… | assertThrows(AccessDenied) + 值不变 + 无成功审计行 | 计入（经 VM 调用服务入口） |
| createBackup | S9 | RoleChangeSessionSecurityTest | oldSessionCannotExecute… | assertThrows(AccessDenied, createBackup(降级旧上下文)) | 计入（R-P1-1 一致性回归） |

**统计口径说明**：① 覆盖格按"服务入口被该状态的真实上下文调用并有拒绝/成功断言"计；经 VM 的测试算入（其内部调用服务入口，属生产调用链）。② 同一格的多个测试方法计 1 格。③ FamilySecurityTest 的 S2 格缺少副作用断言（仅拒绝断言）——不降级认定，缺口由新增矩阵的统一副作用断言补齐。④ `switchClearsSensitiveState…` 经核实断言的是 `authorizedFinanceQueries` 查询拒绝，未触达特权操作，**不计入** S8；S8 行维持全 N。

## 5. 建议新增测试及数量

**新增 1 个测试类**：`security/PrivilegedGuardNegativeTest.java`（预计 12–14 个测试方法，内部循环覆盖 **74 格** + 副作用断言）。

**结构设计**（利用"守卫是第一条语句"的事实——负例探针只需合法形参，无需真实业务产物）：

1. **夹具**：`@TempDir` 合成账本 + A/B/D（随机凭据）+ 第二管理员 C（供 S9）+ 每操作一份"合法形参"（restore/rollback/verify/cleanup/delete 用真实登记记录的 id；adopt 用备份目录内合法文件；executeImport/undoImport 用占位 preview/batchId——守卫先行，占位值不会被触达）。
2. **负例探针表**：`Map<Integer操作, Function<AccessContext, ?>>`，对 S2–S9 逐状态调用并断言异常类型：
   - S2 → `BusinessException`（消息含"再次验证"）；S3/S4/S5/S6/S7/S8/S9 → `AccessDeniedException`
3. **副作用断言（每次负例调用后）**：账单数不变、`backup_record` 行数与文件列表不变、`import_batch` 数不变、设置值不变、该动作**无新增 SUCCESS 审计行**（对齐 R-P1-2 后的归属语义：拒绝零审计）。
4. **S6 过期会话构造**：`UPDATE auth_session SET expires_at = <过去> WHERE identity_id = ?`（合成 SQL 篡改，参数绑定）——无需 Clock 重构。
5. **S9 构造**：A 将 C 降级（R-P1-1 修复后其会话已吊销）→ C 旧上下文探针——同时回归 R-P1-1 在全部十操作上的一致性。
6. **`auditLogs` 单独方法**：S3/S4/S5/S6/S7 负例 + S1 正向（admin 只读可用）。
7. **正向控制不在新类重复**：十操作的 S1 格复用既有测试（§3），新类仅对 createBackup 保留一个正向冒烟（防止夹具本身失效）。

## 6. 数据和文件系统副作用断言（安全测试要求落实）

每个负例调用前后比对：

| 断言 | 覆盖的授权书要求 |
|---|---|
| `SELECT COUNT(*) FROM txn` 不变 | 未授权调用不改变业务数据 |
| `backup_record` 行数 + `backupDir` 文件清单不变 | 不创建/删除/覆盖备份 |
| `import_batch` 行数不变 | 导入域零写入 |
| `app_setting` 中 `backup.daily.enabled` 不变 | 设置不被未授权修改 |
| 对应动作 SUCCESS 审计行计数不变 | 不产生虚假成功审计 |
| 异常类型与业务消息（非文件系统裸异常） | 拒绝发生在危险文件操作之前 |

## 7. 隔离测试环境方案

- `@TempDir` + `TempDb.paths` 合成账本（与既有特权测试同一夹具风格）；A/B/D/C 随机凭据写入 `test-secrets` 模式文件（不入档）。
- 特殊状态构造：S6 = SQL `expires_at` 篡改（参数绑定）；S8 = `familyCollaborationService.deactivate`；S9 = `familyCollaborationService.changeRole` 降级（同时回归 R-P1-1）；S7 = `authenticationService.logout`。
- 不触碰真实账本/备份/PIN/P0 现场；不依赖 CWD 相对路径（全部 `toAbsolutePath`）。

## 8. 预计修改文件范围（实施轮）

| 文件 | 改动 |
|---|---|
| `src/test/java/com/billing/security/PrivilegedGuardNegativeTest.java` | 新增（唯一测试文件，约 12–14 方法；74 个负例格 × 拒绝断言 + 六类副作用断言，合计约 500+ 运行期断言） |
| 生产代码 | **零改动**（负例只消费现有守卫——"不通过修改生产权限逻辑来迁就测试"） |
| 文档 | 验收报告 1 份（实施轮新增） |

## 9. 未覆盖风险与停止条件

> **实施状态（2026-11-01）**：本设计已按方案实施——新增 `PrivilegedGuardNegativeTest`（12 方法：80 格矩阵全部拒绝 + 六类副作用零差异 + auditLogs 独立核查 + 正向冒烟），生产代码零改动，全量回归 877/0/0/0。详见 `BILLING_V2_PHASE4_PRIV_GUARD_NEGATIVE_ACCEPTANCE.md`。S10 十格仍移交 R-P2-6。

**本轮设计后仍不覆盖（如实记录）**：
1. **S10 切换后旧上下文**（10 格）——移交 R-P2-6 独立评估：`switchTo` 不吊销旧会话、后台持有旧上下文的语义、执行中操作不可中断——均属授权模型设计议题。
2. **TOCTOU**（校验与文件操作之间的替换窗口）——本地单用户模型下接受为残余风险（文档化）。
3. **并发压力下的守卫一致性**（多线程同时触发 authorize）——不在单线程测试矩阵内。
4. **Windows 实机专项**（符号链接等）——沿用路径安全专项的人工清单。

**停止条件（实施轮）**：任一负例格出现"未拒绝"或副作用（即守卫回归/新缺口）→ 立即暂停、按缺陷流程上报，不为凑绿调整断言；需要改生产代码才能通过的格子 → 单独评估是否为新缺陷（预期不需要——守卫代码已存在，负例只做断言）。

## 10. 下一轮实施建议

1. 批准本设计 → 实施轮新增 `PrivilegedGuardNegativeTest`（预计 853→865 基线上再加 12–14 方法，总量按实测）。
2. 执行顺序：夹具与探针表 → S5/S3/S4（最便宜的拒绝格）→ S2/S6/S7/S8/S9 → 副作用断言 → 全量回归 + 全新克隆复验。
3. 完成后 R-P2-8 可关闭；**遗留**：R-P2-6（竞态，含 S10 与执行中操作不可中断）、两页面 JavaFX 人工验收、Mimosa 完整扫描、第四阶段最终综合验收。
