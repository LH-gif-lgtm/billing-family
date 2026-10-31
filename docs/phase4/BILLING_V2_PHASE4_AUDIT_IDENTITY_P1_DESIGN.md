# Billing V2.0 — P1 审计操作者身份缺失：机制审查与修复设计

- 设计时间：2026-10-31
- 实施状态：**已按用户 2026-10-31 授权实施（P1-A/B/C/D 检查点全部完成）；R3（2026-10-31）最终定稿——实施差异见各节补注，最终分类见第 11 节**
- 设计基线：分支 `phase4-local-intelligence`，HEAD `4187f3e`（工作区含分类 P0 已归档提交）
- 缺陷编号：**AUDIT-OPERATOR-P1**（全局写入权限审计报告 §7 确认的系统性问题）
- 本文档性质：**只读审查 + 设计方案**。未修改任何业务代码、测试或数据库；未执行迁移；未提交 Git。

---

## 1. 当前审计机制调用图

### 1.1 写入路径

```
[UI/ViewModel] → [守卫层：requireWriter / requireModify / requireAdmin / requireRecentVerification]
      → [业务事务（BR-1010：审计与业务同事务提交）]
            → audit.success(action, targetType, targetId, before, after)
                  └─ AuditService.write()
                        └─ new AuditLog(…, operator = AuditLog.OPERATOR_LOCAL /* 硬编码 */, …)
                              └─ AuditLogRepository.insert()
                                    └─ ps.setString(10, operator == null ? "local" : operator)

[失败路径] → audit.failure(action, …)（BR-1011：独立事务，内部再失败仅 WARN）
      └─ 同一 write() → operator 同样硬编码 "local"
```

### 1.2 调用点清点（全量，`grep audit.success/audit.failure`）

| 服务 | success | failure | 审计调用点处 actor 是否在作用域 | 备注 |
|---|---:|---:|---|---|
| FamilyFinanceService | 2 | 0 | **有**（savings/visibility 方法均持 actor） | 已在 payload 手工嵌入部分身份信息 |
| FamilyCollaborationService | 7 | 0 | **有**（全部持 actor） | 唯一在 payload 嵌入 `actorIdentityId` 的服务 |
| CategoryService | 4 | 0 | **有**（P0 修复后持 WriteIdentity 会话上下文） | |
| TransactionService | 6 | 0 | **无**（被 FamilyFinanceService 门面授权后 actor 被丢弃） | TXN_CREATE/UPDATE/VOID/BATCH_VOID/UNVOID/BALANCE_ADJUST |
| AccountService | 5 | 0 | **无**（同上） | |
| RecurringService | 9 | 0 | **无**（同上） | 含 RECURRING_GENERATE/CONFIRM/SKIP/EXPIRE |
| BudgetService | 6 | 0 | **无**（同上） | |
| MemberService | 5 | 0 | **无**（legacy 路径；家庭模式实际写身份经 FamilyCollaborationService） | |
| ImportService | 2 | 1 | **无**（`execute(preview, profileId)` / `undoBatch(batchId, reason)` 无 actor；PrivilegedOperationsService `authorize(actor)` 后丢弃） | |
| SettingService | 1 | 0 | **无**（当前 UI 仅写外观键 ui.theme / ui.font.scale） | |
| BackupService | 3 | 2 | **部分**：用户触发路径经 PrivilegedOperationsService（actor 被丢弃）；**启动自动备份 `runStartupBackupIfNeeded` 天然无成员身份** | 唯一真实的"系统上下文"审计来源 |
| 合计 | **52** | **3** | | |

### 1.3 关键机制事实（设计依据）

1. `AuditService.write()` 是 operator 的**唯一来源**：`AuditLog.OPERATOR_LOCAL` 硬编码（AuditService.java `write()` 方法）；`AuditLogRepository.insert` 对 null 兜底为 `"local"`（AuditLogRepository.java:51）。
2. `operator` 列为 TEXT、可空；**全工程没有任何查询/过滤/UI 展示引用它**（仅 insert 写入）——改变其取值格式无兼容性风险。
3. `AccessContext` 已携带归档所需的全部字段：`sessionId / identityId / householdId / memberId / role / authenticatedAt / lastVerifiedAt`。
4. `PrivilegedOperationsService` 存在**"先授权、后丢弃"**模式：`createBackup/restore/rollbackRestore/verifyBackups/cleanupBackups/deleteBackup/executeImport/undoImport` 均 `authorize(actor)` 后调用无 actor 的内层方法——审计身份正是在这些边界丢失的。
5. 后台任务现状：唯一在无会话上下文产生审计的是**启动自动备份**（`runStartupBackupIfNeeded`）；`runAuthorized` 分析流水线为只读，不产生审计写。不存在"后台任务写业务数据"的场景。
6. 权限拒绝（AccessDeniedException）**完全不产生审计**：守卫在 audit 调用之前抛出。

---

## 2. 操作者身份缺失的具体影响

1. **不可归因**：任何一行审计都无法回答"是哪位成员做的"。实测案例：访客越权停用分类（PERM-P0-CATEGORY-01 修复前）的三条 `CATEGORY_DEACTIVATE SUCCESS` 记录，事后无法从审计定位到访客会话——若非桌面截图佐证，事件将不可追溯。
2. **成员间不可区分**：管理员 A 与访客 D 的合法操作在审计层面完全相同（同为 `local`）。
3. **payload 补偿不完整且不统一**：仅 FamilyCollaborationService 把 `actorIdentityId` 塞进 JSON；其余 45+ 个调用点连 JSON 里都没有。查询者必须知道"哪些服务的 JSON 里可能有"，不可依赖。
4. **无法支撑后续能力**：按成员过滤操作日志、"我的操作历史"、异常操作告警——全部以可归因为前提。
5. **失败/拒绝路径完全空白**：`failure` 仅有 3 处（备份/导入），权限拒绝零记录。

---

## 3. 候选方案与优缺点

### 方案 A：AuditService 增加 actor 重载，调用点显式贯穿（推荐）

`AuditService` 新增重载：

```java
public void success(AccessContext actor, AuditAction action, String targetType,
                    Long targetId, Object before, Object after)
public void failure(AccessContext actor, AuditAction action, String targetType,
                    Long targetId, String errorCode, String message)
```

operator 派生规则（集中在一个私有方法，无散落拼接）：

```java
private static String operatorOf(AccessContext actor) {
    return actor == null ? AuditLog.OPERATOR_LOCAL          // 系统上下文（启动备份等）
                         : "identity:" + actor.identityId(); // 具名成员操作
}
```

调用点按第 1.2 节清**显式贯穿**：凡 actor 在作用域内的调用点改用重载；"先授权后丢弃"的边界（PrivilegedOperationsService→Backup/Restore/Import、FamilyFinanceService→五个内层服务）把 actor 传下去。

- **优点**：身份来自**实际通过授权检查的那个 actor 值**（入口捕获、随调用链传递），天然满足"审计身份与授权上下文一致""身份切换后旧任务不错误归属""不依赖线程/当前会话推断"三条硬要求；无 Schema 变更、无迁移；改动有清晰边界（见第 6 节清单）。
- **缺点**：涉及 12 个文件、约 55 个调用点的参数贯穿（设计期预估；实施结果见 §6.2 补注与第 11 节）；存在过渡期（未贯穿的调用点仍为 `local`，需在文档中列明清单直至收尾——过渡期已随实施完成关闭）。

### 方案 B：AuditService 会话感知（零调用点改动）——不推荐为主方案

`AuditService` 注入 `SecuritySession`，`write()` 读 `currentOrNull()` 派生 operator。

- **优点**：改动最小（1 个文件），55 个调用点自动全覆盖。
- **缺点**：**正中被禁止的模式**——归因取决于"写审计那一瞬间谁是当前会话"，身份切换、后台任务、会话轮换都可能把旧操作记到新成员头上（要求 3/4 明文禁止）；与分类 P0 修复确立的"入口捕获、显式传递"哲学相悖。即便加 generation 快照缓解，也只能证明"同代"，不能证明"同人"。
- **结论**：仅可在方案 A 的过渡期作为**临时兜底**（并明确标注），不作为最终形态。

### 方案 C：Schema V3 新增 `operator_identity_id` 列——暂缓

- **优点**：关系型最干净（整型列、可索引、可外键语义）；查询/统计按身份最自然。
- **缺点**：需要 V3 迁移 + RowMapper 变更 + 历史行回填策略；而现有 `operator` TEXT 列空闲且零查询依赖——**当前没有需要按身份列过滤/索引的消费者**。为尚未存在的能力提前迁移，成本收益不成立。
- **结论**：暂缓；若未来需要按身份查询/索引，再以 V3 从 `operator` 字符串回填整型列（`identity:<n>` 格式可无损解析），设计上预留了这条路。

---

## 4. 推荐的最小安全方案（方案 A 细化）

> **实施补注**：用户在批准方案 A 的同时作出两项口径收紧——(1) 当前 V2 只有家庭身份模式，
> 不存在合法的匿名分类/业务写入，因此**未采用**本节"无会话调用点保持 local"的过渡兜底作为
> 长期形态（仅系统上下文的启动备份等保留 local）；(2) operator 格式确定为 `identity:<id>`。
> 第 4.3 节 SettingService 的决策 5 为：外观键暂留 local，已核实无敏感键绕过特权服务。

### 4.1 operator 取值语义（归档口径）

| operator 值 | 含义 | 产生场景 |
|---|---|---|
| `local` | 系统上下文（无成员身份）——历史行与新系统行共用 | 启动自动备份（属双路径系统链路，见第 11 节）、迁移/引导写入、以及**最终保留 local 的遗留调用点**（MemberService 五写〔legacy 页面不可达〕、SettingService 外观键、AccountService BALANCE_RECALC〔死代码〕、CLI 工具 null 调用；见第 11 节） |
| `identity:<id>` | 家庭成员身份 `<id>` 的操作 | 一切经守卫授权的成员写操作 |

规则要点：`identity:` 前缀只存 **identityId 数字**，不存姓名/PIN/凭据散列（要求 8：不泄露敏感数据）；姓名映射是**展示时**的职责（读侧 join member/user_identity），不进审计行。

### 4.2 身份传递规则（防错误归属的三条硬规则）

1. **入口捕获**：actor 必须来自**通过守卫检查的同一上下文**——守卫方法（requireWriter/requireModify/…）校验通过后，同一个 `AccessContext` 引用被继续传给审计；不允许审计时另行读会话。
2. **值传递不查会话**：审计行只使用捕获的 actor 字段（identityId 等），不依赖写审计瞬间的会话状态——身份切换/退出不影响已捕获的归属。
3. **同事务落库**：成功审计保持 BR-1010（与业务同事务）；失败审计保持 BR-1011（独立事务）。actor 传递不引入新的事务语义。

### 4.3 各组件落地要点

| 组件 | 落地 |
|---|---|
| `AuditService` | 增加两个 actor 重载；`write()` 增加 actor 参数与 `operatorOf` 派生；旧四参/五参签名保留并委托（actor=null → `local`），避免一次性改全 55 个调用点 |
| `FamilyFinanceService` | 门面把 actor 传入内层服务的被审计写方法（见 6.2 清单） |
| `TransactionService` / `AccountService` / `RecurringService` / `BudgetService` / `MemberService` | 被审计的写方法增加 `AccessContext actor` 参数，审计调用改用 actor 重载 |
| `CategoryService` | 用 P0 修复捕获的 `WriteIdentity.context()` 传给重载 |
| `PrivilegedOperationsService` | 不再丢弃 actor：`BackupService`/`RestoreService`/`ImportService` 对应方法增加 actor 参数 |
| `BackupService` | 用户触发路径（manual backup/delete/verify）用 actor；`runStartupBackupIfNeeded` 传 null → `local`（系统操作如实标注） |
| `FamilyCollaborationService` | 改用 actor 重载；payload 中的 `actorIdentityId` 冗余字段可保留一个版本以兼容既有报告检索，后续清理 |
| `SettingService` | **决策项**：外观键（theme/font）当前无 actor；建议暂留 `local` 并在代码注释标注"外观键、非敏感"，待有敏感键时再贯穿 |
| `ImportService` | `execute/undoBatch` 增加 actor（由 PrivilegedOperationsService 传入）；failure 路径同样带 actor |
| 权限拒绝记录 | **本轮设计为：在五类写入口的守卫抛点补"拒绝审计"**——具体为在守卫抛出 `AccessDeniedException` 前调用 `audit.failure(actor, action, targetType, targetId, "ACCESS_DENIED", …)`。为控制改动面，首期只覆盖家庭模式五大写门面（账单/账户/预算/固定账单/分类），其余路径列为后续项。拒绝记录只含 actor+动作+目标，不含参数细节。**实施补注（R3）**：拒绝审计未随 P1 实施（当前拒绝行为零审计行，AuditIdentityTest 用例 5/6 断言），列为独立后续事项（验收报告 §7） |

### 4.4 明确不做的

- 不伪造/回填历史 `local` 行的身份。
- 不新增测试后门、不按"调用者是否为测试代码"分支。
- 不在 operator 列写姓名、sessionId、PIN 派生物。

---

## 5. Schema 与历史兼容性分析

1. **无需 V3、无需迁移**：`operator` 列（TEXT）已存在且零查询依赖；新格式 `identity:<id>` 与历史 `local` 在同一列共存。
2. **历史行处理**：一行不改。语义上 `local` 的含义从"本机操作"收窄为"系统上下文或归档前行"——在本文档与本节口径中固化，供未来查询者理解。
3. **查询兼容**：`audit_log` 的 UI（设置页操作日志）不展示 operator 列，本次不涉及 UI 变更；若未来展示，按 `identity:` 前缀解析并映射成员名（读侧职责）。
4. **未来升级路径**：需要按身份索引/过滤时，V3 增加 `operator_identity_id INTEGER` 可从存量 `identity:<n>` 无损回填（`CAST(SUBSTR(operator, 10) AS INTEGER)`），届时再单独评审。
5. **风险声明**：若批准方案 A，即批准**复用既有列的取值语义变更**（新增一种取值格式）；这不改变表结构，但按任务书要求在此单独说明。

---

## 6. 预计修改文件清单（方案 A）

### 6.1 核心机制（1 文件）

| 文件 | 改动 |
|---|---|
| `src/main/java/com/billing/service/AuditService.java` | actor 重载 ×2、`operatorOf` 派生、`write()` 加 actor 参数；旧签名委托保留 |

### 6.2 身份贯穿（原计划 11 表格行 / 12 物理源文件；实际 10 表格行 / 11 物理源文件，约 30 个方法签名点）

| 文件 | 贯穿内容 |
|---|---|
| `FamilyFinanceService.java` | 门面 actor 下传：txn 五写、account 五写、budget 四写、recurring 经 recurringService、savings/visibility 审计 |
| `TransactionService.java` | 被审计写方法加 actor（TXN_CREATE/UPDATE/VOID/BATCH_VOID/UNVOID/BALANCE_ADJUST） |
| `AccountService.java` | 同上（ACCOUNT_CREATE/UPDATE/DELETE/DEACTIVATE/ACTIVATE/BALANCE_RECALC） |
| `RecurringService.java` | 同上（RECURRING_* 九类） |
| `BudgetService.java` | 同上（BUDGET_* 六类） |
| `MemberService.java` | 同上（MEMBER_* 五类；legacy 路径） |
| `PrivilegedOperationsService.java` | 不再丢弃 actor：下传 Backup/Restore/Import |
| `BackupService.java` | `backup/verifyAll/delete*` 加 actor；`runStartupBackupIfNeeded` 传 null |
| `RestoreService.java` | 恢复方法加 actor（其内部若有审计调用） |
| `ImportService.java` | `execute/undoBatch` 加 actor（含 failure 路径） |
| `CategoryService.java` / `FamilyCollaborationService.java` | 改用 actor 重载 |

> **实施补注（R3）——原计划与实际实施对照（表格行数与物理文件数分别统计）**：
>
> | 统计口径 | 原计划 | 实际 |
> |---|---:|---:|
> | §6.2 表格条目（行） | 11 | 10 |
> | §6.2 物理源文件 | 12 | 11 |
>
> - 行数与文件数差异的原因：`CategoryService.java` 与 `FamilyCollaborationService.java` 合并在一行但属**两个独立源文件**；`MemberService` 最终剔除，实际贯穿范围减少一行/一个物理文件；`AccountService.BALANCE_RECALC` 未贯穿（死代码），但 `AccountService.java` 本身仍在修改范围内；`AuditService` 的核心机制修改单独统计于 §6.1（1 文件），**不混入**本节数量。
> - 实际改动范围超出本节计划：9 个 ViewModel 与 2 个 CLI 文件的方法签名适配，`ServiceTestBase`/`CrashHarness`/`UiSnapshotTool` 等测试适配——均为签名适配，非审计语义变更。
> - `BackupService.java`/`RestoreService.java` 的实际修改位于曾被 `.gitignore:15` 误伤的 `backup/` 源码包——归档轮已修复 `.gitignore`（授权书检查点 A），五个 backup 文件随第一笔提交入库（详见验收报告 §4.3）。
> - 本节对 `RestoreService` 的计划注"其内部若有审计调用"——实施核实：RestoreService 本身无审计调用行，其 actor 经 PRE_RESTORE 备份链落到 `BackupService` 的调用点（:115/:142/:405）。

### 6.3 测试（2 新 + 若干既有断言增强）

| 文件 | 内容 |
|---|---|
| `src/test/java/com/billing/security/AuditIdentityTest.java`（新增） | 第 7 节矩阵 |
| 既有服务测试 | 断言增强：成功写入后审计行 operator 匹配执行身份（不改旧断言语义，仅补字段断言） |

---

## 7. 自动化测试矩阵（CategoryAuthorizationTest 同级风格）

| # | 用例 | 断言 |
|---|---|---|
| 1 | 管理员写账单/账户/分类/预算/规则/储蓄目标 | 对应审计行 `operator == "identity:<adminId>"` |
| 2 | 普通成员同类写 | `operator == "identity:<memberId>"` |
| 3 | 同一事务多行审计（如停用父类连带子类） | 每行 operator 一致且等于执行者 |
| 4 | 访客写被拒（五类入口） | 默认不产生审计行；若启用拒绝审计：FAILURE 行 operator=访客 identity，且**无任何业务写入** |
| 5 | 无会话（启动备份等系统操作） | operator == `local` |
| 6 | 会话吊销/过期后尝试写 | 业务拒绝；不产生 SUCCESS 行 |
| 7 | 成员切换竞态：A 的写事务排队期间切到 B | 审计行仍归属 A（事务内身份复查与审计一致） |
| 8 | 身份停用后旧上下文写 | 业务拒绝；不产生 SUCCESS 行 |
| 9 | 历史行不变 | 存量 `local` 行原样（迁移前快照比对） |
| 10 | 失败审计独立性 | `audit.failure` 独立事务语义保持（BR-1011），operator 带触发者或 `local`（系统检测类） |
| 11 | 敏感数据扫描 | operator 列与新增审计 payload 不含 PIN/凭据散列/私人交易明细 |
| 12 | 非家庭/引导路径 | 无会话调用旧签名仍为 `local`（兼容不回归） |

---

## 8. 真实 JavaFX 验收方案（批准实施后执行）

1. **环境**：新建隔离账本副本（沿用 `%TEMP%` 独立目录模式，合成 A/B/D 与随机凭据，凭据不入档）；六项启动前确认（目录/合成性/jar 哈希与回归构建一致/Git 无意外/无正式实例/数据目录隔离）。
2. **操作矩阵**（每步截图 + 操作前后审计表摘要）：
   - A：记一笔、建分类、手动备份 → 三条审计行 operator = `identity:<A>`；
   - B：记一笔、建分类 → operator = `identity:<B>`；
   - D：尝试写（按钮禁用）→ 无新审计行；如启用拒绝审计则出现 FAILURE 行且 operator = `identity:<D>`；
   - A→B 成员切换瞬间前后各一笔操作 → 两行 operator 分别归属 A/B（不串）；
   - 重启应用（启动自动备份）→ 该行 operator = `local`（系统操作如实标注）。
3. **通过标准**：全部成员操作行可归因；系统行如实标注 `local`；零未授权写入；历史行未变。

> **实施补注（R3）**：本节方案已执行（隔离账本 `%TEMP%\Billing-audit-p1-review`）。结果：D 访客项**通过**；A/B 的写入归属证据因再次验证对话框自动化受限**未完成**（服务层归属由 AuditIdentityTest 覆盖）。详见验收报告 §6。

---

## 9. 数据安全与回滚方案

- **数据安全**：operator 列只存 `local` 或 `identity:<整数>`；不写姓名、PIN、会话 id、凭据散列、私人交易明细。审计行的 before/after JSON 维持现状（本次不扩大其内容）。
- **事务安全**：actor 传递是纯值传递，不新增 I/O；成功审计仍与业务同事务（要么都有要么都没有）；失败审计独立事务的容错语义不变。
- **回滚**：方案 A 无 Schema 变更、无数据迁移——回滚 = revert 提交即可；新格式行（`identity:<n>`）留在库中无害（查询不解析它），如需统一可事后将 `identity:` 前缀行批量改回 `local`（单独授权的数据操作，本设计不执行）。
- **审计自身的失败**：沿用 BR-1011 的"只记 WARN 不掩盖"语义；actor 传递不改变该行为。

---

## 10. 剩余风险与决策记录

### 10.1 剩余风险

1. **过渡期混合状态**：贯穿完成的调用点产生 `identity:<n>`，未贯穿的（SettingService 外观键等）仍为 `local`——第 6.2 节收尾清单必须在实施完成前保持更新，避免"看起来全覆盖"。**已关闭（R3）**：贯穿完成，最终保留 local 的调用点已固化（第 11 节），不存在"未贯穿待收尾"状态。
2. **拒绝审计的口径**：首期只覆盖五大写门面的 `AccessDeniedException`；守卫组件级（requireModify 等通用点）的拒绝审计会产生大量重复行，需产品口径再定。
3. **身份删除后的可读性**：`identity:<n>` 在对应身份被删除后仍是合法引用（id 不复用）；展示层映射名字时需处理"已删除身份"。
4. **并发写锁下的审计一致性**：事务内复查模式（分类 P0 引入）与 actor 捕获叠加后，极端竞争下写事务会因身份复查失败而回滚——这是设计意图（宁可失败不可错归因），但需在验收中确认无高频误回滚。
5. **本设计不覆盖**：审计日志的保留策略/轮转、按身份的查询 UI、`Json.toAuditJson` 的内容审查——各自独立事项。

### 10.2 已批准决策（历史记录——2026-10-31 授权时定案，R3 归档标注）

以下六项在用户 2026-10-31 的实施授权中全部定案，**不再处于待批准状态**：

1. **方案选择**：**已批准方案 A**（显式贯穿）及第 6 节文件清单（实施差异见 §6.2 补注）。
2. **operator 格式**：**定为 `identity:<id>`**（§4.1；双字段备选未采用）。
3. **系统操作标记**：**保留 `local`**（与历史连续；未引入 `system` 标记）。
4. **拒绝审计范围**：**定为首期五大写门面**（该项实施另立轮次，未随 P1 实施，见 §4.3 补注）。
5. **SettingService 外观键**：**暂留 `local`**（最终保持，见第 11 节）。
6. **实施节奏**：**一次贯穿全部文件**（MemberService 剔除后实际为 10 文件，见 §6.2 补注）。

---

## 11. 最终实施状态（R3 定稿，2026-10-31）

56 个物理审计调用行的最终分类（逐行矩阵见验收报告 R3 §3 与附录 A）：

- **45 恒 identity**：生产应用中所有可达调用方均传经守卫的非空 actor（其中 14 行全代码零 null 调用方，含间接链核查）。
- **4 双路径**：`BackupService:115/:142/:260/:405`——启动备份、CLI 备份/恢复链、备份列表刷新重校验等系统链路以 null 触发（`local`）；管理员操作链路以 actor 触发（`identity:<adminId>`）。
- **7 始终 local（最终保留，不实施 actor 贯穿）**：
  - `MemberService` 五写——legacy 成员页不可达（NavItem.MEMBER → family_center.fxml），家庭模式写身份走 FamilyCollaborationService（已贯穿）；
  - `SettingService` 外观键（ui.theme / ui.font.scale）——非敏感键，setDailyBackupEnabled 走 PrivilegedOps（已贯穿）；
  - `AccountService` BALANCE_RECALC——死代码（`recalculateBalances()` 零调用者）。
- **启动自动备份**不属于上述 7 行——它是 4 双路径之一（生产可达的系统链路，如实记录 `local`）。
- **CLI 开发工具**（`BillingCli` / `DemoDataSeeder`）以 null 调用服务层产生的审计行为 `local`——它们不是正式发行应用的成员操作，属文档化例外。
- **fail-safe 方向**：任何 null 传参只产生 `local`（诚实系统记录），不存在误归属他人的可能。

---

## 证据索引

- 机制核对：`AuditService.java`（write 硬编码）、`AuditLog.java`（OPERATOR_LOCAL 常量）、`AuditLogRepository.java:40/51`（insert 与 null 兜底）、`AccessContext.java`（身份字段）
- 调用点清点：`grep -rn "audit.success|audit.failure" src/main/java` → 52 success + 3 failure（BackupService×2、ImportService×1）
  - **R2 勘误（2026-10-31，验收阶段复核）**：设计期清点漏计 1 行 success，实际为 **53 success + 3 failure = 56 行**；最终分类 45 恒 identity + 4 双路径（BackupService 启动备份链路 :115/:142/:260/:405）+ 7 始终 local。逐行矩阵见 `BILLING_V2_PHASE4_AUDIT_IDENTITY_P1_ACCEPTANCE.md`（R3）§3 与附录 A
- "授权后丢弃"边界：`PrivilegedOperationsService.java:34-80`（createBackup/restore/executeImport 等 `authorize(actor)` 后调用无 actor 内层方法）
- 无会话审计来源：`BackupService.runStartupBackupIfNeeded`（启动自动备份）
- 查询依赖核查：`operator` 列在 AuditLogRepository/全 UI 无任何读取或过滤
