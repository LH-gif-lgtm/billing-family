# Billing V2.0 — PRIV-BACKUP-ACCEPTANCE-01 之 P1 定向修复验收记录

- 修复时间：2026-10-31
- 授权：用户 2026-10-31「第四阶段特权安全 P1 定向修复任务」批复（R-P1-1、R-P1-2 定向复现与最小修复；R-P2-3/R-P2-5 只读核查；定向测试；隔离验证；不批准全面 P2 开发、100 格实测、正式数据恢复、第五阶段）
- 基线：分支 `phase4-local-intelligence`，修复基于 HEAD `102aa2a`；标签 `billing-phase4-complete` → `92f4f0d` 未动；工作区含未提交的特权安全审查报告（未覆盖）
- 红线遵守：未触碰正式 dist/真实账本/真实 PIN/正式备份/P0 现场；未改 Schema；未删除或弱化既有测试断言；未提交 Git

---

## 1. R-P1-1 管理员降级会话残留：复现与修复

### 1.1 隔离复现（修复前红测，全部为合成账本）

夹具：`RoleChangeSessionSecurityTest`（`@TempDir` 合成账本；A=管理员、C=第二管理员、B=成员；各自真实 `authenticate` 会话）。修复前运行 13 项定向测试，**5 项失败、0 错误**，失败即复现：

| 失败用例 | 复现证据（断言消息） |
|---|---|
| `oldSessionFailsRequireActiveSessionAfterDemotion` | `降级后 auth_session 不应残留有效会话：[ACTIVE]` |
| `oldSessionCannotExecutePrivilegedOpsAfterDemotion` | `被降级管理员的旧上下文不得通过特权入口 ==> Expected AccessDeniedException to be thrown, but nothing was thrown`（C 的旧上下文成功调用了 `createBackup`） |
| `everySessionOfDemotedAdminIsRevoked` | 双会话场景下旧上下文仍通过会话校验 |

数据库状态记录：降级后 `auth_session` 中 C 的会话行仍为有效（`revoked_at IS NULL`），`user_identity.role` 已变为 MEMBER——角色与会话状态不一致即缺陷本体。其余 6 项（降级前特权有效、重登录取新角色、再验证不恢复权限、失败变更不吊销、末位管理员保护、B 会话不受波及）修复前即通过。

### 1.2 最小修复（1 处）

`src/main/java/com/billing/security/AuthenticationService.java` `changeRole`：角色更新与目标身份**全部会话吊销**放入**同一事务**：

```java
transactions.inTransaction(() -> {
    repository.updateIdentity(identityId, role, target.status(), target.requiresSetup(), now());
    repository.revokeSessions(identityId, now());
    return null;
});
```

逐项确认（授权书第二检查点清单）：

| 要求 | 依据 |
|---|---|
| 事务一致性 | `updateIdentity` 与 `revokeSessions` 同一 `inTransaction`；`revokeSessions` 即 `UPDATE auth_session SET revoked_at=? WHERE identity_id=? AND revoked_at IS NULL`（按 identity_id 全量、只动未吊销行） |
| 目标身份旧会话全部失效 | 定向用例 3/6（单会话与双会话）绿 |
| 被吊销上下文过不了 `requireActiveSession` | 同上（DB 校验 `isSessionActive`） |
| `reverify` 不能恢复旧 ADMIN 权限 | `reverify → authenticate` 读取**当前** `user_identity.role`（MEMBER），新上下文角色即 MEMBER；定向用例 5 绿 |
| 重新登录只能取得新角色 | 定向用例 4 绿（`assertEquals(FamilyRole.MEMBER, fresh.role())`） |
| 管理员正常切换与成员登录不受影响 | 吊销按 `identity_id` 精确圈定；定向用例 9（B 会话不受波及）+ 既有 FamilySecurityTest 12 项全绿 |
| 末位管理员保护不回归 | 保护判断在事务**之前**抛出（不进入吊销）；定向用例 7/8 绿 + 既有 `lastActiveAdministratorCannotBeDemoted` 全绿 |
| 失败的角色变更不产生意外吊销 | 异常在事务开启前抛出 → 回滚语义不触及会话；定向用例 7 绿 |
| 不会错误吊销其他成员 | `revokeSessions` 带 `identity_id` 条件；定向用例 9 绿 |

**并发边界（授权书特别检查项，如实单独报告）**：吊销能阻断"下一次"特权入口调用——每个特权入口先执行 `requireActiveSession`。**正在执行中的 restore（文件级、连接已关闭、秒级耗时）无法被吊销中断**，它在入口已通过授权；其保护仍依赖确认词 + PRE_RESTORE 快照 + 自动回滚。此为文件级操作的固有属性，按授权要求单独报告，不扩大为全局权限重构。

## 2. R-P1-2 RESTORE 操作者审计：复现与修复

### 2.1 调用链确认（授权书第一检查点）

`PrivilegedOperationsService.restore(actor)`（authorize 三连）→ `RestoreService.restore(actor, recordId, confirmation)` → 第⑩步 `writeRestoreAudit(...)` → 恢复后数据库 `audit_log`。

旧签名准确位置：`RestoreService` 原 `writeRestoreAudit(Path, BackupRecord, String, long)` 内 `tempAudit.success(AuditAction.RESTORE, ...)`——**无 actor**，operator 落为 `local`。修复前红测证据（2 项）：

- `restoreAuditRowCarriesAdminIdentity`：`RESTORE 行 operator 必须是执行恢复的管理员（R-P1-2） ==> expected: <identity:1> but was: <local>`
- `rollbackRestoreAlsoAttributed`：`回滚恢复的 RESTORE 行 operator 必须是执行者（R-P1-2） ==> expected: <identity:1> but was: <local>`

### 2.2 最小修复（1 处）

`src/main/java/com/billing/backup/RestoreService.java`：`writeRestoreAudit` 增加 `AccessContext actor` 参数（restore 入口的同一个值），审计调用改为 `tempAudit.success(actor, AuditAction.RESTORE, ...)`。未从恢复后的库推断操作者、未读 SecuritySession；恢复事务、安全校验、自动回滚、审计失败容错语义不变。该行仍写入恢复后的库（文件级恢复的固有语义，已在方法 javadoc 说明）。

### 2.3 定向测试（修复后全绿）

| 用例 | 断言 |
|---|---|
| `restoreAuditRowCarriesAdminIdentity` | 恢复后库恰 1 条 RESTORE 行，operator = `identity:<A>`；业务数据回到备份时点（1 笔） |
| `preRestoreAuditStaysInReplacedDatabase` | PRE_RESTORE 的 BACKUP_CREATE 行留在 `.replaced_` 旧库且 operator = `identity:<A>`（既有设计不变） |
| `failedRestoreLeavesNoFalseSuccessRow` | 恢复失败自动回滚后，原库 0 条 RESTORE 行、数据仍是操作前 2 笔 |
| `rollbackRestoreAlsoAttributed` | 回滚恢复后当前库恰 1 条 RESTORE 行，operator = `identity:<A>`，数据回到恢复前 2 笔 |

未修改任何历史审计行（修复只影响新写入行的 operator 派生）。

## 3. R-P2-3 / R-P2-5 路径边界只读核查（八问）

| # | 问题 | 结论（代码依据） |
|---|---|---|
| 1 | 文件名/记录路径能否构造绝对路径？ | **能（代码层面）**。VM 层 `DataSafetyViewModel:191 backupDir.resolve(fileName)` 对绝对路径参数原样返回；服务层 `adoptOrphan` 无包含校验；restore 使用 `backup_records.filePath()` 存储值 |
| 2 | `..` 能否越出目录？ | **能（同上两处）**；对比：delete/cleanup 有 canonical 校验并拒绝 |
| 3 | 符号链接/junction 影响？ | delete/cleanup 用 `toRealPath` 归一 ✓；adopt/restore 不做 real-path 判断，junction 指向的文件会被跟随（复制内容） |
| 4 | 服务层是否独立验证 canonical/real path？ | `deleteManually` ✓（双保护）、`cleanup` ✓（条件 4）；**`adoptOrphan` ✗、`requireValidRecord`/restore ✗** |
| 5 | 不依赖 UI 的正式入口？ | **无**。生产调用方仅：`PrivilegedOperationsService`（authorize 后）、`RestoreService.rollbackToReplaced`（内部，路径来自数据目录 `replaced_` 前缀过滤 ✓）、`BillingCli`（CLI 开发工具，非正式发行路径） |
| 6 | 路径经 DB 历史记录间接影响？ | **是**。`backup_records.filePath` 决定 delete/restore 目标；`deleteManually` 注释明确承认该威胁（故有校验）；restore/adopt 缺同等防线 |
| 7 | 对恢复目标/登记/财务数据的影响？ | restore：任意路径文件会被复制覆盖库位 → 完整性 + 余额核对失败 → **自动回滚**（安全失败，T-Rst-02 已覆盖）；若文件恰为另一份内部一致的合法 Billing 库则会被接受（语义上等同用户选择的备份）。adopt：仅新增登记行，不动现有数据 |
| 8 | SQLite 完整性 + 余额校验是否足以兜底？ | 足以拒绝非 Billing/损坏/账实不符文件；无法也不应拒绝"另一份内部一致的合法 Billing 库"。**结论：无越界升级必要，维持 P2**；建议下一轮给 `adoptOrphan` 与 `requireValidRecord` 补 canonical 包含校验（与 `deleteManually` 同款），并让 VM 对绝对路径/`..` 直接拒绝 |

## 4. 修改文件清单（本轮全部改动）

| 文件 | 改动 |
|---|---|
| `src/main/java/com/billing/security/AuthenticationService.java` | R-P1-1：`changeRole` 事务化 + 目标会话全量吊销 |
| `src/main/java/com/billing/backup/RestoreService.java` | R-P1-2：`writeRestoreAudit` 贯穿入口 actor |
| `src/test/java/com/billing/security/RoleChangeSessionSecurityTest.java` | 新增 9 项定向测试 |
| `src/test/java/com/billing/backup/RestoreAuditAttributionTest.java` | 新增 4 项定向测试 |
| `docs/phase4/BILLING_V2_PHASE4_PRIVILEGED_BACKUP_SECURITY_REVIEW.md` | R-P1-1/R-P1-2 状态更新为已修复 |
| `docs/phase4/BILLING_V2_PHASE4_PRIVILEGED_P1_FIX_ACCEPTANCE.md` | 本文档（新增） |

## 5. 回归结果（Surefire XML 实测）

- 定向测试（修复前）：13 项中 **5 失败 0 错误**（精确复现两个 P1，其余 8 项通过）
- 定向测试（修复后）：**13/13 全绿**
- 全量 `mvn -B clean verify`：**BUILD SUCCESS（2m33s）**；Surefire XML 实测 **87 套件 / 843 tests / 0 失败 / 0 错误 / 0 跳过**（= 基线 830 + 新增 13，逐套件解析非沿用历史值）
- 隔离合成环境核查：定向测试全程使用 `@TempDir` 合成账本；会话表（`auth_session`）与角色表（`user_identity`）状态由测试直接断言

## 6. 结论与建议

- **建议关闭 R-P1-1、R-P1-2**：复现→最小修复→定向 13 项→全量 843 全绿，闭环完整；两项修复均为最小改动（各 1 处），未触碰 Schema、恢复架构、通用守卫。
- **并发边界遗留（如实记录）**：会话吊销不中断执行中的文件级 restore；既有三重保护（确认词/快照/回滚）不变。如需进一步收紧，属新设计议题，不在本轮范围。
- **剩余未完成的特权操作验收**（对应审查报告 §8 隔离验收方案）：10 操作 × 10 状态完整矩阵实测、守卫负例测试补全（R-P2-8）、P2 加固轮（R-P2-3/4/5）、桌面端三身份操作矩阵——均待单独授权。
- 本轮全部改动**未提交 Git**，待用户审查后归档。
