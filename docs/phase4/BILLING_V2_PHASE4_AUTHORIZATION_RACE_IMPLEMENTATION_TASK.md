# Billing V2.0 — R-P2-6 授权竞态专项正式实施任务书

> **修订记录 R2（2026-11-01）**：依据最终实施前审查（`BILLING_V2_PHASE4_AUTHORIZATION_RACE_FINAL_REVIEW.md`）补齐**吊销失败安全处理**——`switchMember` 采用两级失败阶梯（回滚到 previous → fail-closed 强制重登录），新增 A 组失败注入用例（②⑧）；ShellController 计划同步更新。v1 的原始决策记录全部保留；除本节标注外其余内容未改动。

- 编制时间：2026-11-01
- 性质：**实施任务书编制**（本文件不是实施授权；未修改生产代码/测试/Schema；未提交 Git）
- 上游设计：`BILLING_V2_PHASE4_AUTHORIZATION_RACE_DESIGN.md`（只读审查，2026-10-31）
- 批准后方可行使本任务书赋予的实施权限；实施时按 §17 检查点 A→J 逐阶段执行，未经逐阶段授权不得跳越

---

## 1. 项目基线

实测核对（2026-11-01）：分支 `phase4-local-intelligence`；HEAD `a9e1256`（链 `4a124af → 5761161 → a9e1256`）；工作区仅含未提交设计文档 `BILLING_V2_PHASE4_AUTHORIZATION_RACE_DESIGN.md` 与本任务书（两份文档均不入实施轮改动清单）；标签 `billing-phase4-complete` → `92f4f0d`；发行包 `2045df44…`；回归基线 90 套件 / 877 / 0 / 0 / 0。

实施轮开工前必须重新核对全部基线；任何不一致 → 停止上报（不得 reset/clean/checkout）。

## 2. 设计审查报告引用

以 `BILLING_V2_PHASE4_AUTHORIZATION_RACE_DESIGN.md` 为唯一上游结论源（本会话第一手源码审查）：架构事实 A–D、S10 十格表、C1/C2/C3 三时点分析、风险 R-P2-6-a/b/c/d、方案 A/B/C 对比与推荐（方案二）。本任务书在其基础上细化到可实施粒度，**不推翻其任何结论**。

**R2 增补上游**：`BILLING_V2_PHASE4_AUTHORIZATION_RACE_FINAL_REVIEW.md`（2026-11-01）——吊销失败边界（F1/F2 失败点、两级阶梯、终态不变量）以源码行号核实（SecuritySession.java:29-33、AuthenticationService.java:165-167、FamilySecurityRepository.java:181-187、ConnectionManager.java:209）。

## 3. 当前架构（源码核实，含行号）

| 组件 | 关键事实（行号以当前 HEAD 为准，另附方法名） |
|---|---|
| `SecuritySession` | `switchTo(next)` :29-33 = requireActiveSession(next) → clearSensitiveState（current=null → generation++ → 清敏感监听器）→ current=next；**不吊销发起者旧会话**；`adoptReverified` :36-41 = 校验 → 发布 → **logout(previous)**；`logout` :43-49 = current=null → generation++ → 吊销旧 |
| `AuthenticationService` | `logout(AccessContext)` :165-167 → `repository.revokeSession(sessionId, now)`（**按 sessionId 精确吊销单行**）；`revokeSessions(identityId, now)`（批量，FamilySecurityRepository:153）——**本专项禁止使用批量**；`requireActiveSession` :159-163（DB 行校验：sessionId+identityId+未吊销+未过期）；`requireRecentVerification` :143-147（context 快照 5 分钟）；`changeRole` :190-199（R-P1-1 后同事务吊销目标全部会话） |
| `AccessContext` | 不可变 record（:7-15）——捕获后不可篡改，可安全跨线程传递 |
| `ShellController` | `switchMember` :136-146：`MemberLoginDialog.show` → `switchTo(selected.get())` :142 → refreshIdentity → select(DASHBOARD)；**无 logout(previous)**（发现 D1 缺口） |
| `FxBackgroundTasks` | 单线程串行 worker（:11-15，"billing-background-worker"，daemon）；`submit(work, onSuccess, onFailure)`；work 在出队时执行；回调在 FX 线程 |
| `DataSafetyController` | `runAction` :369-377：loading 防重入 → `reverify()` :393-400（**无条件弹 PIN** → adoptReverified）→ `FxBackgroundTasks.submit(action, …)`；action 内部在 **worker 出队时** `session.requireCurrent()` |
| `DataSafetyViewModel` | 8 个写方法在家庭分支调 `session.requireCurrent()`：backupNow :152-156、verifyAll :163-165、cleanup :171-173、deleteBackup :179-184、adoptOrphan :190-193、restore :229-232、rollbackToReplaced :238-242、setDailyBackupEnabled :260-268（R-P2-4 后） |
| `PrivilegedOperationsService` | 11 方法，`authorize()` 三连为第一条语句；`setDailyBackupEnabled` :82-88 已传 actor（R-P2-4） |
| `RestoreService` | 十步流程（closeConnections→rename→copy→校验→余额→RESTORE 行→reopen；失败自动回滚）——连接关闭后无 DB 校验点 |

## 4. 已确认风险（来自设计审查，定级不变）

| 编号 | 风险 | 级别 |
|---|---|---|
| R-P2-6-a | 排队期间身份漂移：点击后/出队前发生 switchTo → 操作以切换后身份执行（同意错配；审计真实、无越权） | P2 |
| R-P2-6-b | `switchTo` 不吊销发起者旧会话（与 adoptReverified/logout 不一致；旧会话行残留 ACTIVE ≤12h） | P2 |
| R-P2-6-c | 未来代码在 FX 线程捕获 actor 传入后台（当前无此模式） | P3（规范） |
| R-P2-6-d | auditLogs 无二次验证（只读设计口径） | P3（记录） |
| **新发现 E** | **RESTORE 进行中的 switchTo 命中已关闭连接**：restore 关闭库并替换文件期间，FX 线程 `switchTo → requireActiveSession` 读取已关闭 ConnectionManager → `DbException("数据库连接已关闭")`（ConnectionManager:209）→ Shell 切换报错。**不是数据损坏**（FX 线程只读会话表；restore 独占文件是设计内行为） | P3（健壮性） |

## 5. D1/D2 决策（本任务书拟定的实施设计，待用户批准）

### 5.1 D1：成员切换后发起者会话立即失效 —— **采纳，按 sessionId 精确吊销**

**技术答案（§四.1 逐问）**：

1. 能否按 sessionId 精确吊销？——**能，且 API 已存在**：`AuthenticationService.logout(AccessContext)` :165-167（单行 `revokeSession`）。**无需新增任何数据库操作、无需改 Schema**。
2. 是否需要改 SecuritySession？——最小方案**不改**：在 ShellController 调用序列中显式吊销（见 5.3）；可选增强为 `switchAndRevoke(next)` 语义方法（实施轮可选项）。
3. 是否需要改 AuthenticationService？——不改（logout 公开且语义精确）。
4. 是否需要改 FamilyCollaborationService？——不改。
5. 新增数据库操作？——无（复用 `revokeSession`）。
6. Schema？——**零变更**。
7. 吊销范围：**仅发起者当前 sessionId 单行**——同身份其他会话（产品允许多会话并存）与其他身份不受影响（任务书红线"不得扩大到独立登录实例"的落实）。
8. **切换失败不误吊销**：顺序 = `switchTo(next)` **成功之后**才 `logout(previous)`；switchTo 抛异常时 previous 未动 ✓ 失败回滚天然成立。
9. 事务一致性：session 吊销为单行 UPDATE（独立自动提交）——与 switchTo（内存发布）之间不存在"半切换"窗口影响安全：switchTo 成功即新身份生效；吊销失败的最坏结果 = 旧会话残留（= 现状行为，fails-safe）。
9 个研究问题中"并发下身份检查与执行不一致"归 §7 生命周期处理。

### 5.2 D2：异步任务发起时绑定身份 —— **采纳，显式参数传递**

**技术答案（§四.2 逐问）**：

1. **哪个线程捕获**：FX 线程、`reverify()`/`adoptReverified` **之后**、`submit` 之前——此刻身份即"通过二次验证的发起者"（lastVerifiedAt=now）。
2. **哪个阶段验证**：两层——捕获时 `requireCurrent()`（会话有效快照）+ **服务层 `authorize()` 在执行时全量重验**（activeSession/admin/recentVerification 对捕获的 actor）——**授权最终决定权保留在服务层**（任务书要求 ✓）。
3. **如何传递**：`AccessContext` 不可变 record 作为**显式方法参数**（禁止 ThreadLocal/全局可变/静态——按任务书红线）。
4. **避免后台读变化会话**：VM 方法签名加 `AccessContext actor` 首参；VM 内不再调 `session.requireCurrent()`。
5. **服务层拿到发起者身份**：Controller 捕获 → VM 参数 → `privilegedOperations.xxx(actor, ...)` → authorize(actor)。
6. **捕获后会被吊销？** 会（D1：切换即吊销发起者会话）→ 出队执行时 `authorize()` 的 `requireActiveSession(actor)` **在任何副作用之前拒绝** ✓（这正是 D1+D2 组合的闭环：排队期间切换 = 原任务确定性失败且零副作用）。
7. **重复/遗漏授权**：单点授权 = `authorize()`；捕获层不做权限判断（只做会话有效性读取）；无重复。
8. **失败提示**：UiErrors 显示（含身份失效语义）；Controller 恢复 UI 状态。

### 5.3 生命周期线性化（§四.4 状态定义与线性化点）

**实施轮不引入代码状态机**（方案 C 范畴）；以**授权调用作为唯一线性化点**定义语义：

- `authorize()` **返回前**：任务可被 D1 吊销/切换失效拦下（拒绝、零副作用）= 可取消区。
- `authorize()` **通过瞬间**：任务进入"已授权执行"——此后切换/吊销**不影响本次操作**（以捕获的发起者身份安全完成）；RESTORE 依托既有三重保护（快照/确认词/自动回滚）。
- FAILED/COMPLETED 结果（含审计 actor）恒归属发起者。

该规则以测试锚定（§13 矩阵 C 组），不引入 QUEUED/RUNNING 枚举（诚实评估：引入状态机需要跨线程可见状态与取消协议，收益不抵风险——方案 C 被否的原因之一）。

### 5.4 RESTORE 并发安全（§四.5 逐问，源码核实）

1. 关连接时机：`closeConnections()`（步骤④，PRE_RESTORE 快照成功后）。
2. PRE_RESTORE：步骤③（close 之前，VACUUM INTO 到 backupDir）。
3. 文件替换：⑤ rename + ⑥ copy。
4. reopen：桌面端不重开（用户重启）；reopen 仅回滚路径使用。
5. RESTORE 审计：⑩ 写入**恢复后的库**（独立连接）。
6. **会话吊销 vs 文件替换冲突**：吊销 = 单行 UPDATE（auth_session）；restore 独占期 FX 线程的任何 DB 读（含 switchTo 的 requireActiveSession）会命中已关闭 ConnectionManager → `DbException("数据库连接已关闭")` → **读失败，无损坏**（新发现 E，P3）。
7. **auth_session 在恢复数据中**：是——整库替换后 auth_session = 备份时点内容；当前 UI 会话在恢复后的库中不存在 → 下一次校验失败 → 与"恢复后需重启"的既有设计一致（提示已在流程中）。
8. **恢复前后会话状态**：恢复前 = 当前会话（发起者，有效）；恢复后 = 备份时点会话集合（当前 sessionId 不在其中）→ 强制重启语义 ✓ 既有。
9. **切换与恢复并发修改同一文件**：switchTo 不写账本文件（只读会话表 + 内存发布）；其 DB 读在 restore 独占期命中"已关闭"异常（新发现 E）——不存在双写冲突；**单线程 worker + FX 线程只在 reverify 时短暂读库**——reverify 全部在 submit **之前**（FX 线程、restore 尚未开始）✓ 唯一交错窗口 = submit 之后（排队/执行中）的 switchTo/refreshIdentity 读取 → 命中新发现 E。
10. **具体解决方案（最小）**：`ShellController.switchMember`/`refreshIdentity` 捕获 `DbException` → 提示"数据库操作进行中，请稍后再试"（约 3 行 try/catch；不改恢复流程）。

### 5.5 UI 回调隔离（§四.6 逐问）

- 回调在 FX 线程执行（Task onSucceeded/onFailed）✓；回调内 `onShow()` 以**当前会话**（B）刷新页面 → B 看到的是 B 的数据（无 A 数据泄露——查询全部身份感知）✓。
- A 任务的完成 Toast 对 B 可见：内容为操作结果文案（无 A 私人数据字段——Toast 文案仅含备份文件名/数量等操作元信息）✓；D2 后 A 任务在切换后即失败 → 回调为失败提示 ✓ 语义干净。
- 页面为 Shell 单例页（不销毁）；回调不持有页面外状态 → 无销毁后悬空。
- **轻量身份一致性检查（可选增强，不强制）**：回调中比对 `currentOrNull().identityId()` 与发起者一致才刷新明细——列为本轮可选项，默认不实施（框架不重构 ✓）。

## 6. 已确认风险与本轮处置映射

| 风险 | 本轮处置 |
|---|---|
| R-P2-6-a 排队身份漂移 | D2（发起时绑定 + 出队授权重验）→ 漂移变为**确定性拒绝** |
| R-P2-6-b 切换不吊销 | D1（logout(previous)）→ 一致性闭环 |
| R-P2-6-c 捕获模式 | 编码规范条目（§20） |
| R-P2-6-d auditLogs | 记录，不改 |
| 新发现 E RESTORE 期切换报错 | Shell 容错（§5.4） |

## 7. 三种实施方案对比

| 比较项 | 方案 A：最小修复 | **方案 B：适度加固（推荐）** | 方案 C：完整生命周期 |
|---|---|---|---|
| 内容 | 仅 D1（switchMember 吊销） | D1 + **D2（发起时绑定 + VM 签名改造）** + Shell 容错 + 语义文档 | D1/D2 + 任务生命周期状态机 + 执行期检查点 + 取消协议 |
| 安全收益 | 封闭 R-P2-6-b；漂移仍存在（切换后新身份执行） | 封闭 a+b：排队任务确定性以发起者身份通过/拒绝；副作用零漂移 | 同 B + 理论上的执行期取消 |
| 修改文件数 | 1（ShellController） | **4**（ShellController、DataSafetyViewModel、DataSafetyController、新测试；PrivilegedOps/FxBackgroundTasks/SettingService 零改动） | 8+（含 FxBackgroundTasks 重写） |
| 生产复杂度 | 极低 | 低（显式参数传递，无新状态） | 高（跨线程状态机 + 取消协议） |
| 测试规模 | 2–3 用例 | 约 12–16 用例（§13） | 25+（含中断矩阵） |
| Schema | 无 | **无** | 无 |
| RESTORE 风险 | 无 | 无（流程逐行不动；仅 actor 参数化传入） | **高**（执行期中断触碰回滚语义） |
| UI 影响 | 切换失败多一种提示 | 数据安全页管理操作出现条件化 PIN 提示（已有模式） | 切换可能阻塞 FX |
| 维护成本 | 低 | 低（显式签名更清晰） | 高 |
| 回归风险 | 极低 | 低（8 方法签名变更 + Controller 传参，全家族测试覆盖） | 高 |

**推荐：方案 B（R2 修订后维持）**。理由：(a) D2 的显式 actor 传递使"授权最终决定权在服务层"可被确定性测试；(b) D1+D2 组合把 C1 从"不确定以谁执行"变为"确定以发起者执行、发起者失效即拒绝"；(c) 方案 C 的执行期中断在 RESTORE 上不可安全实现（连接关闭 + 恢复点无法定义——源码核实），且防御的场景在单用户桌面无实际攻击者；(d) 方案 A 留下 D2 缺口（漂移仅靠审计真实性兜底）；(e) **R2 增补**：吊销失败边界已按 FINAL_REVIEW §2.3 以两级阶梯闭合——成功/回滚成功/fail-closed 三种终态均可断言，v1 的"失败未定义"缺口消除。

## 8. 预计修改文件与逐文件计划（实施轮，待批准后执行）

| # | 文件 | 修改内容 | 为什么必须 | 对应测试 |
|---|---|---|---|---|
| 1 | `ui/shell/ShellController.java` | `switchMember` 两级失败阶梯（R2 修订，详见 FINAL_REVIEW §2.3）：`previous = currentOrNull()` → try { `switchTo(selected)` 成功后 `authenticationService().logout(previous)` } catch { `switched` 标志区分 F1/F2 → F2 先尝试 `switchTo(previous)` 回滚 → 回滚亦失败则复用既有 `logout()` 流程 fail-closed（current=null + 登录对话框）}；`refreshIdentity` 包 DbException 容错提示（新发现 E） | D1 + 新发现 E + 吊销失败边界 | A 组 1–8（含②切换失败、⑧吊销失败） |
| 2 | `ui/viewmodel/DataSafetyViewModel.java` | 8 个写方法加 `AccessContext actor` 首参；家庭分支以 actor 调 privilegedOperations（删除 `session.requireCurrent()` 调用）；遗留 null 分支保持 local | D2 | B 组 |
| 3 | `ui/security/DataSafetyController.java` | `runAction`：reverify/adoptReverified 后捕获 `var actor = session.requireCurrent()`；action supplier 闭包携带 actor 传入 VM；开关监听器同款 | D2 | B 组/C 组 |
| 4 | `security/BackupSettingAuditTest.java` | 调整：VM 调用改为传 actor（既有断言不变） | 适配 | 回归 |
| 5 | `security/SessionRaceSecurityTest.java`（新增） | §13 矩阵 A/B/C 组（红测先行：D1/D2 缺口复现） | 实证 | 红→绿 |

**明确不改**：`PrivilegedOperationsService`（authorize 语义不变）、`FxBackgroundTasks`（设施无需知悉身份）、`AuthenticationService`（logout/revokeSession 已足）、`SettingService`（R-P2-4 已完成）、`RestoreService`（流程零改动）、Schema/Migration。

## 9. 测试矩阵（实施轮红测设计，本任务书只设计）

**A 组（D1 切换吊销，8 项 + R2 增补 2 项）**：① A→B 后 A 当前会话行 revoked；② B 新会话 ACTIVE 且可用；③ A 同身份其他独立会话不受影响（多会话语义）；④ switchTo 失败（目标未认证）不破坏 A 会话；⑤ 连续两次切换链（A→B→C）逐级吊销；⑥ logout 与 switchMember 行为一致；⑦ 被吊销上下文 `requireActiveSession` 拒绝；⑧ 被吊销上下文 `reverify` → `authenticate` 需 PIN（不得无验证恢复）；**⑨（R2）吊销失败注入 → 阶梯回滚成功（current=previous、UI 一致、previous 仍 ACTIVE）**；**⑩（R2）吊销失败 + 回滚亦失败注入 → fail-closed（current=null、强制重登录）**。⑨⑩ 的失败注入以可控连接关闭/异常子类构造（确定性，不用 sleep）。

**B 组（D2 排队任务绑定，10 项）**：① A 发起 backup → 切到 B → 任务以 A actor 执行（或 A 被吊销后拒绝——按 D1 后语义 = **拒绝**，因 A 会话已吊销）；② 关闭/切换后拒绝时零副作用；③ 审计不归属 B；④ 多任务各自携带发起者身份；⑤ B 的新任务正常；⑥ 排队期间 A 降级 → 拒绝（R-P1-1 联动）；⑦ 排队期间 A 吊销 → 拒绝；⑧ VM 遗留分支 local 语义保持；⑨ 正向：A 新鲜验证时任务正常执行归属 A；⑩ 无变化写入语义保持。

**C 组（交错时序，确定性构造，8 项）**：以**显式 actor 参数**为线性化锚点，把 8 种交错时序化为可测边界——提交前 / 捕获后提交前 / 出队前 / authorize 中（以 authorize 第一语句为界，测试观察点=捕获与拒绝结果）/ 授权后 / 文件操作前 / 文件操作期间（RESTORE 独占期 FX 读取 → DbException，断言无损坏）/ 完成后。**不用 Thread.sleep**；用 CountDownLatch/直接边界调用。文件操作期间用例若无法稳定构造 → 标注〔未实测〕转人工。

**D 组（RESTORE 专项，10 项）**：任务书 §六.D 全表（排队 RESTORE 遇切换 / 授权前吊销 / 授权后切换 / PRE_RESTORE 后切换 / 替换期间〔未实测〕/ 成功归属 / 失败回滚 / 吊销与关闭交错 / 恢复前后 auth_session / 合法恢复不回归）。

**E 组（UI，人工/桌面项）**：回调不覆盖新身份页面、失败提示正确、RESTORE 不出现误取消提示、切换禁用提示——列桌面人工验收。

**F 组**：副作用断言（六类，沿用矩阵模式）。

## 10. 红测执行计划

先红：A 组（D1 缺口：切换后 A 会话仍 ACTIVE）、B 组④–⑦（B/D/吊销/过期经 VM 成功）→ 证明缺陷真实 → 最小修复 → 全绿。红测全部使用 `@TempDir` 合成账本与随机凭据；SQL 全参数绑定。

## 11. 全量回归计划

`mvn -B clean verify` + Surefire XML 逐套件解析；相关家族（FamilySecurity/BackupSetting/PathBoundary/RestoreAttribution/RoleChange/PrivilegedGuard/TxnListInteraction）定向先行。基线 877 + 新增（按实测）。

## 12. 全新克隆验收计划

最终 HEAD 独立目录全新克隆 → `mvn -B clean verify` → Surefire 实测 → 与工作区结果一致方可归档（沿用既有模式）。

## 13. 风险与回滚策略

- 回滚 = 普通工作区 revert（未做前）/提交后 revert 提交；无 Schema、无迁移、零数据操作。
- 最大技术风险 = VM 8 方法签名变更引发的编译级适配（Controller/测试）——影响面已枚举（§8）。
- 行为变化（有意，需用户知悉）：① 切换成员后发起者会话吊销（同机场景无感知）；② 数据安全页后台任务在切换后**确定性失败**（此前可能以新身份成功）——失败提示明确。
- 停止条件沿用任务书 §八 + 用户任务书 §八（任一触发即暂停上报）。

## 14. 明确不在本轮范围

任务书 §八全表（第五阶段/智能分析/Schema 重构/登录重写/权限体系重设计/线程池替换/RESTORE 重写/备份格式/跨设备/网络/手机端/R-P2-4 之外的 P2）+ R-P2-6-a 的 UI 层阻断方案（列 §16 D2）。

## 15. 用户待确认事项

1. **D1 批准**：switchMember 吊销发起者会话（对齐 adoptReverified）？
2. **D2 批准**：VM 写方法增加 actor 首参、Controller 捕获传入（8 方法签名变更）？
3. **C1 语义确认**：排队期间切换 = 以切换后身份 authorize（现状）改为"发起者失效即拒绝"（D1+D2 后语义）？
4. 新发现 E 的 Shell 容错（3 行）是否纳入本轮？
5. 测试放置位置（新建 `SessionRaceSecurityTest` + 调整 `BackupSettingAuditTest`）。

## 16. 分阶段验收条件

- 红测轮：A 组①（会话未吊销）与 B 组④（B 成功写入）变红 = 缺陷实证。
- 修复轮：A/B/C/D 组全绿 + F 组副作用全绿 + 相关家族不回归。
- 归档轮：全量 877+ 新增全绿 + 全新克隆一致 + 文档齐备 + 工作区干净。

---

## 附：本任务书的关键源码引用索引

| 结论 | 位置 |
|---|---|
| switchTo 三步不吊销 | SecuritySession.java:29-33 |
| adoptReverified 吊销 previous | SecuritySession.java:36-41 |
| logout → revokeSession(sessionId) | AuthenticationService.java:165-167；FamilySecurityRepository.java:182 |
| revokeSessions 批量（禁用） | FamilySecurityRepository.java:153 |
| requireActiveSession DB 校验 | AuthenticationService.java:159-163 |
| requireRecentVerification 快照 | AuthenticationService.java:143-147 |
| changeRole 事务吊销（R-P1-1） | AuthenticationService.java:190-199 |
| Shell 切换无吊销 | ShellController.java:136-146（switchTo :142） |
| 单线程串行 worker | FxBackgroundTasks.java:11-15 |
| runAction/reverify 模式 | DataSafetyController.java:369-377 / :393-400 |
| VM 8 写方法 requireCurrent | DataSafetyViewModel.java:152-268 |
| RESTORE 关连接/替换/审计 | RestoreService.java（restoreFromFile 流程） |
| 已关闭连接异常 | ConnectionManager.java:209 |
| AccessContext 不可变 | AccessContext.java:7-15 |
