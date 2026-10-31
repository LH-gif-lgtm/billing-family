# Billing V2.0 — 项目交接总结（教授接手用）

> **最新补充（2026-10-30，晚于下方独立复核暂停）：** 用户已明确批准 V2 仅家庭模式。无会话写入及排序缺少守卫两项已修复；分类专项 29 项、完整回归 822 项均通过。真实桌面复验与未覆盖事项见 [分类 P0 验收记录](BILLING_V2_PHASE4_CATEGORY_P0_ACCEPTANCE.md)。代码与文档均未提交，标签未移动。下方交接、审查和暂停结论保留为历史，不能直接作为当前发布结论。

> **2026-10-30 独立复核更新：本文件下方为交接时的历史判断，并非当前通过结论。**
> 无会话直接放行不构成合法非家庭模式；另发现 `CategoryService.updateSortOrder()` 完全遗漏权限守卫。
> 当前分类 P0 尚未关闭，15 项已有专项通过不能证明这两条路径安全。
> 根据接管任务书“发现新 P0/P1 停止”规则，已停止后续修复和测试；未提交任何修改。
> 详见 [分类 P0 独立审查记录](BILLING_V2_PHASE4_CATEGORY_P0_REVIEW.md)。
> 特别是下文 §4.4 的“请勿优化掉”及 §11 的“唯一未闭合”结论已被本次复核否定；不得照此验收或发布。

- 编写时间：2026-10-30
- 仓库：`C:\Users\L.L\Desktop\billing`
- 分支：`phase4-local-intelligence`
- HEAD：`acc65e3`（docs）
- 封存标签：`billing-phase4-complete` → `92f4f0d`（**不得移动**）
- 当前状态：**第四阶段 F 综合验收 + 权限专项补验进行中；第五阶段未启动**

---

## 1. 项目是什么

Windows 完全离线家庭财务管理桌面软件，供开发者本人与家人自用。

| 维度 | 内容 |
|---|---|
| 技术栈 | Java 21 + JavaFX 21.0.12 + SQLite（sqlite-jdbc）+ Maven + JUnit 5 |
| 打包 | jpackage 生成自包含发行包（含内置 JRE runtime） |
| 核心原则 | **每台电脑独立安装、独立 SQLite 账本、不联网、不同步、无服务器/云/手机端** |
| 唯一例外 | 同一台电脑内的家庭多成员权限协作（管理员 / 普通成员 / 访客） |
| 数据位置 | 程序目录下 `data/billing.db`（不可写时回退到 `%LOCALAPPDATA%`） |
| Schema | **v2**（20 张表）；不得升级为 v3 |

产品目标不是"记账工具"，而是"离线可信的家庭财务账本"：所有分析在本地算、所有结果按当前身份权限过滤、每个高风险操作都要二次验证。

---

## 2. 阶段进度

| 阶段 | 内容 | 状态 |
|---|---|---|
| 第一阶段 | 基础记账（账单/账户/分类/预算） | 已完成并封存 |
| 第二阶段 | 家庭权限体系（身份/角色/授权/会话） | 已完成并封存 |
| 第三阶段 | UI 视觉与交互体系（设计系统、驾驶舱） | 已完成并封存 |
| 第四阶段 A/B/C | 稳定性、数据迁移、性能与授权边界 | 已完成并封存 |
| **第四阶段 D** | 月度总结引擎 summary-v1 + 健康指标引擎 health-v1 | 已完成 |
| **第四阶段 E** | 依赖安全治理 + 智能财务中心 UI（五标签页）+ 首页洞察 + 视觉精修 | 已完成 |
| **第四阶段 F** | 综合验收（F-1~F-8） | **进行中**（见第 3 节） |
| 第五阶段 | — | **未启动，不得自行进入** |

---

## 3. 第四阶段 F 已完成的工作

### 3.1 智能分析能力（八类引擎，全部 `-v1`）

anomaly-v1（异常检测）、duplicate-v1（重复记账）、recurring-v1（周期支出识别）、category-v1（分类建议）、forecast-v1（月末预测）、budget-v1（预算建议）、summary-v1（月度总结）、health-v1（健康指标）。

统一架构：

- `AuthorizedAnalysisDataSource` + `IntelligenceService` 门面：所有分析结果只能经授权数据源产生；
- `runAuthorized` 流水线：**快照 → 计算 → 身份复查 → 重读比对 → 结果标记 STALE**，保证"计算过程中权限被撤销/数据被改写"时不会输出过期结论；
- `PlanningTarget`（PERSONAL / FAMILY）决定统计口径；
- `MonthFlow.flow()` 统一月度收支口径，`BudgetExecutionCalculator` 是预算执行的唯一实现（summary 与 health 共用）；
- 后台计算走 `FxBackgroundTasks` 单线程串行池，UI 不阻塞。

### 3.2 已修复的两个权限缺陷（已提交）

**PERM-MAN-01**（提交 `5adc5fc`）：访客进入"固定账单"页时刷新无条件触发草稿生成 → 被写权限边界拒绝 → 整页加载中断、概览与列表不一致。
修复分两处，均为视图模型层，**服务层权限边界零改动**：

1. `PendingViewModel.reload()` 按角色分流：写者走"生成 + 读取"，只读身份只走授权读取并如实提示；
2. 桌面复验中发现的同症状第二缺陷：`RecurringViewModel` 的规则页在"规则可见但引用账户不可见"时抛异常炸整页 → 账户名降级为「（无权查看）」占位符；「刷新并检查到期日」按角色分流。

回归：`GuestRecurringAccessTest` 10 项 + 全量 793 项通过。桌面复验截图与报告见 `docs/phase4/BILLING_V2_PHASE4_PERMISSION_MANUAL_ACCEPTANCE.md` 第 10 节。

### 3.3 依赖安全治理

升级并复查到 0 条公告：logback 1.5.34、jackson 2.18.11、log4j-api 2.25.5、commons-compress 1.27.1、commons-lang3 3.18.0、POI 5.4.1。

### 3.4 全局写入权限审计（`PERM-P0-CATEGORY-01`）

见 `docs/phase4/BILLING_V2_PHASE4_WRITE_AUTHORIZATION_AUDIT.md`。摘要：

- 对 21 个 service 全量清点、逐条追踪 UI→Controller→ViewModel→Service 调用链；
- **确认 P0**：`CategoryService` 四个写方法签名里没有身份参数，`CategoryViewModel` 无家庭模式分支，`CategoriesController` 按钮只绑选中态 → 访客可在隔离账本真实停用分类（投资/利息/分红三条 SUCCESS 写入）；
- **连带发现 P1**：`AuditService.success` 硬编码 `operator="local"`，全部审计行无法归因到成员；
- **连带发现潜伏项**：旧"家庭成员"页 `MemberViewModel` 直调零守卫的 `MemberService`，当前导航已改指家庭中心，属不可达死代码；
- 对照组证明授权框架本身正常（`requireWriter`/`requireModify`/`requireAdmin`/`requireRecentVerification` 在 FamilyFinanceService 系工作良好）。

---

## 4. 当前未提交的改动（本轮 P0 修复，**尚未 commit**）

### 4.1 修改（3 个文件，+47/−8 行）

| 文件 | 改动 |
|---|---|
| `src/main/java/com/billing/service/CategoryService.java` | 注入 `SecuritySession` + `AuthenticationService`；新增 `requireCategoryWriter()`；在 `create` / `update` / `deactivate` / `activate` 方法体首行调用 |
| `src/main/java/com/billing/app/AppServices.java` | 装配点补传两个依赖（1 行） |
| `src/main/java/com/billing/ui/category/CategoriesController.java` | 新增 `canWrite` 属性；五个写按钮绑定 `canWrite.not()`；`onShow()` 每次按当前会话刷新角色 |

### 4.2 新增（3 个文件）

| 文件 | 内容 |
|---|---|
| `docs/phase4/BILLING_V2_PHASE4_WRITE_AUTHORIZATION_AUDIT.md` | 全局写入授权审计报告 |
| `src/test/java/com/billing/security/CategoryAuthorizationTest.java` | 12 项服务层角色矩阵测试 |
| `src/test/java/com/billing/ui/CategoryPageRoleGatingTest.java` | 3 项 UI 按钮角色禁用测试 |

### 4.3 本轮实测结果

```
CategoryAuthorizationTest        12 项  全绿
CategoryPageRoleGatingTest        3 项  全绿
Tests run: 15, Failures: 0, Errors: 0, Skipped: 0   BUILD SUCCESS
```

### 4.4 设计的守卫语义（**请勿"优化"掉**）

```java
private void requireCategoryWriter() {
    AccessContext current = securitySession.currentOrNull();
    if (current == null) return;                     // 无会话：系统引导/单机模式，保持原行为
    authentication.requireActiveSession(current);    // 会话被吊销/过期 → 拒绝
    if (!current.role().canWrite()) throw new AccessDeniedException();  // 访客 → 拒绝
}
```

为什么不做无条件强制：

1. 默认 67 个分类由迁移 SQL `V1__init.sql` 直接写入，不经本服务；
2. `Phase4C/D/F` 系列测试夹具在 `authenticate()` 之后**不会自动建立会话**就直接调 `categoryService().create(...)`，无条件强制会打破大量既有测试；
3. 因此采用"会话感知"守卫，既封住家庭模式的越权，又不回归单机/引导路径。

为什么把守卫放在 Service 而不是 `FamilyFinanceService` 门面：分类是家庭级公共配置，不归属任何成员私有资源，塞进按 `resource_access` 判定的门面语义错位；放在 Service 才能保证"绕过 UI 直接调服务同样被拒"。

---

## 5. 质量与测试状态

| 时间点 | 全量测试数 |
|---|---|
| 第四阶段 F 基线 | 783 |
| PERM-MAN-01 修复后 | 791（+8） |
| 再补 2 项后 | 793 |
| **现在（含 15 项新测试，未跑全量）** | **预计 808，必须实测确认** |

**注意**：不得沿用 793 或直接宣称 808，必须由教授实跑 `mvn -B clean verify` 并从 Surefire XML 汇总。

其他质量设施：架构测试（T-Arch 系列，拦截 SQL 拼接与金额换算散落）、设计系统测试（`DesignSystemTest` 校验字号/间距/圆角刻度）、`StylesheetParseTest`、`AllButtonsSmokeTest`。

---

## 6. 代码地图（接手需知）

```
src/main/java/com/billing/
├── app/            AppServices（服务装配总入口）、AppPaths（数据目录解析）、AppContext
├── domain/         领域模型：Money / Category / Budget / RecurringRule / FamilyRole / DataVisibility…
├── db/             Database / Migrator / TxManager / IntegrityChecker
├── repository/     数据访问（*Repository，含 AuthorizedFamilyFinanceRepository 的授权 SQL 边界）
├── security/       AuthenticationService / AccessControlService / SecuritySession / AccessContext
├── service/        业务服务（FamilyFinanceService 是家庭模式统一门面，48 处守卫）
├── intelligence/   八类分析引擎 + IntelligenceService 门面 + runAuthorized 流水线
├── ui/             Controller / viewmodel / FXML 资源（ui/shell 为页面外壳与导航）
└── cli/            DemoDataSeeder 等
src/main/resources/
├── db/migration/   V1__init.sql、V2__family_security.sql（**不得改**）
├── fxml/           各页面布局
└── css/            设计系统样式
src/test/java/com/billing/
├── security/       权限矩阵测试（FamilySecurityTest、FamilyFinanceAuthorizationTest、CategoryAuthorizationTest）
├── recurring/      GuestRecurringAccessTest（PERM-MAN-01 回归）
├── intelligence/   引擎正确性 + 授权 + 性能
└── support/        测试夹具（TempDb、UiSnapshotTool、ProcessLauncher…）
```

权限模型要点：

- 角色：`ADMIN` / `MEMBER` / `GUEST`，`FamilyRole.canWrite()` 判写权限；
- 可见性：`FAMILY` / `PERSONAL_SHARED` / `PRIVATE`；
- 受保护资源：`ACCOUNT` / `TXN` / `BUDGET` / `RECURRING_RULE` / `SAVINGS_GOAL`（`resource_access` 表承载所有者与可见性）；
- 守卫 API：`requireWriter`（可写角色）、`requireModify(actor, type, id)`（资源级）、`requireAdmin`、`requireRecentVerification`（5 分钟二次验证窗口）；
- 原则（第二阶段规范原文）：**"隐藏按钮不是授权依据"**。

---

## 7. 剩余工作（按序执行）

1. **补权限附录**：将已批准的分类口径写入第四阶段权限附录——管理员✓ / 普通成员✓ / 访客✗，并注明"2026-10-30 补充决策，不改写历史阶段报告"。
2. **全量回归**：`mvn -B clean verify`，从 Surefire XML 汇总实际数字与失败项。
3. **真实 JavaFX 定向复验**：用**新的**隔离账本（不要动 P0 现场），三身份验证——
   - 管理员 A：合法建类/改名/停用/恢复成功；
   - 普通成员 B：同上成功；
   - 访客 D：分类树只读可见、所有写按钮禁用、后端直接调用亦被拒；
   - 采集截图 + 分类表与审计记录前后摘要。
4. **残留绕过排查**：确认除 `CategoriesController` 外无其他家庭模式调用点直接触达分类写方法。
5. **整理 P1 清单**（本轮不修）：审计操作者身份 `operator='local'`、`MemberViewModel` 潜伏死代码、`SettingService` 无守卫通道、`PrivilegedOperationsService` 逐方法复读。
6. **展示结果 → 所有者确认后**再执行 Git 提交。建议两笔：
   - `fix(perm): category writes require an active writer session`（3 个源码 + 2 个测试）
   - `docs(phase4): record write authorization audit`（审计报告）
7. **恢复权限专项补验**：从阶段 1 未测项继续（账单作废/编辑提交、固定账单草稿确认、导入页、家庭成员管理页），随后阶段 2-7；使用新隔离账本副本。

---

## 8. 红线（务必遵守）

- **正式发行包 `dist/Billing` 冻结**：不启动、不替换 `app/billing.jar`、不重新打包。当前 jar SHA256 `2045df44a0b842f43ce512061e0133a94f306a7488a69b0bf8cb2688a6b6cfb5`（该版本含 PERM-MAN-01 修复，经营者决策保留）。
- **真实账本与真实凭据**：不读取、不输入、不输出、不修改；`credential.failed_attempts` 保持现状（曾因误打开正式实例增加 1 次失败计数）。
- **P0 现场原样保留**：`C:\Users\L.L\Desktop\billing-acceptance\app\Billing\data\billing.db` 中投资/利息/分红仍为 INACTIVE，**不要"修复"它**，它是证据。
- **封存标签** `billing-phase4-complete`（→ `92f4f0d`）不得移动、删除或重建。
- **Schema 与迁移脚本不得改**；不得把 v2 升级为 v3。
- **不得放宽访客权限**来让测试通过；不得删除旧测试或弱化断言。
- **不得进入第五阶段**；不得顺手重构权限系统或审计日志架构；不得删除旧成员管理页。
- 数据库访问一律参数化，禁止拼接 SQL。

---

## 9. 环境与工具坑

1. **Mimosa 安全 Hook 会拦截 Bash 直接写源码**：`cat > x.java`、heredoc、`javac *.java` 这类带源文件路径的 Bash 命令会被拒绝，必须用 Write/Edit 工具落盘；辅助脚本可写成 `.cmd` 再用 `cmd //c` 调用。
2. **桌面自动化坐标换算**：2560×1440 全屏截图与 JavaFX 窗口逻辑坐标存在 ×1.28 缩放，点击前必须换算；截图若从 y=40 起始拷贝，还需补偿 40px 偏移。此前多次出现"点了没反应"均源于此。
3. **`mvn clean` 会删除 `target/`**：隔离验收环境因此移到仓库外 `C:\Users\L.L\Desktop\billing-acceptance\`（app / evidence / tools 三个子目录，含 29 份证据），不受 clean 影响。
4. **jpackage 发行包**首次以 `-WindowStyle Hidden` 启动会继承 `SW_HIDE` 导致登录窗不可见——已改为 `javaw.exe` 启动修复（提交 `92f4f0d`）。
5. **单实例锁**：同账本不可双开，因此"并发会话即时失效"无法在 UI 层构造，只能用会话表 `revoked_at` 与单元测试证明。

---

## 10. 文档索引

| 文档 | 内容 |
|---|---|
| `docs/phase4/BILLING_V2_PHASE4_WRITE_AUTHORIZATION_AUDIT.md` | **本轮核心**：全局写入权限审计、P0 根因、修复清单 |
| `docs/phase4/BILLING_V2_PHASE4_PERMISSION_MANUAL_ACCEPTANCE.md` | 多角色权限人工验收（第 10 节为 PERM-MAN-01 修复与桌面复验） |
| `docs/phase4/BILLING_V2_PHASE4_FINAL_ACCEPTANCE.md` | 第四阶段 F 最终综合验收总报告 |
| `docs/phase4/BILLING_V2_PHASE4_E_ACCEPTANCE.md` | 智能财务中心 UI 验收 |
| `docs/phase4/BILLING_V2_PHASE4_E_VISUAL_REFINEMENT.md` | 视觉精修验收 |
| `docs/phase4/BILLING_V2_PHASE4_D_ACCEPTANCE.md` | summary-v1 / health-v1 验收 |
| `docs/phase4/BILLING_V2_PHASE4_ALGORITHM_SPEC.md` | 八类引擎算法规格 |
| `docs/phase4/BILLING_V2_PHASE4_ARCHITECTURE_DATA_FLOW.md` | 架构与数据流 |
| `docs/V2_PHASE2_ACCEPTANCE_REPORT.md` | **权限角色矩阵原始依据**（第二节） |
| `docs/BILLING_V2_CONTEXT_RECOVERY_REPORT.md` | 项目上下文恢复报告 |

---

## 11. 一句话交接

**产品功能已完整可用（第四阶段 D/E 完成、F 接近收尾），当前唯一未闭合的是分类管理这个 P0 权限缺口——代码修复与 15 项测试已完成并实测通过，尚缺全量回归、真实界面复验、附录文档与 Git 提交。**
