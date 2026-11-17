# V4.8 统一产品架构验收（统一入口 / 身份 / 会话 / 服务 / 数据库生命周期）

- 日期：2026-11-17；基线 HEAD：V4.7 提交 `157fe80`（本轮提交后以 `git log -1` 为准）
- 结论：**统一架构已在正式应用（既有 Shell）与隔离集成候选（UnifiedProductShell）两端成立；
  一个主 Stage、一套身份/会话/授权、一个数据库生命周期、一个业务事实源；正式载荷零改动**
- 状态维持：`FORMAL_USER_DATA_ACCESS=DISABLED` / `PRODUCTION_FINANCIAL_WRITES=PROHIBITED` /
  `REAL_MDB_MIGRATION=OUT_OF_SCOPE` / `FINAL_RELEASE=PENDING_USER_APPROVAL` /
  `B1=PENDING_USER_DECISION` / `GATE0=NOT_APPROVED` / Q9 未决

## 1. 启动链审计（P0 八个问题，以实际代码为准）

| 问题 | 正式应用（`src/main`，未改动） | 隔离集成候选（dev） |
|---|---|---|
| 谁管理主 Stage | `BillingApplication.start(Stage)`（单 Stage，`/fxml/shell.fxml`） | `UnifiedIsolatedApp.start(Stage)`（单 Stage） |
| 谁管理会话 | `AppServices.authenticationService()` + `securitySession()`（`AccessContext`；登录失败锁定/二次验证/撤销） | 同一正式服务（隔离 SQLite 上认证） |
| 谁管理数据源 | `AppPaths.resolve → Database.open → AppContext.install`（`context.database()` 唯一连接生命周期） | `IsolatedLedgerBootstrap.open(home)`：显式目录（temp/build），**绝不打开默认真实账本目录**；同一 AppContext/Database |
| 谁解析权限 | `SecuritySession` + `TradeAuthorizationService`（模块×操作）+ `InventoryAccessService`（动作×仓库）+ 数据查询层不变量 | 同一正式服务；适配器/决策中心在服务边界重复校验（非仅 UI 隐藏） |
| 谁负责页面切换 | `ShellController` + `PageLoader`（导航枚举 `NavItem`，含 `TRADE → trade_workbench.fxml`） | `UnifiedProductShell.navigate()`（懒加载 + 正式 `PageController.onShow()` 刷新） |
| 谁负责后台任务 | 正式页面既有后台任务模式（`Task` + FX 线程更新；V3.1 DataSafetyViewModel 修复延续） | 决策中心 `Task` + 守护线程；结果仅经 `Platform` 线程落地 |
| 谁负责数据库关闭 | `BillingApplication.stop()` | `UnifiedIsolatedApp.stop()` → `Database.close()` |
| 谁负责异常退出恢复 | `StartupMessages`/`StartupState`（启动失败可见）；页面失败经统一错误路径 | 壳状态栏统一错误横幅（不暴露堆栈/SQL）；页面加载失败可见 |

**关键事实**：正式产品**已存在统一外壳**（`BillingApplication → shell.fxml → ShellController → NavItem`，
商贸 `TRADE` 已是其中一员）。因此本轮的"统一入口"不是重建，而是：
1. 隔离候选 `UnifiedProductShell` 以同一套正式服务/会话/数据库生命周期承载正式 FXML 页面；
2. 把 dev-only 的 25 数据集浏览器与智能库存中心作为候选专属导航接入（不进入正式载荷）；
3. 正式载荷（`src/main`、正式 FXML、正式发行路径）零改动。

## 2. 隔离候选统一壳（`UnifiedProductShell`，billing-formal-isolated）

- 顶部应用栏：产品标识、账套标签（隔离）、当前用户（成员姓名）、角色、COST/EXPORT 状态徽标、主题切换、退出。
- 左侧导航：首页 / 商贸经营 / 财务分析 / 数据集（25）/ 智能库存中心 / 数据安全 / 家庭中心。
- 内容区：懒加载 + `PageController.onShow()` 刷新；页面缓存复用（保留筛选状态，数据新鲜度由 onShow 负责）。
- 首页驾驶舱（`HomeSummary`，正式服务只读汇总）：采购/销售待办、库存行、库存金额（COST）、
  应收/应付未结、账户净额、智能库存补货/异常计数与参数版本；家庭收支区嵌入正式 `dashboard.fxml`。
  无权限模块显示 "—"（不虚构、不显示旧数字）。
- 数据安全页直接嵌入正式 `security.fxml`（备份/恢复/检查）；未另造第二套备份机制。
- 异常：导航失败 → 状态栏"页面加载失败：<原因>"；不渲染原始 SQL/堆栈。

## 3. 统一原则核对（10 项）

| 原则 | 状态 | 证据 |
|---|---|---|
| 身份来源唯一 | ✓ | AppServices 认证；候选与正式同一服务（`shell-user` 显示成员姓名） |
| 会话来源唯一 | ✓ | `securitySession()`；商贸操作员绑定同一身份（bootstrap 幂等复用） |
| 授权来源唯一 | ✓ | TradeAuthorizationService/InventoryAccessService；撤权即时生效（H 场景 + shell 测试） |
| 业务服务唯一 | ✓ | 订单/库存/资金/凭证/成本全部经正式 Service；无第二套状态机 |
| 交易事实唯一 | ✓ | 跨模块一致性测试：正式写入 → 数据集/首页/决策中心同源可见 |
| 数据库生命周期唯一 | ✓ | Database.open/close 单实例；重开同一隔离账本幂等（凭证重初始化/操作员复用/种子跳过） |
| 事务规则 | ✓ | 复用正式服务事务（跨模块写入由服务保证；UI 不做分散写入） |
| 审计日志 | ✓ | 正式审计服务沿用（操作事件写入照旧） |
| 错误处理规范 | ✓ | 状态栏统一提示；拒绝类错误带错误码语义；无 SQL/堆栈外泄 |
| 数据安全边界 | ✓ | 隔离目录显式；候选绝不自动发现真实账本/MDB |

## 4. 单 Stage / 资源释放

- 候选：一个 Stage；模块切换只替换内容区；页面缓存复用（正式 PageLoader 同语义）。
- 资源：数据库由 stop() 关闭；决策中心后台任务为守护线程且完成后不再触碰 UI；页面 onShow 刷新避免陈旧快照。
- 已知残余：正式 `ShellController` 的页面缓存策略沿用（非本轮改动）；候选页面缓存与正式同构。
- 未验证：长时间多轮运行内存曲线（V4.9 项目，见 `V48_FINAL_GAP_REGISTER.md`）。

## 5. 测试证据（本轮实测）

- `UnifiedProductShellStageTest` 3/0/0/0：单 Stage 全模块导航（首页/商贸/财务/数据集/智能库存/数据安全/家庭中心）、
  跨模块一致性 + 关闭重启持久化、运行期撤权即时生效（COST 徽标与首页金额立即隐藏）。
- `UnifiedIsolatedStageTest` 1/0/0/0：统一壳承载正式商贸 FXML + 25 数据集 + 正式写入→刷新。
- `DecisionCenterStageTest` 2/0/0/0：决策中心经壳导航可用；计算/解释/采纳/延后/过期在真实 Stage 完成。
- 全 reactor 数字以 `build/v48-reactor.log` 为准（严禁与历史数字相加）。

## 6. 结论与边界

- 统一架构 **VERIFIED（隔离候选）**：一个入口、一套身份/会话/授权、一个数据库生命周期、一个业务事实源。
- 正式应用载荷未改动；正式数据未接入；Gate 0/B1/Q9 状态不变。
- 候选定位：`ISOLATED_INTEGRATION_CANDIDATE`（见 `V48_ISOLATED_PRODUCT_CANDIDATE.md`），不是发行包。
