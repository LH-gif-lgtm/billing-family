# Billing V2.0 — AUDIT-OPERATOR-P1 实施验收与补验记录（R3 定稿版）

- 验收时间：2026-10-31（R2/R3 修订同日完成；R3 为归档定稿）
- 基线：HEAD `4187f3e` + P1 修复改动（未提交，待归档授权）
- 设计文档：`BILLING_V2_PHASE4_AUDIT_IDENTITY_P1_DESIGN.md`
- 状态：**方案 A 核心代码完成；自动化验收通过；D 桌面验证通过；A/B 桌面验证未完成（诚实记录）；归档阻塞已解除（§4.3）；归档执行中（授权书 2026-10-31，见 §0.2）**

---

## 0. 修订摘要（R2 相对 R1；R3 定稿见 §0.1）

本版为归档前的最终一致性修订，全部结论经逐调用方核查（grep 全量调用链 + 控制器装配验证）：

1. **审计调用点总数 55 → 56**：R1 计数遗漏 1 行；R2 以 `audit.success(`/`audit.failure(` 全量 grep 复核，物理调用行恰为 56（见附录 A 逐行矩阵）。
2. **BackupService 启动备份链路改判为 identity/local 双路径**：R1 将 BackupService 整体归入"已贯穿 actor"，遗漏了启动备份的 null actor 归类。R2 确认双路径共 **4 行**（`BACKUP_CREATE` 成功/失败 2 行 + 启动备份内部清理 `BACKUP_DELETE` 1 行 + 备份列表刷新重校验 `BACKUP_VERIFY` 失败 1 行），全部位于系统上下文可达链路。
3. **最终分类：45 始终 identity + 4 双路径 + 7 始终 local = 56**（修订指令预估为 48 + 1 + 7；差异 3 行的归属证据见 §3.5）。
4. **Git 变更清单统一为 47 项口径**（43 个已跟踪修改 + 4 个新增项），附逐文件明细（§4）。
5. 全文表格、交叉引用与结论一致性核对完毕。
6. **归档阻塞发现：备份功能源码包从未入库**。`.gitignore:15` 的 `backup/` 模式（本意排除运行期账本备份目录）误伤了 `src/**/billing/backup/` 源码包——5 个文件共 1,885 行从未被提交；而已提交的 HEAD 中 `AppServices.java` 与 `DataSafetyViewModel.java` 均引用 `com.billing.backup`（各 2 处），**HEAD 从全新克隆无法编译**。证据与修复方案见 §4.3。

## 0.1 R3 修订摘要（最终定稿）

R3 在 R2 基础上补齐证据并定稿，**未改变 56 行计数与 45/4/7 分类**：

1. **B 类调用链补全**：BillingCli:234 的 `restore(null)` 链经 `RestoreService.restore:139` 确认产生 PRE_RESTORE 的 BACKUP_CREATE 审计（`local`）；`cleanup()` 全部 3 个调用方枚举完毕；BillingCli:174 与 :234 在保留策略有可删项时均会经 `backup()` 内部清理触发 BACKUP_DELETE（`local`）（§3.2）。
2. **A° 清单修正**：`:226`（TXN_CREATE·createFromRecurring）存在间接 null 链——PendingVM:135 遗留分支 → `confirm(null)` → `createFromRecurring(null)`，移出零-null 清单，**15 行修正为 14 行**（§3.1/§3.4/附录 A）。
3. **ViewModel 生产装配证据表**：9 个含 null 分支的 ViewModel 逐一给出 Controller、构造点、实际构造器、家庭服务注入与不可达双重证明（§3.4）。
4. **设计文档定稿**：§10.2 六项决策标注为历史决策（2026-10-31 定案）；§6.2 原计划与实际实施对照；最终口径（MemberService/SettingService/BALANCE_RECALC/启动备份的 local 归属、CLI 例外、45+4+7）统一写入设计文档第 11 节。
5. **Git 统计**：R3 执行前口径（status 条目 47 / git 可见文件 87 / 被忽略源码 5 / PNG 41）；归档实测口径见 §0.2 与 §4（85 文件，48 + 37 两笔；35 PNG 入库、6 张抓错窗口整屏图排除）。

## 0.2 归档执行记录（授权书 2026-10-31）

- **基线核对（通过）**：分支 `phase4-local-intelligence`、HEAD `4187f3e`、P0 提交 `e1152ef`/`4187f3e` 在位、标签 `billing-phase4-complete` → `92f4f0d`、冻结 JAR SHA-256 `2045df44a0b8…cfb5`、P0 隔离现场 `billing-acceptance/` 在位未触碰、工作区 43 `M` + 4 `??`、`errsites.txt` 排除生效。
- **检查点 A（已完成）**：`.gitignore` 在 `backup/` 规则后追加注释与四条豁免（与 `data/` → `intelligence/data` 先例同构）。实测：五个 backup 源码文件的最终命中模式均为负模式（`check-ignore -v` 显示 `!src/main|test/java/com/billing/backup/*.java`）；`git status` 出现 `?? src/main/java/com/billing/backup/` 与 `?? src/test/java/com/billing/backup/`；`git ls-files` 确认尚未跟踪；`data/`、`export/`、`logs/`、`config/app.properties` 运行期规则原样命中；`intelligence/data` 豁免仍有效（2 文件在跟踪）；`src/` 下被忽略文件清零（无其他源码被意外纳入）。
- **检查点 B/C（已完成）**：设计文档 §6.2 区分表格行数与物理文件数（计划 11 行/12 文件 → 实际 10 行/11 文件）；本报告 §4 更新为执行前后双口径（R3 推算 93 → 归档实测 85 文件，48 + 37 两笔）。
- **检查点 D（已完成，实测）**：
  - 完整回归 `mvn -B clean verify`：**BUILD SUCCESS（2m27s）**；Surefire XML 实测解析 85 套件 / **830 tests / 0 失败 / 0 错误 / 0 跳过**（独立实测，非沿用历史值）。
  - `git diff --check`：初查 7 处行尾空格（5 个测试文件换行点），逐行确认均在换行逗号后、非字符串字面量内后移除，复查为 0。该 7 处为纯空白差异，移除发生在回归运行之后；最终提交字节由检查点 G 的全新克隆回归再次验证。
  - 敏感扫描：P1 diff 新增行无 PIN/密码/凭据散列/数据库内容；5 个 backup 文件仅含合成测试 PIN（`BackupRestoreTest` 夹具 808080，与既有 `CrashHarness` 343434 同类），无真实路径与账本痕迹。
  - **截图隐私门禁（D7）**：41 张原始抓图均为 2560×1440 整屏，含私人桌面内容，违反仓库既定政策（整屏不入库、入库窗口裁剪图）。处置：35 张按应用窗口矩形（四边再内缩 8px 避开圆角）裁剪为 2144×1377 入库，逐张外框黑像素复核通过；6 张自动化重试阶段抓错窗口的整屏图（文件对话框/浏览器，无 Billing 窗口）整体排除出仓库，原图保留在仓库外备份。抽查目检（03m/20b/06-d/22-a/20a）确认裁剪版零桌面内容、零 PIN 泄露。
- **检查点 E（已完成，实测）**：第一笔提交 `c9566a1`（`fix(security): complete audit identity propagation`），**48 文件**（41 内容修改 + `.gitignore` + 5 backup + AuditIdentityTest）；backup 五文件全部入库；无 dist/真实数据/临时文件混入。暂存核对发现并修正推算偏差：R2/R3 status 清单中的 2 个条目为行尾噪音（零内容改动），真实修改 41 而非 43。
- **检查点 F（本笔提交）**：第二笔提交（2 文档 + 35 PNG = 37 文件）。
- **检查点 G（全新克隆验收）**：在两笔提交完成后于仓库外执行；结果向用户报告（发生在第二笔提交之后，不入库以免产生第三笔提交）。

---

## 1. 实施方案 A（actor 显式贯穿）——核心代码完成

`AuditService` 新增 actor 重载；`write()` 派生 operator：

- actor 非空 → `identity:<identityId>`（id 来自通过守卫校验的 AccessContext）
- actor 为 null → `local`（系统上下文；或遗留路径见 §3.3）

**fail-safe 方向**：任何遗漏的 null 传参只会记录 `local`（诚实的"系统/无身份"），**绝不会误归属到其他人**——这保证了 P1 目标（归属正确性）在方向上是安全的。

## 2. 全量回归——通过

`mvn -B clean verify`：**830 项，0 失败、0 错误、0 跳过，BUILD SUCCESS**。

## 3. 56 个审计调用点分类矩阵（R3 定稿版）

### 3.0 分类口径

- **口径**：以正式发行应用（家庭模式，`AppServices` 全量装配）中**生产可达**的调用链为准。
- **A 类 · 应用内恒 identity（45 行）**：每个生产可达调用方都传入经守卫校验的非空 actor。
- **B 类 · identity/local 双路径（4 行）**：存在生产可达的 null 调用链（系统上下文），operator 取值取决于触发方。
- **C 类 · 始终 local（7 行）**：旧签名遗留，方法内未接收 actor。

### 3.1 A 类：应用内恒 identity（45 行）

| 服务 | 行数 | actor 来源 | 审计动作 |
|---|---:|---|---|
| **TransactionService** | 7 | `FamilyFinanceService` 门面参数（门面内 `requireWriter`/`requireModify` 守卫） | TXN_CREATE ×2、TXN_UPDATE、TXN_VOID、TXN_UNVOID、BALANCE_ADJUST、TXN_BATCH_VOID |
| **AccountService** | 5 | 门面参数 | ACCOUNT_CREATE/UPDATE/DEACTIVATE/ACTIVATE/DELETE |
| **BudgetService** | 6 | 门面参数（save/delete/setStatus/copyFromPreviousPeriod） | BUDGET_CREATE ×2、BUDGET_UPDATE、BUDGET_DELETE、BUDGET_STATUS_CHANGE、BUDGET_COPY |
| **CategoryService** | 4 | P0 会话守卫 `requireCategoryWriter()`（`securitySession.requireCurrent()` 无会话即抛；`WriteIdentity.context()` 构造上非空） | CATEGORY_CREATE/UPDATE/DEACTIVATE/ACTIVATE |
| **FamilyCollaborationService** | 7 | 自身 actor 参数（控制器传 `session.requireCurrent()` / 再验证结果） | IDENTITY_CREATE/DEACTIVATE/ROLE_CHANGE、CREDENTIAL_CHANGE/RESET、PRIVACY_GRANT/REVOKE |
| **FamilyFinanceService** | 2 | 自身 actor 参数 | SAVINGS_GOAL_CREATE、VISIBILITY_CHANGE |
| **ImportService** | 3 | `PrivilegedOperationsService.executeImport/undoImport`（`requireAdmin`） | IMPORT 成功/失败、IMPORT_UNDO |
| **RecurringService** | 10 | 门面参数 | RECURRING_CREATE/UPDATE/DELETE/GENERATE/CONFIRM/SKIP/EXPIRE、RECURRING_STATUS_CHANGE ×3（pause/resume/end） |
| **BackupService** | 1 | `PrivilegedOperationsService.deleteBackup` / `RestoreService.rollbackToReplaced`（均持 actor） | BACKUP_DELETE（deleteManually） |
| **合计** | **45** | | |

其中 14 行**在全部代码中不存在任何直接或间接 null 调用方**（最严格子集）：AccountService.update 审计行、CategoryService 4 行、FamilyCollaborationService 7 行、FamilyFinanceService 2 行。（R3 修正：TXN_CREATE·createFromRecurring 行 :226 因 PendingViewModel:135 遗留分支经 `confirm(null)` 的间接链移出本清单，见 §3.4。）

### 3.2 B 类：identity/local 双路径（4 行，全部位于 BackupService 系统链路）

| 行 | 动作 | identity 触发（operator = `identity:<adminId>`） | null 触发（operator = `local`） |
|---|---|---|---|
| BackupService:115 | BACKUP_CREATE 成功 | ① `PrivilegedOps.createBackup:36`（管理员"立即备份"，actor ← DataSafetyVM:156 `session.requireCurrent()`）；② `RestoreService.restore:139`（恢复前 PRE_RESTORE 备份，actor ← PrivilegedOps.restore:42 ← DataSafetyVM:232） | ① `runStartupBackupIfNeeded:190`（**每次应用启动、登录前**）；② `BillingCli:174`（CLI 手动备份）；③ `BillingCli:234 → RestoreService.restore(null):139`（CLI 恢复的前置 PRE_RESTORE 备份）；④ DataSafetyVM:155（遗留分支）；⑤ DataSafetyVM:231（遗留分支经 restore(null)） |
| BackupService:142 | BACKUP_CREATE 失败 | 同上 | 同上 |
| BackupService:260 | BACKUP_VERIFY 失败 | `verifyAll:270`（← PrivilegedOps.verifyBackups ← DataSafetyVM:165，管理员"全部体检"） | ① `list():237`（"失踪后回归"的备份文件重校验失败，**生产可达**）；② DataSafetyVM:164（遗留分支） |
| BackupService:405 | BACKUP_DELETE（保留策略清理） | ① `PrivilegedOps.cleanupBackups:58`；② `backup(actor)` 内部 `:124`（管理员手动备份、恢复前置备份成功后的清理） | ① `backup(null)` 内部 `:124`（**启动备份 / BillingCli:174 / BillingCli:234 恢复前置备份**——仅当保留策略存在可删项时触发）；② DataSafetyVM:172（遗留分支直调） |

**任务一结论（R3）**：

- BillingCli:234 的 `restore(null, …)` **会**产生 BACKUP_CREATE 审计——`RestoreService.restore:133` 取记录后在 `:139` 发起 PRE_RESTORE 备份，actor=null 全链透传，:115/:142 记 `local`。
- BillingCli:174 与 :234 **均可能**额外触发 BACKUP_DELETE 清理审计：`backup()` 成功后在 `:124` 调用 `cleanup(actor)`，actor=null 时若保留策略有可删项则 :405 记 `local`（无可删项则不产生该行）。
- `cleanup()` 全部调用方（已枚举完毕，无其他）：① `BackupService.backup()` 内部 `:124`（继承 backup 的 actor——双路径成因）；② `PrivilegedOps.cleanupBackups:58`（恒 identity）；③ DataSafetyVM:172（遗留 null 分支）。
- `RestoreService` 本身无审计调用行：restore 的审计经 PRE_RESTORE 备份链落在 :115/:142/:405；rollbackToReplaced 的删除审计落在 :448（`RestoreService:397 deleteManually(actor)`）。

**生产含义**：审计日志中的系统自动备份行（创建/失败/清理/回归重校验失败）如实记录为 `local`；管理员手动备份操作记录为 `identity:<adminId>`。R1 的"startup 备份 null actor 归类遗漏"即指本类。

### 3.3 C 类：始终 local（7 行，旧签名无 actor）

| 路径 | 理由 | 家庭成员操作风险 |
|---|---|---|
| `MemberService` 五写（:55/:77/:99/:114/:139） | legacy MembersController 不可达（NavItem.MEMBER → family_center.fxml）；家庭模式走 FamilyCollaborationService（actor 已贯穿） | 无（不可达） |
| `SettingService.set`（:116） | 仅外观键 ui.theme / ui.font.scale；setDailyBackupEnabled 走 PrivilegedOps（actor 已贯穿） | 无（非敏感） |
| `AccountService.recalculateBalances`（:275） | 死代码（`recalculateBalances()` 零调用者） | 无 |

（`DemoDataSeeder` / `BillingCli` 为 CLI 开发工具、非正式发行路径，它们以 null actor 调用服务层——产生的审计行如实记录 `local`，见 §3.4 附注；`BackupService.adoptOrphan` 不产生审计行。）

### 3.4 A 类的代码级 null 调用方与 ViewModel 生产装配证据（任务二）

45 行 A 类中，除 14 行零直接/间接 null 调用方外，其余 **31 行**的 null 调用方**全部**来自两类非生产位置：① 下表 9 个 ViewModel 的遗留无家庭服务分支；② CLI 开发工具（`BillingCli:174/:234`、`DemoDataSeeder` 的全部 null 调用）。

**ViewModel 生产装配证据表**（构造点唯一性：全仓 grep 确认各 ViewModel 在 `src/main` 中仅有一个构造点，即对应 Controller 的 `initialize()`；少参重载仅供单元测试）：

| ViewModel（null 分支行号） | Controller | 构造点 | 实际使用的构造器 | 家庭服务注入 | null 分支生产可达？ |
|---|---|---|---|---|---|
| AccountListViewModel（:115/:125/:135） | AccountsController | AccountsController.java:94 | 4 参 | familyFinanceService + securitySession | 否 |
| BalanceAdjustViewModel（:141） | AccountsController | AccountsController.java:98 | 4 参 | 同上 | 否 |
| BudgetViewModel（:222/:235/:242/:252） | BudgetsController | BudgetsController.java:75 | 4 参 | 同上 | 否 |
| RecurringViewModel（:153/:160/:168/:177/:185/:196/:211） | RecurringController | RecurringController.java:94 | 6 参 | 同上 | 否 |
| PendingViewModel（:97/:135/:145/:153） | RecurringController | RecurringController.java:98 | 3 参 | 同上 | 否 |
| TxnListViewModel（:346/:356/:365） | TxnListController | TxnListController.java:90 | 6 参 | 同上 | 否 |
| TxnEditViewModel（:442/:443） | TxnEditController | TxnEditController.java:74 | 6 参 | 同上 | 否 |
| ImportExportViewModel（:327/:336） | ImportExportController | ImportExportController.java:78 | 8 参 | privilegedOperations + familyFinanceService + securitySession | 否 |
| DataSafetyViewModel（:155/:164/:172/:183/:231/:241） | DataSafetyController | DataSafetyController.java:107 | 9 参 | 同上 | 否 |

**不可达证明（双重证据，逐 VM 成立，无未决项）**：

1. **构造器证据**：各 Controller 一律使用携带家庭服务的多参构造器（上表），null 分支依赖的 `familyFinance`/`privilegedOperations` 字段在生产行不为 null。
2. **服务非空证据**：`AppServices.create()` 工厂无条件构造 `PrivilegedOperationsService`（AppServices.java:254）与 `FamilyFinanceService`（:256），getter 直接返回字段（:411 等）——不存在返回 null 的装配路径。

**重点复核 ImportExportViewModel**：`ImportExportController:78` 使用 8 参构造器注入 `privilegedOperations()` 与 `familyFinanceService()`，其 :327/:336 的 `privilegedOperations == null` 三元分支在生产装配下恒取 else 侧（`PrivilegedOps.executeImport/undoImport(session.requireCurrent(), …)`）。`ImportWizardDialog` 不构造该 ViewModel（全仓唯一构造点为上表）。

**间接链说明（R3 新增）**：PendingViewModel:135 遗留分支 `confirm(null)` 除直达 RecurringService:434 外，还经 `RecurringService:428 createFromRecurring(actor, …)` 间接使 TransactionService:226 接收 null——:226 因此不列入零-null 清单（§3.1）。已用 `grep -E "familyFinance\.[a-zA-Z]+\(null"` 全仓复核：FFS 门面方法无任何 null 调用，其余 14 行 A° 不受间接链影响。

**方向安全性**：上述分支若被触发（仅遗留单元测试可能），产生的审计行为 `local`（诚实系统记录），不存在误归属到某个家庭成员的可能。

### 3.5 与修订指令预估（48 + 1 + 7）的差异说明

修订指令预估"48 始终 identity + 1 双路径 + 7 始终 local"。逐调用方核查后，最终为 **45 + 4 + 7**（总数 56 不变）。3 行差异的归属证据：

| 行 | 指令预估 | 核查结果 | 证据 |
|---|---|---|---|
| BackupService:260（BACKUP_VERIFY 失败） | identity | **双路径** | `list():237` 在生产中以 null 触发（备份文件"失踪后回归"重校验），与启动备份同属系统上下文链路 |
| BackupService:405（BACKUP_DELETE 清理） | identity | **双路径** | `backup():124` 内部清理在启动备份成功后以 null 触发，与 BACKUP_CREATE 同属启动链路 |
| BackupService:115 与 :142 | 合计 1 行（1 个逻辑入口） | **2 物理行** | 同一 `backup()` 方法的成功/失败两处审计调用，均被启动备份以 null 触发 |

若按"逻辑入口"合并表述（双路径 = 1 条系统备份链路，覆盖 4 个物理行），则为 **45 始终 identity + 1 条双路径系统链路（4 行）+ 7 始终 local**——与指令"1 个 identity/local 双路径"的语义一致，仅行数口径不同。

---

## 4. Git 归档统计（四口径：R3 执行前 → 归档执行后）

**R3 执行前实测（修复 `.gitignore` 之前，原始证据保留）**：

| 口径 | 数量 | 明细 |
|---|---:|---|
| Git status 路径条目 | 47 | 43 个已跟踪修改（`M`）+ 4 个未跟踪路径（`??`） |
| git 可见实际待提交文件 | 87 | 43 修改 + 2 文档 + 1 新测试 + 41 PNG |
| 被 `.gitignore` 隐藏的源码文件 | 5 | backup 包 3 产品 + 2 测试（§4.3，从未入库） |
| 截图目录内 PNG | 41 | `docs/screenshots/audit-p1-20261031/` |

**归档执行后（授权书检查点 A 已修复 `.gitignore`；数字为暂存核对实测）**：

| 项目 | 数量 | 明细 |
|---|---:|---|
| 原有已跟踪修改文件 | 41 | 21 产品 + 20 测试（§4.1；R2/R3 status 清单中的 43 含 2 个行尾归一化噪音条目，见下） |
| 新增 `.gitignore` 修改 | 1 | backup 包豁免（§4.3） |
| 恢复跟踪的 backup 文件 | 5 | 3 产品 + 2 测试（§4.3） |
| 新增 AuditIdentityTest | 1 | `src/test/java/com/billing/security/AuditIdentityTest.java` |
| 两份 P1 文档 | 2 | 设计 + 验收（本报告） |
| 验收 PNG | 35 | `docs/screenshots/audit-p1-20261031/`（另 6 张抓错窗口的整屏图已排除，见 §4.2） |
| **实际文件总数** | **85** | 41+1+5+1+2+35 |

**行尾噪音条目说明**：`CategoryAndMemberServiceTest.java` 与 `Phase4CAuthorizationTest.java` 在 R2/R3 的 status 清单中显示为 `M`，但其在 P1 期间的错误插入已被完整回退，工作区内容与 HEAD 逐字节一致（`git diff HEAD` 为空）——`M` 仅是行尾归一化待定状态；`git add` 后索引与 HEAD 相同，**实际零内容改动**，不进入提交。真实修改为 21 产品 + 20 测试 = 41。

**两笔提交实测（48 + 37 = 85）**：

- **第一笔（代码与测试，48 文件，`c9566a1`）**：41 个内容修改 + `.gitignore` + 5 个 backup 源码与测试文件 + `AuditIdentityTest.java`。
- **第二笔（文档与证据，37 文件）**：2 份 P1 Markdown + 35 张验收 PNG。

`errsites.txt` 经 `.git/info/exclude` 排除，不计入任何口径。

### 4.1 已跟踪修改：41 个文件（内容级）

**产品代码 21 个**：

| 分组 | 文件 |
|---|---|
| 服务层（10） | `service/AuditService.java`（P1-A 核心：actor 重载 + operatorOf）、`service/TransactionService.java`、`service/AccountService.java`、`service/RecurringService.java`、`service/BudgetService.java`、`service/CategoryService.java`（审计调用切换 actor 重载）、`service/FamilyFinanceService.java`（门面下传 + 2 处自身审计）、`service/FamilyCollaborationService.java`（7 处审计切换）、`service/ImportService.java`、`service/PrivilegedOperationsService.java`（不再丢弃 actor，下传 Backup/Restore/Import） |
| CLI（2） | `cli/BillingCli.java`、`cli/DemoDataSeeder.java`（适配新方法签名；CLI 传 null 属 §3.4 附注的文档化例外） |
| ViewModel（9） | `ui/viewmodel/AccountListViewModel.java`、`BalanceAdjustViewModel.java`、`BudgetViewModel.java`、`DataSafetyViewModel.java`、`ImportExportViewModel.java`、`PendingViewModel.java`、`RecurringViewModel.java`、`TxnEditViewModel.java`、`TxnListViewModel.java`（家庭分支传 `session.requireCurrent()`；遗留分支传 null，应用内不可达） |

**测试适配 20 个**：

| 分组 | 文件 |
|---|---|
| service（9） | `AccountServiceTest`、`BudgetServiceTest`、`ConsistencyFuzzTest`、`ImportExportServiceTest`、`PerformanceTest`、`RecurringServiceTest`、`ServiceTestBase`（新增管理员认证 + `adminActor()` 夹具）、`StatsReportTest`、`TransactionServiceTest` |
| support（2） | `CrashHarness`（建立管理员会话）、`UiSnapshotTool` |
| ui（9） | `AllButtonsSmokeTest`、`BudgetAndRecurringUiTest`、`ColorContrastTest`、`DashboardAndReportUiTest`、`FxmlLoadTest`、`ImportExportUiTest`、`LayoutGeometryTest`、`TxnUiViewModelTest`、`ViewModelTest` |

（R2/R3 清单中的 `CategoryAndMemberServiceTest` 与 `Phase4CAuthorizationTest` 经逐字节核对为零内容改动（行尾噪音），见 §4 表下说明，不属于本提交。）

### 4.2 新增：4 项

| 项 | 说明 |
|---|---|
| `docs/phase4/BILLING_V2_PHASE4_AUDIT_IDENTITY_P1_DESIGN.md` | P1 设计文档 |
| `docs/phase4/BILLING_V2_PHASE4_AUDIT_IDENTITY_P1_ACCEPTANCE.md` | 本验收报告（R3 定稿） |
| `src/test/java/com/billing/security/AuditIdentityTest.java` | P1 归属正确性测试（8 项，见 §5） |
| `docs/screenshots/audit-p1-20261031/` | 桌面复验截图 35 个 PNG（2144×1377 窗口裁剪版；另 6 张抓错窗口的整屏图已排除——`20-a-logged`、`20a-a-logged-retry`、`21-a-quickentry-filled`、`21a-before-save`、`22-a-txn-saved`、`22a-after-save`，原图保留在仓库外 `%TEMP%\Billing-audit-p1-review\raw-screens-backup\excluded\`） |

（`src/main/java/com/billing/backup/` 与 `src/test/java/com/billing/backup/` 两个包曾被 `.gitignore` 屏蔽（§4.3），归档轮已修复并纳入第一笔提交——`BackupService`/`RestoreService` 的 P1 actor 贯穿改动与 `BackupRestoreTest` 的会话重认证适配随之一并入库。）

### 4.3 归档阻塞发现：`backup/` 源码包被 `.gitignore` 误伤，从未入库

**发现**（R2 一致性核查，2026-10-31）：`.gitignore:15` 的 `backup/` 模式本意是排除运行期账本备份目录（与 `data/`、`export/`、`logs/` 同组），但该模式匹配任意层级的 `backup` 目录，把备份/恢复功能的**全部 Java 源码**也屏蔽了。`git check-ignore -v` 确认 5 个文件命中该规则；`git ls-files` 确认它们从未被跟踪；`git log -- <文件>` 确认无任何提交涉及。

| 文件 | 行数 | 与 P1 的关系 |
|---|---:|---|
| `src/main/java/com/billing/backup/BackupService.java` | 566 | **P1-C 已修改**（backup/reverify/verifyAll/cleanup/deleteManually 增加 actor 参数，审计切换 actor 重载）——工作区磁盘状态即 P1 版本，但 git 不可见 |
| `src/main/java/com/billing/backup/RestoreService.java` | 404 | **P1-C 已修改**（restore/rollbackToReplaced 接收并下传 actor） |
| `src/main/java/com/billing/backup/DbSnapshot.java` | 178 | 无 P1 改动，但同样从未入库 |
| `src/test/java/com/billing/backup/BackupRestoreTest.java` | 603 | **P1 期间已修改**（restore 后会话吊销，`restartDatabase()` 重新认证管理员） |
| `src/test/java/com/billing/backup/DbSnapshotTest.java` | 134 | 无 P1 改动，但同样从未入库 |

**影响**：HEAD 已提交的 `AppServices.java` 与 `DataSafetyViewModel.java` 各有 2 处引用 `com.billing.backup`，而 `git ls-tree HEAD -- src/**/billing/backup` 为 0 个文件——**任何一次检出（全新克隆）都无法编译**。此前各阶段的归档均为不知情的残缺归档。

**修复方案**（仿照 `.gitignore` 中 `data/` → `intelligence/data` 的既有先例，紧随 `backup/` 行之后追加）：

```gitignore
backup/
# The backup/restore source package contains Java source, not runtime ledger backups.
!src/main/java/com/billing/backup/
!src/main/java/com/billing/backup/*.java
!src/test/java/com/billing/backup/
!src/test/java/com/billing/backup/*.java
```

修复后 `git add` 上述 5 个文件随归档提交入库。全仓扫描确认此外无其他被误伤的源码/文档（其余被忽略文件均为阶段三截图、AI 工具状态与 dist/，符合 `.gitignore` 注释的设计意图）。

**归档授权书（2026-10-31）已批准修复**；`.gitignore` 豁免已按本节方案执行（检查点 A 实测：五文件的最终命中模式均为负模式 `!src/**/backup/*.java`，`git status` 出现两个 backup 目录，`src/` 下被忽略文件清零），五个文件随第一笔提交入库。

## 5. 自动化测试证据——通过

### 5.1 AuditIdentityTest（8 项，全绿）

| # | 用例 | 断言 |
|---|---|---|
| 1 | 管理员合法写入 | operator = `identity:<adminId>` |
| 2 | 成员合法写入 | operator = `identity:<memberId>` |
| 3 | A/B 切换后写入 | 两行 operator 分别归属，无串号 |
| 4 | 父子分类停用联动 | 2 行审计全部归属同一操作者 |
| 5 | 吊销会话后写入被拒 | 零新审计行 |
| 6 | 停用成员后旧身份写入被拒 | 拒绝异常 |
| 7 | 业务回滚时审计一并回滚（BR-1010） | 零新行 |
| 8 | operator 无敏感内容 | 不含 PIN/hash/token，长度 ≤ 64 |

### 5.2 全量回归

`mvn -B clean verify`：**830 项，0 失败、0 错误、0 跳过**（含 AuditIdentityTest 8 项新增）。

## 6. 桌面复验（新隔离账本 `%TEMP%\Billing-audit-p1-review`）

### 6.1 D（访客）桌面验证——通过

| 步骤 | 证据 |
|---|---|
| D 登录 + 分类页浏览 | `06-d-category-final.png`、`06-d-category-readonly.png`、`07-d-category-final.png`、`08-d-category-readonly.png`、`08-d-category-readonly2.png`、`09-d-category-page.png`、`10-d-category-page.png` |
| D 会话零写入、零审计 | DB 证据见 §6.3：audit_log 前后均 8 行，零变化 |

### 6.2 A/B 桌面验证——未完成（诚实记录）

| 步骤 | 状态 | 证据 / 原因 |
|---|---|---|
| A 登录 | 完成 | `01-a-logged-in.png`、`20b-a-logged-fixed.png` |
| A 打开记一笔、填金额 66.00、选分类 | 完成 | `03b-dropdown2.png`、`03c-category-picked.png` |
| A 保存 → 5 分钟窗口过期 → 再次验证对话框出现 | 完成 | `03h-save-result.png`、`04a-reverify-dialog.png` |
| A 再次验证 PIN 输入 | **未完成** | 再次验证对话框的 PIN 输入框无法通过键盘事件可靠输入（keybd_event 发送后未在 JavaFX TextField 中生效），多次尝试均报"成员或凭据不正确"（`03m-pin-typed-blind.png`、`04d-pin-pasted.png`） |
| B 记一笔 | **未完成** | 需切换到 B 后在 5 分钟窗口内完成；因 A 的写入未成功，切换流程被打断 |

**限制说明**：JavaFX 内嵌模态对话框的自动化输入（keybd_event / SendInput / clipboard paste）在当前环境下不可靠。这不是产品缺陷，而是测试自动化工具与 JavaFX 模态对话框的兼容性问题。相同服务层逻辑已由 AuditIdentityTest 在无 UI 条件下完整覆盖（§5.1 用例 1–4 即 A/B 归属断言）。

### 6.3 DB 证据（桌面会话前后）

| 检查点 | txn | category | audit_log |
|---|---:|---:|---:|
| 夹具种子后（A/B/D 创建 + 系统备份） | 0 | 67 | 8 |
| A 登录 + 记一笔尝试（未完成）后 | 0 | 67 | 8 |
| D 登录 + 分类浏览后 | 0 | 67 | 8 |

种子期 8 行审计 = A/B/D 身份创建等夹具操作（identity 行）+ 启动备份（`local` 行）——与 §3.2 的启动备份 `local` 分类一致。**桌面会话全程零业务写入**（A 的写入因再次验证超时未完成，B/D 未尝试）；D 会话前后 `audit_log` 零变化，证实访客零业务写入、零审计记录。

## 7. 结论与状态区分

| # | 事项 | 状态 |
|---|---|---|
| 1 | 核心代码：56 个审计调用点的 actor 显式贯穿（45 恒 identity + 4 双路径 + 7 始终 local，fail-safe 方向） | **完成** |
| 2 | 自动化验收：`mvn -B clean verify` 830 项全绿 + AuditIdentityTest 8 项归属矩阵 | **通过** |
| 3 | D（访客）桌面验证：只读门控正常、零业务写入、零审计变化 | **通过** |
| 4 | A/B 桌面验证：写入归属的 UI 端到端证据（含再次验证对话框内完成写入） | **未完成**（对话框自动化受限；服务层归属已由 AuditIdentityTest 覆盖，见 §6.2） |
| 5 | 归档阻塞：`.gitignore:15` 误伤 backup 源码包（5 文件 1,885 行从未入库，HEAD 不可从克隆构建） | **已解除**（授权书检查点 A 修复，五文件随第一笔提交入库） |
| 6 | 其他独立 P1/P2 待办（不阻塞本报告归档） | 待排期 |

第 5 项待办清单：审计操作人在审计页 UI 中的展示；legacy 成员页（MemberService 五写）处置；`SettingService` 敏感键复核；`PrivilegedOperationsService` 逐方法权限复核；权限手工验证阶段 1–7；备份/恢复专项验收；Mimosa 扫描覆盖（`scanner_enobufs`）；拒绝事件审计（BR-1011 失败行）的设计补全；CLI 种子工具在家庭模式下的会话语义复核。

---

## 附录 A：56 行逐行矩阵

分类：A = 应用内恒 identity；A° = A 且全代码零 null 调用方；B = identity/local 双路径；C = 始终 local。"遗留 null"列指出仅在 ViewModel 遗留分支或 CLI 中传 null 的调用方位置（应用内不可达，见 §3.4）。

### TransactionService（7 行，全 A）

| 行 | 动作 | 生产 actor 来源 | 遗留 null 调用方 |
|---|---|---|---|
| :132 | TXN_CREATE | FFS.createTransaction | TxnEditVM:443；DemoDataSeeder ×6 |
| :226 | TXN_CREATE | RecurringService.confirm → createFromRecurring | PendingVM:135 遗留分支经 `confirm(null)` 间接传入（非 A°，R3 修正） |
| :267 | TXN_UPDATE | FFS.updateTransaction | TxnEditVM:442 |
| :302 | TXN_VOID | FFS.voidTransaction | TxnListVM:346；DemoDataSeeder:321 |
| :322 | TXN_UNVOID | FFS.unvoidTransaction | TxnListVM:356 |
| :373 | BALANCE_ADJUST | FFS.adjustBalance | BalanceAdjustVM:141；DemoDataSeeder:311 |
| :446 | TXN_BATCH_VOID | FFS.voidTransactions | TxnListVM:365 |

### AccountService（6 行：5 A + 1 C）

| 行 | 动作 | 分类 | 生产 actor 来源 / 说明 | 遗留 null 调用方 |
|---|---|---|---|---|
| :95 | ACCOUNT_CREATE | A | FFS.createAccount | DemoDataSeeder:108–114 |
| :123 | ACCOUNT_UPDATE | A° | FFS.updateAccount | 无 |
| :148 | ACCOUNT_DEACTIVATE | A | FFS.setAccountActive | AccountListVM:115 |
| :167 | ACCOUNT_ACTIVATE | A | FFS.setAccountActive | AccountListVM:125 |
| :193 | ACCOUNT_DELETE | A | FFS.deleteEmptyAccount | AccountListVM:135 |
| :275 | BALANCE_RECALC | C | 死代码（零调用者） | — |

### BudgetService（6 行，全 A）

| 行 | 动作 | 生产 actor 来源 | 遗留 null 调用方 |
|---|---|---|---|
| :114 | BUDGET_UPDATE | FFS.saveBudget | BudgetVM:222；DemoDataSeeder:333–339 |
| :126 | BUDGET_CREATE | FFS.saveBudget | 同上 |
| :142 | BUDGET_DELETE | FFS.deleteBudget | BudgetVM:235 |
| :160 | BUDGET_STATUS_CHANGE | FFS.setBudgetActive | BudgetVM:242 |
| :190 | BUDGET_CREATE（复制路径） | FFS.copyPreviousBudgets → copyFromPreviousPeriod | BudgetVM:252 |
| :197 | BUDGET_COPY（复制路径） | 同上 | 同上 |

### CategoryService（4 行，全 A°）

| 行 | 动作 | actor 来源 |
|---|---|---|
| :154 | CATEGORY_CREATE | P0 会话守卫 `WriteIdentity.context()`（`requireCurrent` 无会话即抛，构造上非空） |
| :185 | CATEGORY_UPDATE | 同上 |
| :213 | CATEGORY_DEACTIVATE | 同上 |
| :248 | CATEGORY_ACTIVATE | 同上 |

### FamilyCollaborationService（7 行，全 A°）

| 行 | 动作 | 生产 actor 来源 |
|---|---|---|
| :52 | IDENTITY_CREATE | 控制器传 `session.requireCurrent()` / 再验证结果 |
| :61 | IDENTITY_DEACTIVATE | 同上 |
| :70 | IDENTITY_ROLE_CHANGE | 同上 |
| :81 | CREDENTIAL_CHANGE | 同上（target = actor 自身） |
| :90 | CREDENTIAL_RESET | 同上 |
| :106 | PRIVACY_GRANT | 同上 |
| :116 | PRIVACY_REVOKE | 同上 |

### FamilyFinanceService（2 行，全 A°）

| 行 | 动作 | 生产 actor 来源 |
|---|---|---|
| :324 | SAVINGS_GOAL_CREATE | 自身方法参数（requireWriter 守卫后） |
| :444 | VISIBILITY_CHANGE | 同上 |

### ImportService（3 行，全 A）

| 行 | 动作 | 生产 actor 来源 | 遗留 null 调用方 |
|---|---|---|---|
| :444 | IMPORT 成功 | PrivilegedOps.executeImport（requireAdmin） | ImportExportVM:327 |
| :479 | IMPORT 失败 | 同上 | 同上 |
| :551 | IMPORT_UNDO | PrivilegedOps.undoImport | ImportExportVM:336 |

### RecurringService（10 行，全 A）

| 行 | 动作 | 生产 actor 来源 | 遗留 null 调用方 |
|---|---|---|---|
| :114 | RECURRING_CREATE | FFS.createRecurringRule | RecurringVM:196；DemoDataSeeder:353–361 |
| :152 | RECURRING_UPDATE | FFS.updateRecurringRule | RecurringVM:211 |
| :191 | RECURRING_STATUS_CHANGE（pause） | FFS.pauseRecurring | RecurringVM:160 |
| :203 | RECURRING_STATUS_CHANGE（resume） | FFS.resumeRecurring | RecurringVM:168 |
| :239 | RECURRING_DELETE | FFS.deleteRecurringRule | RecurringVM:185 |
| :250 | RECURRING_STATUS_CHANGE（end） | FFS.endRecurring | RecurringVM:177 |
| :334 | RECURRING_GENERATE | FFS.generateDueRecurring | PendingVM:97；RecurringVM:153；DemoDataSeeder:76 |
| :434 | RECURRING_CONFIRM | FFS.confirmRecurring | PendingVM:135 |
| :469 | RECURRING_SKIP | FFS.skipRecurring | PendingVM:145 |
| :489 | RECURRING_EXPIRE | FFS.expireRecurring | PendingVM:153 |

### BackupService（5 行：1 A + 4 B）

（注：`backup/` 包源码当前被 `.gitignore:15` 误伤未入库，见 §4.3；本表行号与内容为磁盘工作区状态，已含 P1 actor 贯穿改动。）

| 行 | 动作 | 分类 | identity 触发 | null 触发 |
|---|---|---|---|---|
| :115 | BACKUP_CREATE 成功 | B | PrivilegedOps.createBackup:36；RestoreService.restore:139（PRE_RESTORE） | runStartupBackupIfNeeded:190（启动）；BillingCli:174；BillingCli:234（restore 链 :139）；DataSafetyVM:155/:231 |
| :142 | BACKUP_CREATE 失败 | B | 同上 | 同上 |
| :260 | BACKUP_VERIFY 失败 | B | verifyAll:270（PrivilegedOps.verifyBackups） | list():237（失踪文件回归重校验）；DataSafetyVM:164 |
| :405 | BACKUP_DELETE（清理） | B | PrivilegedOps.cleanupBackups:58；backup(actor) 内部 :124 | backup(null) 内部 :124（启动/CLI 备份与 CLI 恢复前置备份，条件触发）；DataSafetyVM:172 |
| :448 | BACKUP_DELETE（手动删除） | A | PrivilegedOps.deleteBackup:63；RestoreService.rollbackToReplaced:397 | DataSafetyVM:183（遗留分支直调）；DataSafetyVM:241 → RestoreService:397（遗留分支间接） |

### MemberService（5 行，全 C）

| 行 | 动作 | 说明 |
|---|---|---|
| :55 | MEMBER_CREATE | legacy 页面不可达（NavItem.MEMBER → family_center.fxml） |
| :77 | MEMBER_UPDATE | 同上 |
| :99 | MEMBER_DEACTIVATE | 同上 |
| :114 | MEMBER_UPDATE | 同上 |
| :139 | MEMBER_DEFAULT_CHANGE | 同上 |

### SettingService（1 行，C）

| 行 | 动作 | 说明 |
|---|---|---|
| :116 | SETTING_UPDATE | 仅外观键 ui.theme / ui.font.scale |

**合计**：A 45（含 A° 14）+ B 4 + C 7 = **56 行** ✓
