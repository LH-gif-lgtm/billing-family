# Billing V2.0 — 第四阶段 F 持久化写入权限边界审计报告

> **2026-10-30 决策更正：** 当前 V2 只有家庭身份模式。下文将旧代码中的空依赖分支称为“合法非家庭产品模式”的判断已被正式架构决定否定，不能据此豁免授权审查。本轮仅修复分类服务，未扩展修改其他模块；其他服务仍须按真实生产调用链单独判断。
> 分类最新修复及验证见 [分类 P0 验收记录](BILLING_V2_PHASE4_CATEGORY_P0_ACCEPTANCE.md)。本文件其余矩阵保留为历史审计，不表示其他 P1 已修复或全局安全已通过。

- 审计时间：2026-10-30 凌晨（Asia/Shanghai）
- 审计基线：HEAD `acc65e3`（工作区与审计开始时一致，本轮零代码改动、零提交）
- 触发事件：权限专项补验阶段 1 中，合成访客 D 在隔离账本成功停用分类「投资/利息/分红」
  （缺陷编号 **PERM-P0-CATEGORY-01**，现场证据已封存于仓库外 `billing-acceptance/evidence/`）
- 审计方法：服务层公开写方法全量清点 → 逐条追踪 UI→Controller→ViewModel→Service 调用链 →
  定位第一条授权检查的位置 → 与第二阶段规范矩阵核对 → 既有测试覆盖盘点。
  **不依据"是否有 AccessContext 参数"下结论，一律以调用链实测为准。**

---

## 1. 写入服务审计矩阵

判定口径：**"实际守卫位置"指调用链上第一条会因角色不足而抛 `AccessDeniedException` 的代码**。
"非家庭模式"指单机单人模式（`familyFinance == null`），该模式无身份体系，属产品设计范围，不在缺陷判定内。

### 1.1 账单（txn）

| UI 入口 | Controller | ViewModel | 实际写服务 | 实际守卫位置 | 测试 | 风险 |
|---|---|---|---|---|---|---|
| ＋记一笔/快捷记账（TxnEditController 保存） | TxnEditController | TxnEditViewModel | `FamilyFinanceService.createTransaction(actor,…)` | `requireWriter(actor)`（FamilyFinanceService.java:47 区段，方法体内首行） | GuestRecurringAccessTest（访客拒）；FamilyFinanceAuthorizationTest | 低（隔离实测通过：BILL-2026-000002） |
| 账单页「作废」 | TxnListController:376 voidSelectedOne | TxnListViewModel.voidOne（:344-347，家庭分支） | `familyFinance.voidTransaction(actor,txnId,reason)`（:417） | `accessControl.requireModify(actor, TXN, txnId)`（:418） | FamilySecurityTest | 低（链路核对；UI 实测因 P0 停止未跑） |
| 「撤销作废」 | TxnListController:377 | TxnListViewModel.unvoidOne（:355-357） | `familyFinance.unvoidTransaction(actor,…)`（:422） | `requireModify(actor, TXN, txnId)`（:423） | 同上 | 低 |
| 「批量作废」 | TxnListController:378 | TxnListViewModel.voidSelected（:363-368） | `familyFinance.voidTransactions(actor,…)` | 同上（requireModify TXN） | G-31 快照语义有测试 | 低 |

非家庭分支走 `TransactionService.voidTxn/voidBatch/adjustBalance`（无守卫）——单机模式设计使然，家庭成员模式下不可达。

### 1.2 账户（account）

| UI 入口 | Controller | ViewModel | 实际写服务 | 实际守卫位置 | 测试 | 风险 |
|---|---|---|---|---|---|---|
| 账户页新增/编辑 | AccountsController:306 | AccountListViewModel | `familyFinance.createAccount(actor,…)`（:263） | `requireWriter(actor)`（:265，实测核对） | FamilyFinanceAuthorizationTest（SQL 边界） | 低 |
| 账户编辑 | AccountsController | AccountListViewModel | `familyFinance.updateAccount(actor,…)`（:330） | `accessControl.requireModify(actor, ACCOUNT, id)`（:332） | 同上 | 低 |
| 余额调整（BalanceAdjustDialog） | AccountsController:339→261 | BalanceAdjustViewModel:141-144（家庭分支） | `familyFinance.adjustBalance(actor,…)`（:345） | `requireModify(actor, ACCOUNT, accountId)`（:347） | 同上 | 低 |
| 账户停用/恢复 | AccountsController:357/370 | AccountListViewModel.deactivate/activate（:112-126，家庭分支） | familyFinance 对应方法 | actor + 守卫（与上同型） | — | 低 |

### 1.3 预算（budget）

| UI 入口 | Controller | ViewModel | 实际写服务 | 实际守卫位置 | 测试 | 风险 |
|---|---|---|---|---|---|---|
| +设置预算/编辑预算（保存） | BudgetsController（按钮绑定 `canWrite.not()`，:127-131） | BudgetViewModel.save（:218-228，家庭分支） | `familyFinance.saveBudget(actor,…)`（:273） | `requireWriter(actor)`（:275，实测核对） | FamilyFinanceAuthorizationTest:131（私人预算不可被覆盖） | 低（前端禁用+后端守卫双层） |
| 删除 | BudgetsController | BudgetViewModel.delete（:233-236） | `familyFinance.deleteBudget(actor,…)`（:293） | `requireModify(actor, BUDGET, budgetId)`（:295） | — | 低 |
| 停用/恢复 | BudgetsController | BudgetViewModel.setActive（:241-245） | `familyFinance.setBudgetActive(actor,…)`（:298） | actor + 守卫（同型） | — | 低 |
| 复制上期 | BudgetsController | BudgetViewModel.copyFromPreviousPeriod（:251） | familyFinance 对应方法（:307 起） | actor + 守卫（同型） | — | 低 |

**注意**：`BudgetService.save/delete/setStatus` 本身无守卫（BudgetService.java:99/137/152），但家庭模式下唯一 UI 调用链经 BudgetViewModel 家庭分支绕不开 FamilyFinanceService。风险仅存在于"未来代码绕过 ViewModel 直调"——列入第 9 节加固建议。

### 1.4 储蓄目标（savings_goal）

| UI 入口 | Controller | 实际写服务 | 实际守卫位置 | 测试 | 风险 |
|---|---|---|---|---|---|
| 家庭中心新增/调整储蓄目标 | FamilyCenterController:262/271（`sensitive(actor->…)` 包装） | `familyFinance.createSavingsGoal(actor,…)`（:316） | `requireWriter(actor)`（:318，实测核对） | FamilyFinanceAuthorizationTest:47（SQL 边界） | 低 |

### 1.5 固定账单（规则与草稿）

| UI 入口 | 实际写服务 | 实际守卫位置 | 测试 | 风险 |
|---|---|---|---|---|
| 新增/编辑/暂停/恢复/结束/删除规则 | `familyFinance.createRecurringRule/updateRecurringRule/setRecurringStatus/deleteRecurringRule(actor,…)`（FamilyFinanceService.java:192-226 区段） | `requireWriter(actor)` / `accessControl.requireModify(actor, RECURRING_RULE, id)` | GuestRecurringAccessTest 8 项（含写者幂等） | 低（PERM-MAN-01 修复后实测） |
| 草稿确认/跳过/清理 | familyFinance 对应方法 | `requireModify(actor, RECURRING_RULE, ruleId)` | 同上 | 低 |
| 「刷新并检查到期日」 | RecurringViewModel.generateNow（按 `actor.role().canWrite()` 分流，修复轮引入） | 角色分流 + 后端 requireWriter | GuestRecurringAccessTest:guestGenerateNowOnRulesIsReadOnlyAndInforms | 低 |

### 1.6 家庭成员/身份/授权管理

| UI 入口 | 实际写服务 | 实际守卫位置 | 测试 | 风险 |
|---|---|---|---|---|
| 家庭中心：建成员/停用/改角色 | `FamilyCollaborationService.createMember/deactivate/changeRole`（:46/58/67） → `AuthenticationService.deactivate:169-171`、`changeRole:190-192` | `requireAdmin(actor)` + `requireRecentVerification(actor)`（AuthenticationService.java:170-171/191-192，实测核对） | FamilySecurityTest | 低 |
| 凭据重置 | FamilyCollaborationService.resetCredential（:87） → AuthenticationService.resetCredential:123-125 | `requireAdmin` + `requireRecentVerification`（:124-125） | FamilySecurityTest | 低 |
| 本人改密 | FamilyCollaborationService.changeOwnCredential（:76） → changeCredential:84（验证当前凭据） | 当前凭据校验 + 会话轮换（02:57 实测见过 revoked_at 置位） | FamilySecurityTest | 低 |
| 隐私授权/撤销 | FamilyCollaborationService.grant/revoke（:102/113） → `AccessControlService.grantPrivateAccess:57-65` / `revokeGrant:67` | `requireRecentVerification` + 资源所有者本人校验（:59-62/69） | FamilySecurityTest | 低 |

### 1.7 数据导入 / 备份恢复（特权操作）

| UI 入口 | 实际写服务 | 实际守卫位置 | 测试 | 风险 |
|---|---|---|---|---|
| 导入执行/撤销、备份创建/恢复/删除/清理、每日备份开关 | `PrivilegedOperationsService`（ImportExportViewModel:102-106 家庭构造注入；SettingsController:248） | 逐方法 `requireAdmin` + `requireRecentVerification`（guard=14，第二阶段矩阵"是，且需近期验证"） | FamilySecurityTest | 低（本轮未逐方法复读，见第 10 节补验项） |

### 1.8 设置（settings）

| UI 入口 | 实际写服务 | 实际守卫位置 | 测试 | 风险 |
|---|---|---|---|---|
| 主题/字号切换（SettingsController:269/281、ThemeManager:118） | `SettingService.set(key,…)`（ctx=0，无守卫） | **无** | 无 | **低危但需关注**：当前 UI 仅写 `ui.theme`/`ui.font.scale` 两个外观键（全工程 set 调用清点）；`SettingService` 对任意键无角色限制，未来新增敏感键（如备份策略）若复用此通道即成缺口 |
| 每日备份策略 | `privilegedOperations().setDailyBackupEnabled`（SettingsController:248） | requireAdmin + requireRecentVerification | — | 低 |

### 1.9 分类（category）——**PERM-P0-CATEGORY-01**

| UI 入口 | Controller | ViewModel | 实际写服务 | 实际守卫位置 | 测试 | 风险 |
|---|---|---|---|---|---|---|
| 分类页：新增一级/子分类、改名排序、停用、恢复 | CategoriesController:88-90（按钮仅绑定选中态 :92-100，**无 canWrite 绑定**） | CategoryViewModel.create/rename/deactivate/activate（:109/125/131-134，**无 familyFinance 分支，grep 计数=0**） | `CategoryService.create/update/deactivate/activate`（**签名无 AccessContext，零守卫**） | **不存在** | **无任何覆盖** | **P0（隔离实测泄露）** |

### 1.10 成员档案（member，legacy 页）

| UI 入口 | Controller | ViewModel | 实际写服务 | 实际守卫位置 | 测试 | 风险 |
|---|---|---|---|---|---|---|
| members.fxml 旧家庭成员页（P-12） | MembersController:50 | MemberViewModel.create/rename/deactivate/activate/setDefault（:56-91，**无 familyFinance 分支、无角色检查**） | `MemberService.create/update/deactivate/activate/switchDefault`（ctx=0，零守卫） | **不存在** | 无 | **潜伏（当前不可达）**：NavItem.MEMBER 已改指 family_center.fxml（NavItem.java:19），members.fxml 无任何导航/FXML 引用 → 死代码。一旦重新接线即成与分类同级的 P0 |

### 1.11 导出（export，读路径但涉数据外流）

| UI 入口 | 实际服务 | 实际守卫 | 测试 | 风险 |
|---|---|---|---|---|
| 报表页导出 XLSX/CSV（ReportsController:307-309） | `AuthorizedExportService.exportXlsx/exportCsv(actor, query,…)` | actor 传入授权查询边界（ctx=3；第二阶段"仅导出当前身份可见数据"） | FamilyFinanceAuthorizationTest:66（CSV/XLSX 不含私人哨兵） | 低 |
| 导入向导内的导出 | ImportExportController:79-80 注入 exportService/authorizedExportService | 同上（家庭分支走 authorized） | — | 低 |

---

## 2. 已确认的授权缺陷

### PERM-P0-CATEGORY-01（已证实，隔离实测复现）

- **事实**：访客（GUEST，只读角色）在隔离账本通过 UI 完成分类停用写入 ×3（投资 id=107、利息 108、分红 109，ACTIVE→INACTIVE，audit_log id 13-15 `CATEGORY_DEACTIVATE SUCCESS`）。
- **缺口本质**：`CategoryService` 全部写方法（`create`/`update`/`deactivate`/`activate`，CategoryService.java:143 起各方法）**不接收也不校验任何身份上下文**；`CategoryViewModel` 无家庭模式分支（familyFinance 出现次数=0）；`CategoriesController` 按钮绑定（:92-100）只依赖选中态。
- **违反的自身规范**：第二阶段矩阵明文"隐藏按钮不是授权依据"（V2_PHASE2_ACCEPTANCE_REPORT.md §2 末行）——分类页连"隐藏按钮"这一层都没有，后端更是完全敞开。
- **波及面**：分类是家庭级公共配置（影响全部成员的记账与统计口径）；泄露操作者为任意登录身份，包括访客。停止前未逐一实测的分类**新增/改名**与同一服务的其他写方法属同一缺口（同一服务层无守卫），按同缺陷计。
- **现场**：全部证据在仓库外隔离环境（`billing-acceptance/`），真实账本与正式 dist 零关联。

## 3. 仅存在疑点、尚未证实的路径

1. **PrivilegedOperationsService 逐方法复读**（ImportService.executeImport/undoImport、RestoreService.restore/rollbackRestore、backup delete/cleanup/adopt）：guard=14 且第二阶段矩阵声明"管理员+近期验证"，本轮抽查 `setDailyBackupEnabled`（SettingsController:248 调用）与类级守卫计数，未逐方法复读全部方法体——列入第 10 节补验，不作为缺陷。
2. **MemberService.deactivate(memberId) 与身份体系的联动语义**：档案停用对 `user_identity`/`auth_session` 的影响未验证（legacy 页不可达，暂无实际暴露面）。
3. **RecurringService 直调路径**（非家庭模式）在家庭模式是否完全不可达：RecurringViewModel 全部写方法已核对走 familyFinance 分支；`RecurringController` 其他按钮（btnGenerateNow 等）已经修复轮覆盖。残留疑点：无，但列为回归确认项。
4. **审计记录的 before/after JSON 是否足以追溯**（见第 7 节）：除 FamilyCollaborationService 系列在 payload 中手工嵌入 `actorIdentityId` 外，其余服务（含 CategoryService）的审计行无法定位操作者。

## 4. 正常受保护的写路径（对照组，证明授权框架本身可用）

- 记一笔/快捷记账保存：访客被拒（隔离实测，错误编号 BILL-2026-000002，业务表零变化）——`FamilyFinanceService.createTransaction` → `requireWriter`。
- 预算写：前端 `canWrite.not()` 禁用（BudgetsController.java:127-131）+ 后端 `requireWriter/requireModify`（:275/295）。
- 固定账单：`requireWriter/requireModify` + 访客只读刷新（PERM-MAN-01 修复轮 10 项回归）。
- 身份管理：`requireAdmin + requireRecentVerification`（AuthenticationService.java:124-125/170-171/191-192）。
- 隐私授权：所有者本人 + 近期验证（AccessControlService.java:59-62）。
- 特权操作：requireAdmin + requireRecentVerification（PrivilegedOperationsService，guard=14）。

**结论：授权组件（AccessContext/requireWriter/requireModify/requireAdmin/requireRecentVerification）设计完备且在 FamilyFinanceService 系正常工作；缺陷是部分服务从未接入该框架，而非框架失效。**

## 5. 第二阶段权限规则核对结果（V2_PHASE2_ACCEPTANCE_REPORT.md §2）

| 规则（矩阵原文） | 实现状态 |
|---|---|
| 新建个人账单/账户/预算/目标：管理员✓ 成员✓ 访客✗ | ✅ 已实现且实测 |
| 修改本人资源：✓/✓/✗ | ✅ requireModify 按所有者判定 |
| 管理家庭公开资源：管理员✓ 成员仅本人拥有 ✗访客 | ✅（账单/账户/预算/规则）；**分类未实现（P0）** |
| 创建/调整角色/停用成员：仅管理员+近期验证 | ✅ |
| 授予/撤销私人访问权：仅资源所有者本人 | ✅ |
| 查看操作日志：仅管理员 | SettingsController:228 经 privilegedOperations.auditLogs（admin 边界在服务层） |
| 备份/恢复/导入/批量清理/备份策略：管理员+近期验证 | ✅（PrivilegedOperationsService；逐方法复读列补验） |
| 导出：仅当前身份可见数据 | ✅ AuthorizedExportService + 测试 |
| **"隐藏按钮不是授权依据"** | ❌ 分类页两者皆无；预算页满足 |
| 成员切换清理状态 | ✅（上轮审计确认 auth_session revoked/重建机制） |

**分类管理的角色规则在第二阶段矩阵中没有条目** —— 按指令列为**待决策项**：修复前需明确"分类维护允许哪些角色"。本报告不代设口径；仅提示两个客观事实：(a) 分类是家庭级公共配置；(b) 矩阵对同类公共资源（预算为个人资源、规则支持 FAMILY 可见）的通行口径是 `requireWriter`（管理员+成员可写、访客拒绝）。

## 6. 分类 P0 缺陷根因（PERM-P0-CATEGORY-01）

```
CategoriesController.停用按钮
  └─ 绑定仅依赖表格选中态（CategoriesController.java:95-97）——访客可用
      └─ deactivateSelected()（:165-179）：referenceCount → ConfirmDialogs.confirmDangerous
          └─ CategoryViewModel.deactivate()（:131-134）：无身份、无 familyFinance 分支
              └─ CategoryService.deactivate(long categoryId)（:143-169）：
                   方法签名无 AccessContext；
                   方法体仅 require（存在性）+ ensureNotProtected（系统保护）+ isActive 校验
                   → 直接 categories.update(INACTIVE) + audit.success(SUCCESS)
```

- 设计意图考证：`CategoryViewModel` 构造器只有单服务版本（无 SecuritySession 注入点），说明分类页**先于**权限体系建成（第二阶段改造时未回补），与"矩阵无此条目"互为印证。
- 为什么记一笔被拒而分类停用成功：同一访客会话下，账单写路径首站即 `requireWriter`；分类写路径上不存在任何检查点。

## 7. 审计操作者身份问题（operator='local'）

- 机制：`AuditLog.OPERATOR_LOCAL = "local"`（AuditLog.java:31）为常量；`AuditService.success(...)`（AuditService.java:42/48/94）**不接收 actor 参数**，落库时硬编码 `OPERATOR_LOCAL`（:94）；`AuditLogRepository` 对 null 一律兜底为 "local"（:51）。
- 影响范围：**全部审计行**的 operator 字段都是 "local"，包括本次 P0 的三条 `CATEGORY_DEACTIVATE`——无法从审计日志回答"谁做的"。`audit_log` 表也没有独立的身份列。
- 现有补偿手段（不完整）：仅 `FamilyCollaborationService` 系列在 before/after JSON payload 中手工写入 `actorIdentityId`（FamilyCollaborationService.java:62/71/92/117）；`CategoryService` 的审计 payload 不含任何身份信息 → 本事件在审计层面完全无法归因到访客会话（表结构 + 日志文件同样无记录）。
- 其他服务的同类问题：所有经 `AuditService.success(action, targetType, targetId, before, after)` 四参重载写入的服务（Category/Txn/Budget/Backup 等）均无身份；这是**系统性审计归属缺陷**，非分类独有。
- 定级建议：与 P0 分开跟踪（建议 P1"审计可追溯性"）：修复方向为 `AuditService.success` 增加 actor 重载并从 `SecuritySession` 自动带出身份，写操作服务逐个补传。**本轮不改历史数据。**

## 8. 最小修复文件清单（PERM-P0-CATEGORY-01，待批准后执行）

| # | 文件 | 改动 | 性质 |
|---|---|---|---|
| 1 | `src/main/java/com/billing/service/CategoryService.java` | 写方法（create/update/deactivate/activate）增加 `AccessContext actor` 首参，方法体首行 `requireWriter(actor)`（口径待第 5 节决策项确认） | 签名变更 |
| 2 | `src/main/java/com/billing/ui/viewmodel/CategoryViewModel.java` | 构造器增加 `FamilyFinanceService`/`SecuritySession`（仿 BudgetViewModel 双构造模式）；写方法按家庭分支传 actor；非家庭模式保持旧行为 | 签名变更 |
| 3 | `src/main/java/com/billing/ui/category/CategoriesController.java` | 写按钮增加 `canWrite` 禁用绑定（仿 BudgetsController.java:127-131）；调用点同步传参 | 调用点调整 |
| 4 | `src/main/java/com/billing/app/AppServices.java`（如需） | CategoryViewModel 装配点同步 | 装配调整 |
| 5 | `src/test/java/com/billing/security/CategoryAuthorizationTest.java`（新增） | 第 9 节矩阵测试 | 新增测试 |
| 6 | （可选加固，同批或后续）`BudgetService/MemberService/SettingService` 文档注释标注"仅限非家庭模式/潜伏"，或同样补 actor | 加固 | 待决策 |

原则遵守：不改业务规则与财务计算；不捕获权限异常后继续写入；不新增访客权限；复用现有 requireWriter/requireModify/SecuritySession 组件。

## 9. 必须新增的测试

1. **分类角色矩阵**（核心）：管理员/成员 B/访客 D 三身份 × create/rename/deactivate/activate：
   - 访客：4 操作全部 `AccessDeniedException`，分类表零变化（表摘要断言，沿用本轮 digest 方法）；
   - 成员：按第 5 节决策口径（若定为 requireWriter：允许）；
   - 管理员：允许；
   - 审计行断言：成功操作产生 CATEGORY_* 行（操作者身份断言在第 7 节修复落地前只能断言 action/result）。
2. **UI 层**：CategoriesController 按钮对访客禁用（仿 BudgetAndRecurringUiTest 的 canWrite 绑定断言）。
3. **回归防线**：MemberViewModel（legacy）如保留，补"家庭成员模式下不可达"的架构测试或直接删除该页（决策项）。
4. **SettingService**：如保留无守卫，至少补一条文档性测试固化"仅外观键经此通道"的现状。

## 10. 修复优先级与后续验收顺序

1. **P0（先决）**：PERM-P0-CATEGORY-01 按第 8 节修复 + 第 9 节测试全绿 + 全量 verify；
2. **P1**：审计操作者身份（AuditService 增加 actor 通道，服务逐个补传；先覆盖全部写服务，读操作可后置）；
3. **P1（决策后）**：分类角色口径落定 → 更新第二阶段矩阵文档或 phase4 附录；
4. **P2（补验）**：PrivilegedOperationsService 逐方法复读（导入/恢复/删除备份五方法体）；
5. **P2**：MemberViewModel legacy 页处置决策（删除或补守卫）；
6. **之后**：恢复权限专项补验——从阶段 1 未测项（账单作废/编辑提交、固定账单草稿确认、导入页、家庭成员管理页）继续，用**新的隔离账本副本**（P0 现场保留不动）；阶段 2-7 顺序不变。

## 证据索引

- P0 现场：`billing-acceptance/evidence/`（仓库外）——acc-62~65 截图、digest-s1-base/quickentry/LEAK.json、隔离 DB（保留原状，三分类维持 INACTIVE）
- 本轮只读核对文件：`CategoriesController.java`、`CategoryViewModel.java`、`CategoryService.java`、`BudgetsController.java`、`BudgetViewModel.java`、`BudgetService.java`、`TxnListViewModel.java`、`AccountListViewModel.java`、`BalanceAdjustViewModel.java`、`MemberViewModel.java`、`MembersController.java`、`NavItem.java`、`FamilyCenterController.java`、`FamilyCollaborationService.java`、`AuthenticationService.java`、`AccessControlService.java`、`FamilyFinanceService.java`、`PrivilegedOperationsService.java`、`AuditService.java`、`AuditLog.java`、`AuditLogRepository.java`、`SettingService.java`（调用清点）、`ThemeManager.java`、`ImportExportController/ViewModel.java`、`ReportsController.java`、`V2_PHASE2_ACCEPTANCE_REPORT.md`
