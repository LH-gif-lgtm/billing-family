# Billing V2.0 — R-P2-6 最终实施前审查报告（吊销失败边界闭合）

- 审查时间：2026-11-01
- 性质：**只读最终实施前审查**（零代码/测试/Schema 改动；未提交 Git）
- 上游：`BILLING_V2_PHASE4_AUTHORIZATION_RACE_DESIGN.md`（设计）+ `BILLING_V2_PHASE4_AUTHORIZATION_RACE_IMPLEMENTATION_TASK.md`（任务书 v1，本轮修订）
- 本轮解决：**D1 单会话精确吊销的实施细节、吊销失败（switchTo 成功后 logout 失败）的安全处理、RESTORE 并发边界**——把上一轮任务书中"待闭合"的失败处理边界设计到可直接实施。

---

## 1. 当前真实基线

实测核对（2026-11-01）：分支 `phase4-local-intelligence`；HEAD `a9e1256`；提交链 `4a124af → 5761161 → a9e1256`；工作区仅两份 R-P2-6 未提交文档（设计 + 任务书 v1），无其他未解释变更；标签 `billing-phase4-complete` → `92f4f0d`；发行包 `2045df44…`；回归基线 90 套件 / 877 / 0 / 0 / 0。**基线一致，无停止条件触发。**

## 2. 吊销失败的源码级分析（本轮核心）

### 2.1 关键实现事实

1. **`switchTo(next)`（SecuritySession.java:29-33）**：第一条语句即 `requireActiveSession(next)`（DB 读）→ 通过后才 `clearSensitiveState()`（current=null→generation++→清敏感监听器）→ `current = next`。
   - **失败点 F1**：requireActiveSession 抛出（典型：restore 独占期连接已关闭，ConnectionManager:209 `DbException("数据库连接已关闭")`）→ **异常发生在任何状态变更之前** → `current` 保持 previous、DB 无变化 → **天然回滚**。
2. **`logout(previous)`（AuthenticationService.java:165-167 → FamilySecurityRepository.java:181-187）**：单行参数化 UPDATE；`SQLException` 包装为 `DbException("退出登录失败")` **向上抛出，不吞异常**；失败时该行**未被吊销**（previous 会话仍 ACTIVE），无部分写入。
   - **失败点 F2**：`switchTo` 成功（current=next）之后、`logout(previous)` 抛出 → 内存态 current=next，DB 中 previous 仍 ACTIVE。
3. **失败的现实触发面**：正常切换时连接开启，UPDATE 失败仅可能来自 DB 关闭（RESTORE 独占期）或库损坏——RESTORE 在单线程 worker 上执行且**会关闭连接**，因此 F2 的真实窗口 = restore 关闭连接与 FX 线程 `logout(previous)` 恰好交错（毫秒级）；F1 的窗口 = restore 全程（秒级）。

### 2.2 四个审计问题的源码回答（任务书 §四）

| # | 问题 | 源码回答 |
|---|---|---|
| 1 | switchTo 是否已改内部状态？ | 是——通过校验后 `current = next` 即生效（内存发布） |
| 2 | logout(previous) 失败时 previous 是否仍 ACTIVE？ | 是——UPDATE 未执行（revokeSession 无部分写入） |
| 3 | previous 仍可能被已排队任务使用？ | 是——**但仅当任务在 FX 线程捕获了 previous 上下文**；方案 B（D2）后所有任务捕获"提交时经再验证的身份"，此时捕获者 = 切换者本人 → 排队任务归属切换后身份；previous 上下文的排队任务仅存在于"提交后立即切换"的窄窗 |
| 4 | authorize 能否识别 previous 未吊销？ | 能——`requireActiveSession` 查 DB 行（未吊销 → 通过）：该会话是**合法有效会话**，任务以其身份执行并如实归属 |
| 5 | 当前会话是否已变成 next？ | 是（内存） |
| 6 | UI 身份与 DB 会话是否可能不一致？ | **可能**——logout 抛出中断 refreshIdentity/导航 → 界面显示旧成员、current 已是 next（这正是必须处理的核心） |
| 7 | 是否存在恢复机制？ | **当前无**（switchMember 无 try/catch）——异常直接冒泡到 FX 全局处理器 |
| 8 | 吊销异常是否被吞掉？ | 仓储/服务层**不吞**（向上抛）；当前调用方未处理 → 用户看到全局错误且 UI 停留在旧成员视图（比"静默吞掉"好，但不可接受为终态） |

### 2.3 三种失败处理方案（§四 比较与推荐）

**方案 A：失败时回滚身份切换**——catch 后尝试 `switchTo(previous)`（previous 会话未吊销、必然可过校验，除非失败原因本身就是连接关闭）→ current 回到 previous → UI 与 DB 一致（回到切换前状态）；`next` 的会话行留在 DB（ACTIVE 至过期，孤儿但无害——与现状 switchTo 行为一致）。**回滚自身再失败**（连接已关）→ 递归无解 → 必须升级到方案 B 的终态。

**方案 B：失败时 fail-closed（强制登出重登录）**——catch 后执行 `securitySession().logout()` + 复用 `ShellController.logout()` 的既有流程（登出 → 登录对话框 → 重新认证）。终态不变量：**UI 无有效 current，用户必须重新认证**——绝不出现"current=next 而 UI 显示 previous"的静默不一致。注意：DB 关闭窗口内 `logout()` 的吊销 UPDATE 也可能失败 → `current=null` 已先行生效（源码顺序：current=null → generation++ → 吊销）→ **内存层面必然 fail-closed**；孤儿会话行由 12h 过期兜底（记录为残余）。

**方案 C：切换状态管理**——引入切换状态字段/状态机。需要跨线程可见状态（FX 与 worker）、可能触碰 Schema 或新增内存协议 → 本轮拒绝（复杂度与收益不成立）。

**最终推荐：A+B 组成的两级升级阶梯（fail-closed 终态）**，全部落在 `ShellController.switchMember` 的 try/catch 内，**零 SecuritySession/AuthenticationService/Schema 改动**：

```
boolean switched = false;
try {
    securitySession().switchTo(next);      // F1：失败 → current 不变 → catch 直接报错返回
    switched = true;
    authenticationService().logout(previous);   // F2：失败 → current=next → catch 回滚
    refreshIdentity(); select(DASHBOARD); toasts.info(...);
} catch (RuntimeException failure) {
    UiErrors.show(window(), failure);      // 明确错误（非静默）
    if (switched) {                         // 仅 F2 需要回滚
        try {
            securitySession().switchTo(previous);   // 回滚到 previous（其会话仍有效）
            refreshIdentity();
        } catch (RuntimeException rollbackFailure) {
            UiErrors.show(window(), rollbackFailure);
            logout();                        // 复用既有登出→登录对话框流程（fail-closed 终态）
        }
    }
}
```

**终态不变量（可测试）**：每次切换尝试结束后，`(current 身份, UI 显示身份, previous 会话行状态)` 三者必然落在以下之一——①成功：current=next、UI=next、previous 已吊销；②回滚成功：current=previous、UI=previous、previous ACTIVE、next 会话行孤儿（12h 兜底）；③fail-closed：current=null、强制重登录。**绝不出现 current 与 UI 长期不一致。**

## 3. D1 最终设计（单会话精确吊销，八项确认）

| # | 要求 | 设计回答 |
|---|---|---|
| 1 | 只吊销 previous.sessionId | ✓ `authenticationService.logout(previous)` → 单行 UPDATE |
| 2 | 不影响 next | ✓ 吊销按 sessionId 条件（FamilySecurityRepository:182）；next 是新会话行 |
| 3 | 不影响同身份其他有效会话 | ✓ 单行条件（多会话并存语义保持；`revokeSessions` 批量被明确排除） |
| 4 | 不影响其他家庭成员 | ✓ 同上 |
| 5 | switchTo 失败不误吊销 | ✓ 吊销在 switchTo 成功之后（顺序保证 + `switched` 标志区分 F1/F2） |
| 6 | 吊销成功后旧上下文被拒 | ✓ requireActiveSession 查 DB（既有语义；PrivilegedGuardNegativeTest S7 格已锚定同类拒绝） |
| 7 | 吊销失败走 §2.3 阶梯 | ✓ fail-closed 终态（§2.3） |
| 8 | logout 既有调用方不破坏 | ✓ logout(AccessContext) 语义不变；仅新增调用方（ShellController） |

**API 复用确认**：`AuthenticationService.logout(AccessContext)` 已存在且被 `adoptReverified`/`SecuritySession.logout` 使用——**零新增仓储方法、零 Schema**。

## 4. D2 最终设计（异步任务身份绑定，八方法）

**绑定规则**（八个写方法统一）：`DataSafetyViewModel` 写方法首参增加 `AccessContext actor`；方法体内删除 `session.requireCurrent()`，以传入 actor 调用 `privilegedOperations.xxx(actor, ...)`（遗留 null 分支 = 测试专用 local）。

**八方法清单**（DataSafetyViewModel 行号）：backupNow :152、verifyAll :163、cleanup :171、deleteBackup :179、adoptOrphan :190、restore :229、rollbackToReplaced :238、setDailyBackupEnabled :260。（`describeRestoreImpact` :205 为只读查询，不改。）

**捕获点**（DataSafetyController）：`runAction` :369-377 中 `reverify()` 成功（即 adoptReverified 完成、lastVerifiedAt=now）**之后**捕获 `var actor = services.securitySession().requireCurrent()`，随 action supplier 传入 VM；每日开关监听器（:137-150）在 `adoptReverified` 后同款捕获。

**授权边界（任务书 §三.3 逐项）**：身份捕获（FX，提交时）→ 会话有效性验证（执行时 `requireActiveSession`）→ 角色授权（执行时 `requireAdmin`）→ 二次验证有效期（执行时 `requireRecentVerification`）→ 任务执行——**捕获不等于授权；authorize 拥有最终否决权**。D1 吊销发起者会话后，排队任务在执行时确定性拒绝（零副作用）✓。

## 5. RESTORE 并发兼容性结论（§七 逐问）

| 问题 | 结论（源码依据） |
|---|---|
| 恢复执行期间身份切换 | switchTo 只读会话表 → 命中已关闭连接 → `DbException`（新发现 E）→ **安全失败**（无损坏）；Shell 容错提示（§2.3 阶梯外的独立小改，RestoreService 零改动） |
| 恢复执行期间刷新/退出 | onShow/退出路径不写账本文件；退出经 Platform.exit（daemon worker 允许 JVM 终止——**标注〔未实测〕**：恢复中强退的文件状态由 PRE_RESTORE+回滚在下次启动前不可达，实际依赖"恢复后重启"设计） |
| 恢复期间后台排队 | 单线程串行：排队任务在 restore 完成后执行，其 `requireActiveSession` 在恢复后的库上校验（当前会话不存在于恢复后库 → 拒绝）✓ fail-safe |
| 恢复失败后 会话状态 | 自动回滚完成 → current 未变（内存）→ DB 行未动（restore 只在成功路径写 RESTORE 行）✓ |
| 连接重建后 会话有效性 | 重启后重新认证 ✓（既有 restartDatabase 模式） |
| **不重写 RestoreService** | 本轮方案对其**零改动**（仅 VM/Controller 传参改造在外层）✓ |

〔未实测〕标注：恢复独占期与 FX 读取的精确交错窗口、恢复中强退的文件终态——转人工实机验收。

## 6. 完整测试矩阵（实施轮红绿设计，按组）

**A 组（D1 吊销，8+4 项）**：正常切换吊销 previous / 切换失败（目标未认证）不吊销 / 精确性（next 与同身份其他会话行不受影响）/ 其他成员不受影响 / 旧上下文 requireActiveSession 拒绝 / 吊销失败（注入连接关闭）→ 回滚成功（current=previous、UI 一致、previous ACTIVE）/ 回滚失败注入 → fail-closed（current=null + 登录流程）/ 异常消息为业务语义。注入手段：测试内可控 ConnectionManager 关闭或 DbSnapshot 场景——以 CountDownLatch/直接调用构造，不用 sleep。

**B 组（D2 绑定，10 项）**：A 发起后正常执行归属 A；A 发起后切换 B → **任务拒绝**（A 会话被 D1 吊销）且零副作用；二次验证过期拒绝；会话失效拒绝；成员权限变化（降级）拒绝；审计归属一致性；拒绝后无副作用（六类快照）；多任务各自身份；B 新任务正常；无变化写入语义保持。

**C 组（交错时序，8 项）**：按 §4 的线性化边界逐点构造（提交前/捕获后/出队前/authorize 中/授权后/文件操作前/文件操作期间〔未实测〕/完成后）。

**D 组（RESTORE 兼容，10 项）**：§5 表逐项（正常恢复/失败回滚/合法回滚/切换请求安全失败/连接与会话状态）+ 既有 BackupRestoreTest 全家族回归。

**E 组（副作用，8 类）**：账单数/账户余额/备份登记/备份目录文件/导入批次/SUCCESS 审计数/当前身份/会话吊销状态。

## 7. 生产文件修改清单（最终版）

| # | 文件 | 改动 | 必要性 |
|---|---|---|---|
| 1 | `ui/shell/ShellController.java` | switchMember 两级失败阶梯（§2.3）+ DbException 容错 | D1 + 新发现 E |
| 2 | `ui/viewmodel/DataSafetyViewModel.java` | 8 写方法 actor 首参（D2） | 排队身份绑定 |
| 3 | `ui/security/DataSafetyController.java` | 捕获 actor 并传入（D2 捕获点） | 同上 |
| 4 | `security/SessionRaceSecurityTest.java`（新增） | A/B/C/D 组矩阵 | 实证 |
| 5 | `security/BackupSettingAuditTest.java` | VM 调用适配传 actor（断言不变） | 回归适配 |
| — | `SecuritySession` / `AuthenticationService` / `PrivilegedOperationsService` / `RestoreService` / `FxBackgroundTasks` / Schema | **零改动** | 复用现有 API |

## 8. 风险与未实测事项

1. F2 窄窗（restore 与吊销交错）失败 → previous 残留 ACTIVE 至 12h（fail-safe 方向）——残余记录。
2. DB 关闭窗口内升级登出可能留下 next 孤儿会话行（12h 兜底）——残余记录。
3. RESTORE 独占期 FX 读取失败的真实 UX —— 〔未实测〕转人工。
4. 恢复中强退的文件终态 —— 〔未实测〕（依赖既有"恢复后重启"设计）。

## 9. 与任务书 v1 的差异（修订原因标注）

v1 的 switchMember 设计为"成功后吊销，失败未定义"——本轮源码分析证明失败面必须显式处理，修订为**两级失败阶梯（A 回滚 → B fail-closed）**；VM 方法签名与文件清单不变；新增 `switched` 标志与回滚测试组。原始 v1 决策记录保留于该文档（未删除）。

## 10. 具备实施条件判定

吊销失败处理已有**明确、可测试、fail-closed** 的方案；D1/D2 闭环（捕获≠授权、拒绝先于副作用、失败阶梯终态可断言）；RESTORE 核心流程零改动；无 Schema 需求。**判定：具备进入正式实施轮的条件**——待用户批准本最终审查报告与修订后任务书。
