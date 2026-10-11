# Billing V2.0 项目现状与升级审计报告

> 审计日期：2026-10-11  
> 审计范围：项目目录、构建配置、主代码、测试代码、数据库脚本、产品/设计/安全文档、JavaFX FXML/CSS、现有界面截图与最近一次真实构建结果。  
> 本轮性质：只读审计。除新增四份规划报告外，未修改业务代码、数据库、既有迁移、配置或打包产物。

## 1. 审计结论

Billing 不是待推倒重写的原型，而是已经完成主要业务闭环的离线桌面财务系统。它最有价值的资产是金额精度、余额推导、统计口径、事务、审计、备份恢复以及大量自动化测试。4B 升级应采用“保留核心、增量扩展、先稳定再协作”的路线。

当前不满足直接进入家庭协作开发的条件，原因有四项：

1. 项目尚未纳入 Git，无法建立用户要求的可回退基线标签。
2. 2026-10-11 实际执行 `mvn -B clean verify`：567 项测试中 561 项通过、6 项失败。
3. 家庭成员目前只是账单归属字段，不是登录身份；数据库、查询、报表和导出均没有授权边界。
4. UI 中没有后台任务机制，备份、恢复、体检、导入和大型报表会阻塞 JavaFX 应用线程。

因此阶段一是硬门槛，不应绕过。

## 2. 当前技术基线

| 项目 | 当前事实 |
| --- | --- |
| 运行形态 | Windows JavaFX 桌面应用，完全离线 |
| Java | Java 21 |
| JavaFX | 21.0.12，Controls + FXML |
| 构建 | Maven；主入口 `com.billing.Launcher` |
| 数据库 | SQLite，sqlite-jdbc 3.53.4.0 |
| JSON | Jackson 2.17.2 + JSR-310 |
| Excel | Apache POI 5.2.5 |
| 日志 | SLF4J 2.0.16 + Logback 1.5.8；POI 的 Log4j API 转发到 SLF4J |
| 测试 | JUnit 5.12.2；性能测试默认排除 |
| 产品版本 | 代码为 `0.1.0`，POM 为 `0.1.0-SNAPSHOT`，文档/变更记录为 V2.0.x，存在漂移 |
| Schema | `AppVersion.SCHEMA_VERSION = 1`；仅有 `V1__init.sql` |
| 打包 | jpackage app-image；现有 `dist/Billing/Billing.exe` |

代码实测规模：177 个 main Java 文件，约 30k 行；66 个测试文件，约 16k 行；13 个 FXML；3 个 CSS 文件。根目录不是 Git 仓库。

## 3. 现有架构

```text
Launcher / BillingApplication
           |
       AppContext
           |
       AppServices              唯一手工装配点
           |
JavaFX Controller/ViewModel
           |
        Service                 业务规则、事务、审计、防呆
           |
       Repository               参数化 SQL、RowMapper
           |
ConnectionManager + TxManager
           |
         SQLite
```

主要模块：

- `app`：路径、配置、版本、启动状态、单实例锁、依赖装配。
- `db`：连接、事务、迁移、脚本拆分、结构指纹、完整性检查、首次初始化。
- `domain`：Money、账单、账户、成员、预算、报表读模型等。
- `repository`：账户、成员、分类、账单、预算、固定账单、审计、备份、导入档案和统计查询。
- `service`：记账、账户、分类、成员、预算、固定账单、Dashboard、报表、导入导出、审计与安全快照。
- `backup`：数据库快照、备份校验与恢复。
- `ui`：13 个页面控制器、12 个主要 ViewModel、通用控件、主题和反馈组件。
- `cli`：检查、统计、备份恢复与演示数据工具。

依赖方向总体正确，并有架构测试保护。当前没有传统 DAO 命名层，Repository 就是数据访问边界，不应再叠加一层空洞 DAO。

## 4. 可复用资产

### 4.1 必须原样保留的财务核心

- `Money` 与数据库整数分方案。
- `LedgerEffects` 对收入、支出、转账、作废和余额调整的唯一余额效应定义。
- `TransactionService` 的幂等令牌、疑似重复提示、异常金额/日期提示和事务边界。
- `StatsScope` 与 `v_txn_detail` 形成的统一统计口径。
- SQLite 约束、外键、触发器和余额权威视图。
- 作废而非删除的历史保留方式。
- 审计成功同事务、失败独立记录的两条契约。

### 4.2 可直接扩展的工程基础

- `AppServices` 是后续加入身份会话、授权服务、智能分析服务的明确装配点。
- Repository 以固定 SQL 为主，适合在查询边界加入 `AccessScope`，而不是在 UI 过滤。
- `Migrator` 已支持按版本追加脚本、脚本 SHA-256、逐版本事务、迁移前备份和高版本拒绝启动。
- `BackupService`/`RestoreService` 已覆盖校验、登记、失败恢复和残留处理。
- ViewModel 已把一部分展示逻辑从 Controller 中分离，可继续复用。
- CSS 已语义 token 化，浅色/深色主题、对比度测试、字号缩放和设计系统测试可继续使用。
- `AppIcon`、`MoneyInput`、`DateInput`、`EmptyState`、Toast、危险确认等可复用组件已有基础。

## 5. 技术债与风险

### P0：进入升级前必须处理

1. **无 Git 基线**：冻结规则只有文档约束，没有可验证的提交历史与回退点。
2. **测试依赖真实日期**：6 项失败主要由固定月份数据与 `now()` 混用、月初跨月造成；测试不能作为稳定基线。
3. **UI 全同步**：没有 `javafx.concurrent.Task` 或执行器；加载遮罩在同步调用前后同一帧切换，实际不能反馈进度。
4. **权限尚不存在**：`member` 没有凭据、角色、会话或隐私授权；`operator` 默认值仍是 `local`。

### P1：阶段一或阶段二处理

- 应用版本、POM、README、PROJECT_STATUS、TODO 和测试数量存在漂移。
- `Formatters.now()` 只是静态时间入口，业务/UI 仍有大量直接 `now()` 调用，不具备可注入时钟。
- 报表聚合主要使用写连接；引入后台线程和局域网服务后需要明确读写连接策略。
- `TransactionService`、`TxnRepository`、`ImportService`、`RecurringService` 已接近维护上限。
- Excel 导入整表加载内存，大文件存在峰值风险。
- 编译有 `SingleInstanceLockTest` 自动关闭资源引用警告。
- 日志出现人民币符号显示为 `?` 和 `释放 {:.1f} MB` 这类格式化问题。

### P2：持续改进

- DemoDataSeeder 位于产品主代码。
- 性能测试默认排除，缺少发版前固定执行记录。
- `AppContext.current` 是全局可变状态，局域网服务不能复制这种会话模型。
- 文档中 29/30 个索引、483/567 项测试、0.1.0/V2.0.x 等口径不一致。

## 6. UI 现状审计

现有 V2 视觉升级不是空白：设计 token、浅深主题、统一圆角/间距、SVG 图标、卡片、方向色、命令面板和设计系统测试均已落地。截图显示整体已经达到清晰可用，但仍更像“信息完整的桌面管理工具”，离“家庭财务驾驶舱”还有差距。

主要问题：

- Dashboard 信息量大但缺乏家庭成员、目标、风险与可行动建议的主叙事。
- 记一笔仍是居中的传统表单，常用动作虽已简化，但身份、数据范围和智能推荐尚无位置。
- 页面纵向内容较长；关键指标与可执行提醒缺少统一优先级。
- FXML 中部分页面按钮较多，固定账单 11 个、数据安全 10 个，操作层级仍偏重。
- 图表可以展示，但下钻链路和跨图表筛选尚不完整。
- 加载遮罩存在但后台执行缺失，大数据时界面会“假死”。
- 高 DPI、150% 缩放、键盘全流程等仍有人工验收项。

设计建议不是重做全部 CSS，而是在现有设计系统上增加“家庭身份条、财务脉搏、行动队列、解释型智能卡片、可下钻图表”五类组件。

## 7. 测试基线

2026-10-11 实际命令：

```powershell
mvn -B clean verify
```

真实结果：

- 编译：177 个主源码文件、66 个测试源码文件，成功。
- 测试：567。
- 失败：6。
- 错误：0。
- 跳过：0。
- 构建：失败。

失败项：

1. `ConsistencyFuzzTest.statsExcludeNonIncomeExpense`
2. `StatsReportTest.accountReportReconciles`
3. `StatsReportTest.dashboardAlertsAggregateBothSources`
4. `TransactionServiceTest.statsScopeExcludesTransfersAndAdjustments`
5. `DashboardAndReportUiTest.pieGroupsSmallCategoriesWithoutLosingMoney`
6. `DashboardAndReportUiTest.reportYearAndAccountTabs`

初步归因：固定 2026-09 数据、当前 2026-10 时间和 `minusDays` 跨月混用。阶段一必须逐项验证，不能把所有失败简单改断言掩盖。

## 8. 升级约束与决策

- 保留 JavaFX 桌面端与 SQLite 主账本。
- 业务规则只能有一份；未来本地 API 调用 Service，不能复制一套 Web 业务逻辑。
- 第一版局域网客户端不保有可写账本，不做离线合并。
- 授权必须在服务和查询层执行，UI 隐藏按钮不是安全措施。
- V1 迁移不可修改；任何结构变化新增 V2/V3 脚本。
- 每个 schema 升级先创建并校验 `PRE_MIGRATION` 备份。
- 智能分析默认只读、可解释、可忽略，不能自行修改交易。
- 阶段二之前不引入网络服务，阶段五之前不开放局域网端口。

## 9. 推荐实施顺序

1. 阶段一：建立可回退基线，修复时间、编码、日志、异步体验与备份迁移验证。
2. 阶段二：建立身份、角色、数据范围和授权查询，迁移到 schema v2。
3. 阶段三：在已稳定权限模型上实施家庭驾驶舱和全站交互升级。
4. 阶段四：用授权后的只读数据实现本地智能分析。
5. 阶段五：把既有 Service 作为唯一业务核心，通过本地 HTTPS 服务开放给受信设备。
6. 阶段六：建立遵守权限的专业报表和多格式导出。

## 10. 审计阶段验收

- 已完成目录、文档、构建、分层、迁移、UI、截图、测试和历史数据风险核查。
- 未修改任何现有业务代码或数据库文件。
- 未建立 Git、未创建标签：这是阶段一动作，需要用户确认后执行。
- 未宣称当前 567 项全绿；真实状态为 561 通过、6 失败。

