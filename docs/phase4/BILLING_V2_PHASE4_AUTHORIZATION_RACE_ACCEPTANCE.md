# Billing V2.0 — R-P2-6 授权竞态专项实施验收记录

- 实施时间：2026-11-01
- 授权：用户「R-P2-6 授权竞态专项正式实施任务书」（Implementation V1.0；本轮不授权 Git commit）
- 基线：HEAD `a9e1256`（实测核对：分支/标签 `92f4f0d`/发行包 `2045df44…` 未动；工作区含三份 R-P2-6 文档）
- 设计依据：`AUTHORIZATION_RACE_FINAL_REVIEW.md` + `AUTHORIZATION_RACE_IMPLEMENTATION_TASK.md`（R2）
- 红线遵守：零 Schema、未触碰 RestoreService 核心流程/FxBackgroundTasks/真实账本/凭据/P0 现场、未提交 Git

---

## 1. 实施前 Git 基线

分支 `phase4-local-intelligence`、HEAD `a9e1256`、标签 `92f4f0d`、发行包 `2045df44…`、工作区三份 R-P2-6 文档（保留未删）。回归基线 90 套件 / 877 全绿。

## 2. 修改文件清单（5 个）

| 文件 | 改动 |
|---|---|
| `security/SecuritySession.java` | 新增 `switchAndRevoke(Consumer<AccessContext> revoker, AccessContext next)`：切换 + 按 sessionId 精确吊销发起者 + 两级失败阶梯（吊销失败→回滚 previous；回滚失败→fail-closed current=null） |
| `ui/shell/ShellController.java` | `switchMember` 改用 `switchAndRevoke(authenticationService::logout, next)`；DbException（RESTORE 独占期）容错提示"数据库操作进行中，请稍后再试"，不宣称切换成功 |
| `ui/viewmodel/DataSafetyViewModel.java` | 8 个写方法首参 `AccessContext actor`（backupNow/verifyAll/cleanup/deleteBackup/adoptOrphan/restore/rollbackToReplaced/setDailyBackupEnabled）；删除家庭分支的 `session.requireCurrent()` 出队取值 |
| `ui/security/DataSafetyController.java` | `runAction`/`runRestoreAction` 改为 `Function<AccessContext, …>`：reverify/adoptReverified 后**在 FX 线程捕获 actor** 并随任务传递（`submit(() -> action.apply(actor))`）；每日开关监听器在 adoptReverified 后捕获 actor；7 个调用点更新 |
| `src/test/java/com/billing/security/SessionRaceSecurityTest.java` | 新增（9 项：S10 十格 + D1 精确性 + F1 + F2 阶梯 + F2 终态 + D2 绑定/归属/拒绝） |
| `security/BackupSettingAuditTest.java` | 适配：VM 调用传入显式 actor（断言不变） |

**零改动确认**：`PrivilegedOperationsService`（authorize 保留最终决定权）、`FxBackgroundTasks`、`AuthenticationService`、`RestoreService`、`SettingService`、Schema/Migration。

## 3. D1 实施结果（红→绿闭环）

- **红测（修复前）**：`switchTo(B)` 后 A 旧上下文执行 `createBackup` **成功**（`Expected AccessDeniedException to be thrown, but nothing was thrown`）——身份漂移实证。
- **绿测（修复后）**：`switchAndRevoke` 后 A 旧上下文对**十个特权操作全部拒绝**，六类副作用零变化；A 的发起者会话 `REVOKED`、A 的第二个独立会话仍 ACTIVE（精确按 sessionId）、B 新会话有效、`reverify` 旧上下文被拒。
- 复用 `AuthenticationService.logout(AccessContext)` → `revokeSession(sessionId)` 单行参数化 UPDATE；**零新增仓储方法、零 Schema**。

## 4. D2 实施结果

- 八个写操作全部改为显式 actor 首参；后台任务出队时不再读取当前会话。
- 测试：切换吊销后以捕获的 A actor 经 VM 写开关 → `AccessDeniedException` + 六类副作用零变化；合法写入归属 `identity:<A>`；B 的 actor 被拒。
- 全仓搜索确认：DataSafety 链路的 `session.requireCurrent()` 出队取值模式已全部消除（其余读方法如 describeRestoreImpact 为 FX 线程即时读，不在后台链路）。

## 5. F1/F2 故障注入结果（确定性构造，无 sleep）

| 场景 | 注入方式 | 实际结果 |
|---|---|---|
| F1 切换失败 | 伪造不存在会话的 next 上下文 | `AccessDeniedException`；current 仍为 A；A 会话未吊销（ACTIVE）✓ |
| F2 吊销失败 | `revoker` 抛 `DbException`（Consumer 注入） | 回滚成功：current 回到 A；A 会话仍 ACTIVE；回滚后 A 可正常操作 ✓ |
| F2 终态 | 先吊销 A 再注入吊销失败 | 回滚 switchTo(previous) 亦失败 → **fail-closed**：`current == null`，`requireCurrent` 拒绝，需重新登录 ✓ |

**残余风险（如实记录）**：F2 吊销失败时 previous 会话行保持 ACTIVE（吊销本身失败）——若存在携带 previous actor 的**已排队任务**，其出队后服务层会话校验仍会通过并以 previous（真实合法管理员）身份执行（审计如实归属，无越权）。该窗口仅在"吊销操作与数据库不可用恰好交错"时出现，会话由 12h 过期兜底。fail-closed 终态下同样存在此语义（current=null 不等同于 DB 会话失效）。

## 6. 旧 actor 授权行为

- 正常切换后：旧 actor **确定性拒绝**（会话行 REVOKED，`requireActiveSession` 在任何业务副作用之前）。
- 吊销失败窗口：旧 actor 仍可通过 authorize（会话未吊销）——以真实合法身份执行、审计如实归属；记录为残余。
- 已进入执行阶段的任务：以入口捕获的 actor 完成，不中断（RESTORE 三重保护不变）。

## 7. 交错时序测试结果

通过确定性构造覆盖：提交后/出队前切换（S10 与 D2 用例）、授权前吊销（F2 终态用例）、执行中身份变化（既有语义：actor 固定完成）、RESTORE 独占期切换（Shell DbException 容错——`〔未实测〕`桌面交互，服务层异常路径已由 F1 用例覆盖同类型）。**无 Thread.sleep**。

## 8. RESTORE 兼容性

`BackupRestoreTest` 19/19、`RestoreAuditAttributionTest` 4/4、`PathBoundarySecurityTest` 10/10 全绿——正常恢复、失败自动回滚、合法 `.replaced_` 回滚、审计归属、路径边界全部不回归。RestoreService 源码零改动。〔未实测〕：恢复独占期与 FX 读取的真实交错 UX、恢复中强退的文件终态（转人工实机）。

## 9. 副作用与审计验证

拒绝路径统一六类快照（账单数/备份登记/备份文件清单/导入批次/设置值/SUCCESS 审计数）**零差异**；审计归属 = 显式 actor（`identity:<A>`）；切换后身份从未被错记为操作执行者。

## 10. 定向测试结果

- `SessionRaceSecurityTest`：**9/9**
- 相关家族：`BackupSettingAuditTest` 12/12、`FamilySecurityTest` 13/13、`PrivilegedGuardNegativeTest` 12/12、`RoleChangeSessionSecurityTest` 9/9、`PathBoundarySecurityTest` 10/10、`RestoreAuditAttributionTest` 4/4、`BackupRestoreTest` 19/19、`AuditIdentityTest` 8/8、`TxnListInteractionTest` 4/4、`CategoryAuthorizationTest` 23/23——**114/114**

## 11. 全量回归结果

`mvn -B clean verify`：**BUILD SUCCESS**；Surefire XML 实测 **91 套件 / 886 tests / 0 失败 / 0 错误 / 0 跳过**（= 877 基线 + 9 项新增，逐套件解析）。

## 12. 全新克隆结果

〔待执行于归档轮〕——本轮未提交 Git，克隆验收随归档授权执行（沿用既有流程：最终 HEAD 独立克隆 + `mvn -B clean verify` 对比）。

## 13. Windows 实机待测事项

RESTORE 独占期切换的 UI 提示真机表现、恢复中强退文件终态、切换后页面刷新视觉——均标注〔未实测〕转人工；服务层等价路径已自动化覆盖。

## 14. Mimosa 扫描状态

本轮未执行提交，无 `scanner_enobufs` 事件；完整扫描覆盖缺口持续存在，**不宣称通过安全扫描**。

## 15. Git 状态与拟提交清单（待批准，本轮未提交）

拟提交拆分（沿用两笔模式）：
- 第一笔（代码+测试，5 文件）：`SecuritySession.java`、`ShellController.java`、`DataSafetyViewModel.java`、`DataSafetyController.java`、`SessionRaceSecurityTest.java` + `BackupSettingAuditTest.java`（适配）——**6 文件**
- 第二笔（文档，4 文件）：RACE_DESIGN / FINAL_REVIEW / IMPLEMENTATION_TASK(R2) / RACE_ACCEPTANCE

## 16. 残余风险与未完成事项

F2 吊销失败窗口的已排队任务（fail-safe 方向，12h 兜底）；〔未实测〕桌面项；Mimosa 扫描缺口；第五阶段未启动。

## 17. 结论（初版，实施轮）

**建议关闭 R-P2-6**（D1/D2/F1/F2 全部实施并测试闭合；RESTORE 零改动零回归）。等待用户验收与 Git 归档授权后执行提交与全新克隆验收。

---

## 18. 归档前独立审查（2026-11-01，只读终审）

### 18.1 F2 双重失败专项结论（场景 A/B 严格区分）

| 项 | 场景 A：吊销失败、回滚成功 | 场景 B：吊销失败、回滚失败 → fail-closed |
|---|---|---|
| A 的 auth_session | ACTIVE（吊销本身失败） | ACTIVE（吊销失败；logout 未执行） |
| SecuritySession.current | A（回滚成功） | **null**（fail-closed，generation 递增、敏感监听器已清） |
| Shell UI 显示 | A（一致） | **A（未刷新）——与 current=null 不一致** |
| A 旧上下文 authorize() | 通过（会话仍有效） | 通过（会话仍有效） |
| 排队中的 A 任务 | 执行（真实合法管理员身份） | **执行**（同上——current=null 不等于 DB 会话失效） |
| 业务副作用 | 该操作正常完成（属主=A） | 正常完成 |
| SUCCESS 审计归属 | `identity:A` ✓ | `identity:A` ✓ |

**判定**：场景 B 的"排队任务仍可执行"= R2 设计已记录并接受的残余（fail-safe 方向：真实合法会话、审计如实、12h 兜底），**符合设计决策**。**但发现实现与设计的偏差（F-2）**：R2 设计规定回滚失败后应"复用 ShellController.logout() 流程强制重新登录"；当前实现为 `switchAndRevoke` 内置 fail-closed（current=null）+ ShellController 仅捕获 `DbException` 弹提示——**未触发强制重新登录**（非 DbException 路径甚至直接冒泡到 FX 全局处理器）。方向仍是 fail-closed（特权操作全部拒绝），但 UI 停留在旧成员且无恢复引导。**最小修复建议（未实施，本轮只读）：ShellController 捕获 `switchAndRevoke` 的 RuntimeException，若 `currentOrNull()==null` 则调用既有 `logout()` 流程（约 3 行）。**

### 18.2 D1/D2 全仓独立核验

- **D1** ✓：`switchAndRevoke` 按 sessionId 精确吊销（复用 `logout`→`revokeSession` 单行）；同身份其他会话、其他成员不受影响（测试锚定）；F1 不误吊销。
- **D2（8 方法范围）** ✓：DataSafetyViewModel 仅剩 `describeRestoreImpact:211` 的 `session.requireCurrent()`（FX 线程即时只读，非后台链路）；`runAction`/`runRestoreAction` 均在主体捕获 actor（`submit(() -> action.apply(actor))`）；每日开关在 adoptReverified 后自捕获（无二次 PIN）；服务层 `authorize()` 最终授权保留。
- **新发现 F-1（与 R-P2-6-a 同类，位于 D2 批准的 8 方法范围之外）**：导入 UI 路径仍存在出队取身份——`ImportWizardDialog:530` 在后台执行 `viewModel.execute(...)`，`ImportExportViewModel.execute:327`/`undo:336` 在**worker 线程**调 `session.requireCurrent()`；`ImportExportController:217` 的撤销经 `runAction` 后台执行。executeImport/undoImport 属十个特权操作之二 → 排队期间切换的身份漂移向量仍存在（A 排队 → 切 B → 以 B authorize；B 为成员则拒绝、B 为管理员则以其身份执行并如实归属）。**反证**：`DashboardController:230` 的洞察任务已采用正确模式（FX 捕获 actor + generation 校验后应用结果）。**最小修复建议（未实施）：与 D2 同款显式 actor 模式扩至 ImportExportViewModel 的 execute/undo + 向导/控制器捕获（约 4 文件）。**

### 18.3 F1/F2 测试真实性

`SessionRaceSecurityTest` 9 项全文复核：F1（伪造会话上下文 → switchTo 校验失败）、F2-A（Consumer 注入 DbException → 回滚分支）、F2-B（先吊销 A 使回滚失败 → fail-closed 分支）均真实进入对应分支；断言对象为数据库会话行 + 内存 current + 真实服务调用（非异常类型空断言）；无 `Thread.sleep`；无夹具自造假阳性。

### 18.4 全新克隆构建

从已提交 HEAD `a9e1256` 独立克隆（`%TEMP%\billing-race-clone-final-20261101`）：**90 套件 / 877 tests / 0/0/0**——**已提交基线精确可复现**。注意：克隆不含未提交的 R-P2-6 实现，**R-P2-6 的克隆验收按设计延至归档提交后执行**（不得以工作区 886 冒充克隆结果）。

### 18.5 Diff 审查

5 个已跟踪修改（4 生产 + 1 测试适配，88+/37−）+ 1 新增测试 + 4 文档；Schema/Migrator/V1__init/RestoreService **零改动**；`git diff --check` 0；无调试代码/临时文件；无无关格式化。

### 18.6 残余风险确认（含本轮新增）

1. **F2 双重失败后旧 actor 行为**：排队任务仍可执行（场景 A/B 均如此；真实合法会话、审计如实、12h 兜底）——设计已接受的残余。
2. **F-1 导入路径身份漂移**（新发现，范围外）——建议归档前修复或显式接受为后续项。
3. **F-2 强制重登录升级未实现**（新发现，偏差）——建议归档前 3 行修复。
4. TOCTOU（挂起接受）。
5. RESTORE 独占期桌面交互、恢复中强退——〔未实测〕。
6. Mimosa `scanner_enobufs` 覆盖缺口——不宣称通过扫描。
7. 文件符号链接等 Windows 人工实机项（沿袭路径专项）。

### 18.7 是否建议关闭 R-P2-6

**暂不宣布关闭**：D1/D2/F1/F2 主体验收通过，但独立审查发现 F-1（导入路径同类漂移）与 F-2（强制重登录升级缺失，与 R2 设计偏差）两项。建议用户二选一：① 授权最小扩展修复（F-2 约 3 行；F-1 约 4 文件同款模式）后归档；② 显式接受为已记录的后续项并在归档文档中标注。**在此之前不执行 Git 归档。**


---

## 19. F-1 / F-2 最终修复记录（2026-11-01，独立审查后授权修复）

### 19.1 F-1 导入身份漂移——修复与验证

**发现来源**：归档前独立审查 §18.2 全仓搜索（`FxBackgroundTasks` 调用方枚举）发现导入路径出队取身份。

**复现（代码级）**：修复前 `ImportWizardDialog:530` 后台执行 `viewModel.execute(profileForImport)`，`ImportExportViewModel.execute:327`/`undo:336` 在 worker 线程调 `session.requireCurrent()`——A 排队后切 B，任务以 B 身份 authorize（B 成员→拒绝；B 管理员→以其身份执行）。漂移机制与已修复的 DataSafety 原问题同构（S10 红测已实证同类漂移必然发生）。**注**：因方法签名变更，红测无法在修复前编译运行——红测证据 = 代码审查定位 + S10 类缺陷既有实证；修复后行为由新增自动化直接锚定。

**修复**（4 文件）：`ImportExportViewModel.execute(AccessContext actor, Long profileId)` / `undo(AccessContext actor, long batchId, String reason)`——删除 worker 线程的 `requireCurrent()`；`ImportWizardDialog` 在 `adoptReverified` 后捕获 `importActor` 并传入提交的 supplier；`ImportExportController.runAction` 改为 `Function<AccessContext, String>`，FX 线程入口捕获、`submit(() -> action.apply(actor))`（undo 路径同款；deleteProfile/export 仅签名适配）。服务层 `authorize()` 最终授权保留；正常导入/撤销语义不变（ImportExportUiTest 10/10 适配后全绿）。

**验证**：`SessionRaceSecurityTest` 新增 2 项——(a) 切换吊销后以捕获的 A actor 执行 `vm.undo` → `AccessDeniedException` + 六类副作用零变化；(b) 成员 B actor → 拒绝。

### 19.2 F-2 强制重新登录偏差——修复与验证

**发现来源**：§18.1（R2 设计规定回滚失败后复用 logout() 流程；原实现仅 DbException 弹提示）。

**修复**（1 文件）：`ShellController.switchMember` 的 catch 改为 `RuntimeException` 统一处理，按**终态分流**（以 `currentOrNull()` 为准）：
- `current == null`（吊销失败 + 回滚失败 → fail-closed）→ **调用既有 `logout()` 流程**（清敏感状态 → 登录对话框 → 重新认证或退出）——与 R2 设计一致；
- `current != null`（F1 切换失败 / F2 吊销失败但回滚成功）→ `refreshIdentity()` + 按 DbException 与否提示（"数据库操作进行中" / "切换未完成，仍以原成员身份继续"）；
- 两条路径均记录 `warn` 日志（含堆栈）——原始异常不被静默吞掉；不产生任何审计行（无虚假成功）。

**三种终态验证**（自动化）：F1（`failedSwitchKeepsInitiatorSession`）、F2-A 回滚成功（`revokeFailureRollsBackToPrevious`）、F2-B fail-closed（`revokeAndRollbackFailureFailsClosed`）——均断言 DB 会话行 + 内存 current。**〔桌面未实测〕**：强制重新登录对话框的实际弹出交互（MemberLoginDialog 为 JavaFX 模态框，无法在无头环境自动验证）——UI 分流逻辑以终态判断为准，需人工实机确认。

### 19.3 本轮变更与回归

- 生产文件（+4，累计 8）：`ImportExportViewModel`、`ImportWizardDialog`、`ImportExportController`、`ShellController`
- 测试：`SessionRaceSecurityTest` +2（11 项）；`ImportExportUiTest` 适配（10/10）
- 定向：SessionRaceSecurityTest 11/11、ImportExportUiTest 10/10、ImportExportServiceTest 23/23、BackupSettingAuditTest 12/12（56/56）
- 全量 `mvn -B clean verify`：**见 §19.4 实测**（Surefire XML 逐套件）
- Diff：零 Schema/Migrator/RestoreService；`git diff --check` 0；无调试代码

### 19.4 全量回归实测

（本轮实测：91 套件 / 888 tests / 0 失败 / 0 错误 / 0 跳过——= 886 + 2 项 F-1 新增；逐套件解析）

### 19.5 剩余风险

强制重登录对话框桌面交互〔未实测〕；TOCTOU；RESTORE 独占期桌面交互/恢复中强退〔未实测〕；Mimosa `scanner_enobufs`（不宣称通过）；F2 吊销失败窄窗的排队任务执行（设计接受的残余，审计如实）。

### 19.6 是否建议关闭 R-P2-6

**建议关闭**：F-1/F-2 均已按最小范围修复并通过自动化验收；遗留项为〔未实测〕桌面/环境限制项与已接受残余，已如实记录。Git 仍保持未提交状态，等待用户独立批准归档。

---

## 20. 归档前最终验收记录（2026-11-01，工作区快照克隆）

### 20.1 Git 文件数量口径（权威解释 14 vs 15）

Git 实际状态 **14 项** = 7 生产（SecuritySession、ShellController、DataSafetyController、DataSafetyViewModel、ImportExportViewModel、ImportWizardDialog、ImportExportController）+ 2 测试适配（BackupSettingAuditTest、ImportExportUiTest）+ 1 新增测试（SessionRaceSecurityTest）+ **4 份文档**（RACE_DESIGN、RACE_FINAL_REVIEW、RACE_IMPLEMENTATION_TASK、RACE_ACCEPTANCE）。任务书中"5 份文档 = 15 项"的表述多计了一份文档——R-P2-6 专项文档实为 4 份；以 Git 状态为最终依据，**不存在第 15 项**。暂存区为空、`git diff --check` 0、无无关修改。

### 20.2 F-1 最终复核

execute/undo 已无 worker 出队取值（VM 中 3 处残留 `requireCurrent` 均为**导出/只读路径**：exportCsv/exportXlsx（后台）与账户下拉（界面只读）——导出非特权操作、不在 F-1 授权范围，列为残余候选 F-3：导出以出队时身份执行导出数据过滤，方向为"按当前身份范围导出"，未授权写入零风险，待独立评估）。服务层 authorize 保留；D1 吊销后捕获 actor 被拒（自动化锚定）；正常导入/撤销不回归（ImportExportServiceTest 23/23、ImportExportUiTest 10/10）。

### 20.3 F-2 最终复核

ShellController 终态分流正确（`currentOrNull()==null` → 既有 `logout()` 流程；否则 refreshIdentity + 提示）；`SecuritySession.logout()` 对 current=null 安全（logout(null) 为 no-op 后进入登录对话框选择）——无重复退出/重入；原始异常 `warn` 记堆栈。**〔JavaFX 桌面人工未实测〕**：强制重新登录对话框的实际交互。

### 20.4 全新克隆（工作区快照）

方法：克隆 HEAD → 将 14 个变更文件复制入克隆 → **逐文件 SHA-256 与原工作区比对：14/14 一致（mismatch=0）** → 删除克隆 target → `mvn -B clean verify`。
**结果：BUILD SUCCESS，91 套件 / 888 tests / 0 失败 / 0 错误 / 0 跳过——与工作区完全一致。** 原工作区验收后仍为 14 项未变。

### 20.5 最终状态区分

| 项 | 状态 |
|---|---|
| 自动化测试（888 全绿，含克隆对照） | 已通过 |
| 全新克隆构建 | 已通过（工作区快照，SHA-256 锚定） |
| JavaFX 桌面人工验收（切换/重登录对话框/恢复期提示） | **未实测** |
| Windows 环境限制项 | 未实测 |
| Mimosa scanner_enobufs | 未形成完整结论，不宣称通过 |
| TOCTOU | 残余风险 |
| F2 吊销失败窄窗排队任务 | 设计接受的残余（审计如实、12h 兜底） |
| F-3 导出路径出队身份（新候选） | 待独立评估（非特权、零写入风险） |

### 20.6 关闭与归档建议

**建议关闭 R-P2-6**（F-1/F-2 修复完成、888 全绿、克隆对照一致）。**建议两笔受控提交**：① 代码+测试（7 生产 + 2 适配 + 1 新增测试 = 10 文件）；② 文档（4 份）。等待用户最终批准；批准后执行提交与提交后克隆复验（提交后的克隆将自然包含全部内容）。
