# Billing V2.0 — R-P2-6 授权竞态与会话生命周期安全设计审查

- 设计时间：2026-11-01
- 性质：**只读设计审查**（零代码/测试/Schema/文档改动除本文档；未提交 Git；未运行破坏性操作）
- 专项编号：R-P2-6（含 S10 十格接管、C1/C2/C3 执行中操作竞态分析）
- 基线实测：分支 `phase4-local-intelligence`，HEAD `a9e1256`，工作区干净，标签 `92f4f0d`，发行包 `2045df44…`，回归基线 90 套件 / 877 全绿

---

## 1. 项目基线与审查范围

实测核对通过：分支 `phase4-local-intelligence`；HEAD `a9e1256`（提交链 `4a124af → 5761161 → a9e1256`）；工作区干净；标签 `billing-phase4-complete` → `92f4f0d` 未动；`dist/Billing/app/billing.jar` SHA-256 前缀 `2045df44` 未动；回归基线 90 套件 / 877 / 0 / 0 / 0（2026-11-01 实测）。

审查范围 = R-P2-6：授权上下文、成员切换、会话生命周期与正在执行的特权操作之间的竞态/身份失效。以已归档六专项为安全基线，不重新实施。

## 2. 已读取的源码文件清单（本会话第一手完整阅读）

| 文件 | 与本轮相关内容 |
|---|---|
| `security/AuthenticationService.java`（225 行全文） | authenticate（新会话不吊销旧会话）、reverify、changeCredential/resetCredential/deactivate（吊销会话）、**changeRole（R-P1-1 后同事务吊销）**、requireActiveSession（DB 行校验）、requireRecentVerification（快照 5 分钟）、requireAdmin（上下文角色快照） |
| `security/SecuritySession.java`（61 行全文） | `switchTo`（校验→清敏感→发布，**不吊销发起者旧会话**）、`adoptReverified`（发布新→**logout(previous)** 吊销旧）、`logout`（current=null→generation++→清监听→吊销旧）、generation 计数 |
| `security/AccessContext.java`（全文） | 不可变 record（sessionId/identityId/householdId/memberId/role/authenticatedAt/lastVerifiedAt） |
| `security/AccessControlService.java`（全文） | requireView/requireModify/assign/grantPrivateAccess/revokeGrant 的身份校验语义 |
| `service/PrivilegedOperationsService.java`（全文） | 11 方法；`authorize()` 为每方法第一条语句；auditLogs 独立守卫 |
| `backup/BackupService.java`、`backup/RestoreService.java`、`backup/DbSnapshot.java`、`service/ImportService.java`（关键段全文） | 文件级操作与事务边界（含 R-P2-3/5 校验、restoreFromFile 内聚化） |
| `service/FamilyCollaborationService.java`（权限段全文） | createMember/deactivate/changeRole/resetCredential 的守卫与审计 |
| `ui/FxBackgroundTasks.java`（32 行全文） | **单线程串行** ExecutorService（"billing-background-worker"，daemon） |
| `ui/shell/ShellController.java`（切换块） | `switchMember`：MemberLoginDialog.show → `switchTo(selected)` → refreshIdentity → select(DASHBOARD)；**无 logout(previous)** |
| `ui/security/DataSafetyController.java`（runAction/reverify/开关监听器） | `loading` 防重入 → `reverify()`（**无条件弹 PIN**）→ `adoptReverified` → `FxBackgroundTasks.submit` |
| `ui/security/MemberLoginDialog.java`（调用面） | reverify(window, current) → Optional<AccessContext> |
| 测试 | PrivilegedGuardNegativeTest / RoleChangeSessionSecurityTest / BackupSettingAuditTest / FamilySecurityTest / AuditIdentityTest（本会话编写或通读） |

## 3. 身份体系真实调用链与五维失效区分

### 3.1 成员切换究竟改了什么（源码逐行）

`SecuritySession.switchTo(next)`（SecuritySession.java:29-33）：

1. `authentication.requireActiveSession(next)`——next 必须是 DB 有效会话（MemberLoginDialog 已认证产生）；
2. `clearSensitiveState()`——`current = null` → `generation.incrementAndGet()` → 清敏感监听器；
3. `current = next`。

**不发生**：发起者（切换前成员）的 DB 会话行**不被吊销**（仍 ACTIVE 至 12h 过期）；旧 `AccessContext` 对象本身不可变、不被销毁。

对照表（五种情况严格区分）：

| 维度 | `switchTo` 成员切换 | `adoptReverified` 再验证 | `logout` | `changeRole`（R-P1-1 后） | `deactivate/resetCredential/changeCredential` |
|---|---|---|---|---|---|
| 当前会话（current） | 换为 next | 换为 verified | null | 不变（current 与目标可能同/异） | 不变 |
| 发起者/目标旧 DB 会话行 | **保持 ACTIVE** | previous 被吊销 | current 被吊销 | 目标身份全部吊销 | 目标身份全部吊销 |
| 旧 AccessContext 可用性 | **仍可通过 requireActiveSession** | 旧上下文失效 | 旧上下文失效 | 目标旧上下文失效 | 目标旧上下文失效 |
| 角色快照 | next 为认证时角色 | verified 为再验证时角色（现角色） | — | DB 角色已改（新登录/再验证取得新角色） | — |
| 二次验证窗口 | 不涉及 | lastVerifiedAt=now 重置 | — | — | — |
| 正在执行的业务操作 | 不中断、不换 actor | 不中断 | **不中断**（无执行期检查点） | 不中断 | 不中断 |

### 3.2 关键语义事实（逐条源码确认）

1. **同一身份允许多个并存 ACTIVE 会话**（authenticate 不吊销旧会话）——switchTo 后发起者会话仍 ACTIVE 与该模型**自洽**。
2. 会话吊销**立即全局生效**：下一次 `requireActiveSession(context)` 即拒绝（DB 行校验）。
3. `AccessContext` 不可变：捕获后不存在"被改写"。
4. R-P1-1 后：角色变更/停用/凭据重置/改密均吊销相关会话——**身份快照过期的已知通道已封闭**。
5. UI 全部即时取当前身份：VM/Controller 均在调用时刻 `session.requireCurrent()`——**主代码无长期持有旧 AccessContext 的模式**（全仓调用方已枚举核实）。

## 4. 特权操作完整方法全集与执行模型（源码核实）

11 个公开方法（authorize 三连为第 1 条语句；auditLogs 仅 activeSession+admin）——全集与落点同特权安全审查报告 §2（此处不重复；本轮增量核实其**执行模型**）：

| 执行模型事实 | 证据 |
|---|---|
| 所有 UI 特权写经 `FxBackgroundTasks.submit` 进入**单线程串行 worker** | FxBackgroundTasks.java:11（`newSingleThreadExecutor`）；DataSafetyController:377 |
| **两个特权操作永不并发**（串行队列） | 同上——竞态面只剩"FX 线程身份操作 vs worker 队列任务" |
| actor 获取时机 = **worker 出队执行时** `session.requireCurrent()` | DataSafetyViewModel 各方法/backupNow 链路（VM 在 worker 线程内取当前会话） |
| actor 在方法入口捕获后**固定不变**（不可变 record + 无执行期复查） | 各服务方法签名 |
| `runAction` 先 `reverify()`（无条件弹 PIN）→ `adoptReverified` → 才 submit | DataSafetyController:369-377 |

**执行中操作竞态分析（C1/C2/C3，第四阶段核心）**：

| 时点 | 时序 | 真实行为（源码确认） | 判定 |
|---|---|---|---|
| **C1 尚未开始** | 点击（FX）→ reverify/adoptReverified → submit 入队 → **切换成员** → worker 出队 → `requireCurrent()` | 取到**切换后新身份**；authorize 按新身份三连校验 | 新身份无特权 → 拒绝（安全）；新身份为另一管理员 → **以新身份执行**（"请求者≠执行者"同意错配；审计归属新管理员——审计真实 ✓）。见风险 R-P2-6-a |
| **C2 刚开始** | authorize 通过 → 业务开始 → （FX）切换/吊销 | actor 已捕获为入口参数（不可变）→ 操作继续；审计归属不变 | **设计现状 = 方案 D 语义**（身份快照、不中断）；无越权（执行者即通过授权者） |
| **C3 不可逆阶段** | RESTORE 关连接/改名/复制 → 切换/吊销 | 无法中断（连接已关、文件操作不可事务回退）；PRE_RESTORE 快照 + 失败自动回滚仍完整可用 | **必须允许安全完成**（中止无法定义恢复点，破坏已验证回滚流程）；会话吊销延后生效 = 下一次入口拒绝 |

**四目标区分**：阻止新操作进入（C1：已由出队时 requireCurrent 实现）/ 阻止未开始的排队任务（可通过"出队时复查+放弃"实现，属 C1 同义）/ 中止执行中操作（C3：不可安全实现，拒绝）/ 安全完成（现状）。**技术成本与风险完全不同**，详见 §9 方案对比。

## 5. S10 十格覆盖表（切换后旧上下文）

场景：A（管理员）与 B（成员）分别建立真实会话 → A 持有自己的**旧上下文** → 执行 `switchTo(B)` → 用 A 旧上下文调用特权入口。

| 编号 | 操作 | 切换前 | 切换后 | 旧上下文预期结果（源码推定） | 副作用要求 |
|---|---|---|---|---|---|
| S10-01 | createBackup | A | B | **取决于 A 的二次验证快照**：5 分钟内 → 通过（`AccessDeniedException` 不抛，正常创建）；过期 → `BusinessException` | 正常业务写入 + 审计归属 A（A 的会话有效） |
| S10-02 | restore | A | B | 同上（requireValidRecord + 确认词 + 全流程以 A actor 执行） | 恢复正常执行 + RESTORE 行归属 A |
| S10-03 | rollbackRestore | A | B | 同上 | 同上 |
| S10-04 | verifyBackups | A | B | 同上 | 状态回写 + 失败行归属 A |
| S10-05 | cleanupBackups | A | B | 同上 | 按六条件正常清理 + 行归属 A |
| S10-06 | deleteBackup | A | B | 同上 | 正常删除 + 行归属 A |
| S10-07 | adoptBackup | A | B | 同上 | 登记行（无审计——D2 暂缓） |
| S10-08 | executeImport | A | B | 同上 | 正常导入 + 行归属 A |
| S10-09 | undoImport | A | B | 同上 | 正常撤销 + 行归属 A |
| S10-10 | setDailyBackupEnabled | A | B | 同上 | 设置变更 + 行归属 A |

**逐格判定依据**：A 旧会话行在 switchTo 后仍 ACTIVE（§3.1）→ `requireActiveSession(A)` 通过；`requireAdmin(A)` 看 A 的角色快照（ADMIN ✓）；`requireRecentVerification(A)` 看 A 的 lastVerifiedAt 快照——**唯一变量**。副作用 = 该操作以 A 身份合法执行的业务后果（A 本就有权做），B 的数据可见性与状态不受旧上下文影响（B 的页面以 B 的 requireCurrent 查询）。

**模型判定（按任务书要求，不自行改规则）**：当前授权模型**允许多会话并存**（authenticate 不吊销旧会话），且 switchTo 由本机操作者本人发起——旧上下文继续可用**不违反现有身份隔离规则**（没有"切换必须使发起者失效"的既定产品规则；对照 `adoptReverified` 的行为是"再验证"场景主动吊销旧会话）。**产品语义未明确之处**：switchTo 后发起者旧会话应否立即失效——列为待用户决策（§13 D1）。若判定"应失效"，最小修复见 §9 方案二。

## 6. RESTORE 专项安全分析（B3 重点）

源码逐行依据（RestoreService，含 R-P2-3/5 校验与 restoreFromFile 内聚化）：

1. **授权位置**：`PrivilegedOperationsService.restore` 第一语句（authorize 三连）→ `RestoreService.restore` 第一语句（强确认词）→ `requireValidRecord`（含 R-P2-5 目录校验）——**全部在文件操作之前**。
2. **文件操作位置**：③ PRE_RESTORE 快照（VACUUM INTO，backupDir）→ ④ closeConnections → ⑤ rename 当前库 → ⑥ copy 备份 → ⑦ quick_check+schema → ⑨ 余额核对 → ⑩ RESTORE 审计行 → reopen。
3. **竞态窗口**：authorize 与 copy 之间（秒级）——窗口内切换身份**不改变**进行中操作的 actor（入口捕获，不可变）→ 不存在"以切换后身份执行剩余步骤"。
4. **会话吊销能否阻止已开始的操作**：不能——连接已关、无执行期检查点；吊销在下一次入口调用生效。
5. **能否在不破坏恢复事务的前提下重查身份**：④ 之后 DB 连接已关（唯一可用 = 独立临时连接查 security 表——技术上可行但把会话校验耦合进文件流程，且"拒绝后如何回滚半成品"需新语义）→ 收益/风险不成立。
6. **取消与半成品**：无取消按钮/取消 API（进度展示无中断路径）→ 无半成品新风险；既有失败自动回滚（删除半成品 → 改名回来 → reopen）覆盖意外失败。
7. **取消 RESTORE 是否破坏 PRE_RESTORE/回滚**：不存在取消路径 → 无此风险；自动回滚本身不依赖会话（以入口 actor 完成审计，R-P1-2）。
8. **失败审计**：失败 → RestoreFailedException（含步骤列表）；成功 → RESTORE 行；PRE_RESTORE 失败 → BACKUP_CREATE failure 行——语义在 R-P1-2/路径专项后保持。
9. **执行者与审计 actor 一致性**：一致（入口 actor 贯穿 PRE_RESTORE 行与 RESTORE 行，R-P1-2 实测锁定）。

## 7. 风险分级表（第五阶段）

| 编号 | 名称 | 位置 | 触发条件/复现难度 | 影响 | 越权？ | 数据损坏？ | 错误归属？ | 已有防线 | 测试覆盖 | 建议修复 | 优先级 |
|---|---|---|---|---|---|---|---|---|---|---|---|
| R-P2-6-a | **排队期间身份漂移**（请求者≠执行者） | DataSafetyController:369-377 + FxBackgroundTasks:11-31 + ShellController:137-145 | loading 期间经 Shell 切换成员；需另一管理员身份+时序 | 操作以切换后管理员身份执行 | 否（新身份过 authorize 三连） | 否（RESTORE 有快照+回滚） | 否（审计记实际执行者，R-P1-2） | authorize 按新身份全量校验；单线程串行；RESTORE 三重保护 | S10 设计分析；80 格矩阵佐证入口守卫 | 语义文档化（§9 方案二 b）；可选 UI 增强（loading 期间禁切换） | **P2** |
| R-P2-6-b | **switchTo 不吊销发起者旧会话**（与 adoptReverified/logout 行为不一致） | SecuritySession.java:29-33 + ShellController:141 | 同机切换后查询 auth_session；复现易 | 旧会话行残留 ACTIVE 至 12h | 否（上下文对象无人持有；多会话并存为现有模型） | 否 | 否（该会话无操作产生） | 上下文不可变；无长期持有模式 | 无（语义决策项，未测） | switchMember 中 logout(previous)（对齐 adoptReverified，1 行）——**待用户决策 D1** | **P2**（一致性，非漏洞） |
| R-P2-6-c | **S10 潜在捕获模式**（未来代码在 FX 线程捕获 actor 传入后台任务） | 编码规范层面（当前无此模式——全仓调用方枚举核实） | 需未来引入该编码模式 | 被捕获的旧管理员上下文在切换后仍可完成特权操作（会话仍 ACTIVE） | 潜在（取决于未来代码） | 否 | 会正确归属旧管理员（若发生） | 上下文不可变；单线程串行 | 无（当前无此模式） | 编码规范：actor 一律在 worker 出队时 requireCurrent | **P3** |
| R-P2-6-d | auditLogs 无二次验证（设计口径） | PrivilegedOperationsService:87-91 | — | 只读；无越权 | 否 | 否 | 否 | requireAdmin+activeSession | FamilySecurityTest | 保持（记录） | **P3** |

**无 P0/P1**：80 格负例（含 S9 降级、S7 吊销、S8 停用）全部拒绝且零副作用；执行中操作 actor 固定且审计真实；单线程串行消除了操作间并发；R-P1-1 封闭了角色快照过期通道。

## 8. 测试矩阵（第六阶段：只设计，未创建代码）

15 类（每项含前置/时序/步骤/预期异常/业务断言/文件断言/审计断言/回归影响——要点表）：

| # | 类别 | 关键设计 |
|---|---|---|
| 1 | S10 十格旧上下文调用 | A/B 双会话 → switchTo(B) → 以 A 旧上下文探针 ×10 操作；断言：按 §5 表（新鲜验证=通过/过期=拒绝）+ 审计归属 A + B 侧数据可见性不受影响 |
| 2 | 切换前后会话状态 | switchTo 前后查 `auth_session`：发起者行仍 ACTIVE（记录现状）、目标行 ACTIVE |
| 3 | 切换后旧上下文授权 | 同 1（服务级） |
| 4/5 | 管理员→成员/访客切换 | 同 1，B/D 为目标 |
| 6 | 角色变化与切换交错 | changeRole（吊销目标会话）→ 目标旧上下文探针 → 拒绝（R-P1-1 全操作回归） |
| 7 | 会话吊销与特权操作交错 | logout(A) → A 旧上下文探针 ×10 → 全拒（把 PrivilegedGuardNegativeTest 的 S7 从 setDaily 单操作扩至十操作） |
| 8 | 二次验证过期与操作开始交错 | stale 上下文探针 ×10（同上扩至十操作） |
| 9/10/11 | BACKUP/RESTORE/IMPORT 执行期间身份变化 | worker 串行 + 探针时序：submit 后立即 switchTo → 断言操作以出队时身份执行/拒绝 + 审计归属正确 + 副作用一致（需可控时序：大文件/人为延迟探针或串行队列塞前置任务） |
| 12 | 文件操作失败与身份变化交错 | 失败注入（坏备份）+ 切换 → 断言自动回滚完整 + 失败审计归属入口 actor |
| 13 | 审计 actor 一致性 | 每格操作后 action 行 operator == 入口 actor（贯穿） |
| 14 | 并发重复提交 | loading 防重入已断言（runAction 早期 return）；矩阵外补充双击时序 |
| 15 | 正常切换与记账不回归 | 既有 RoleChangeSessionSecurityTest/BackupSettingAuditTest 回归 + 正向冒烟 |

环境：`@TempDir` 合成账本、随机凭据、可控 Clock（AppServices 4 参变体）。**无法稳定模拟的竞态**（如真实多线程窗口）标注〔未实测〕，不得虚构通过。

## 9. 三种修复方案对比（第七阶段）

| 维度 | 方案一：最小修复（仅确认缺陷） | 方案二：适度加固 | 方案三：完整强化 |
|---|---|---|---|
| 内容 | 语义文档化（C1/S10 行为=设计现状）+ 保持现状 | 方案一 + **switchMember 吊销发起者旧会话**（对齐 adoptReverified，SecuritySession/ShellController 约 2 行）+ 测试锚定 | 方案二 + 执行期安全检查点（restoreFromFile 各步骤间插 generation/current 复查）+ 操作取消语义 + 异步任务身份捕获规范 |
| 生产改动 | 0 行 | 约 2 行（SecuritySession 或 ShellController） | restore 状态机 + FxBackgroundTasks + 多控制器（数十行） |
| 测试新增 | 语义测试 2–3 项 | + switchMember 吊销断言 2–3 项 | + 中断/取消矩阵（高风险新用例群） |
| Schema | 无 | 无 | 无（需内存状态跨线程可见） |
| UI 影响 | 无 | 无（切换体验不变） | 切换可能被阻塞（FX 线程等待） |
| 正常记账影响 | 无 | 无（记账不涉特权入口） | 触账单/报表路径均需复查点 |
| 备份恢复影响 | 无 | 无 | **中斷 RESTORE 需新定义恢复点语义**——触碰已验证回滚流程 |
| 现有审计 | 无 | 无（R-P1-2 归属不变） | 中断场景的审计语义需新设计 |
| 回归规模 | 2–3 用例 | 4–6 用例 | 大（恢复/回滚/导入全家族重测） |
| 风险/收益 | 低/低 | 低/**消除行为不一致 + 封闭 S9 之外的残留会话通道** | 高/低（缓解的竞态在单用户桌面不可实际利用） |

**唯一推荐：方案二**。理由：(a) `switchMember` 不吊销发起者会话与 `adoptReverified`/`logout` 的既有行为**不一致**——对齐后行为单一可预期；(b) 成本 1–2 行、零 Schema、零恢复架构影响；(c) 方案一保留不一致；(d) 方案三的执行期中断在 RESTORE 上**技术上不可安全实现**（连接已关、恢复点无法定义），且所防御的竞态在单机单用户桌面无实际攻击者——为理论收益触碰已验证的恢复流程违反"最小改动"原则。

## 10. 实施文件清单（方案二，待授权）

- `ui/shell/ShellController.java`：`switchMember` 中 `switchTo(selected)` 后增加对 previous 的吊销（或 SecuritySession 增 `switchAndRevoke(next)` 语义方法，2 选 1，实施轮定）
- 新增测试：`switchMember 语义`（发起者会话吊销 + 目标可用 + 正常记账不回归）约 2–4 用例

## 11. 未解决问题

1. D1（待用户决策）：switchTo 后发起者旧会话是否应立即失效（§5）。
2. D2（待用户决策）：C1"请求者≠执行者"是否需要 UI 层阻断（loading 期间禁止切换）——当前为同意错配的 UX 层缓解。
3. S10 十格的自动化预期需要先决策 D1（通过格 or 拒绝格）。
4. 文件符号链接等 Windows 人工实机清单（沿袭路径专项）。

## 12. 需要用户决策的事项

同 §11（D1/D2）+ 是否接受"审计真实但请求者≠执行者"的 C1 现状语义。

## 13. 停止状态

本设计审查已完成，未实施任何方案；S10 十格未自动化（其预期依赖 D1 决策）；生产代码/测试/Schema 零改动。

---

*审查方法：A1 基线实测 → B1–B4 组件全文/关键段第一手阅读（本会话内完成，含此前各专项的全文阅读记录交叉引用）→ 调用方全仓枚举（switchTo/FxBackgroundTasks/setBoolean 等）→ C1/C2/C3 时序推演 → 风险分级。所有结论标注证据等级：源码确认 / 自动化确认 / 理论推断 / 无法验证 / 待用户决策。*
