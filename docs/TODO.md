# Billing TODO

> 最后更新：2026-09-23 ｜ 状态见 [PROJECT_STATUS.md](PROJECT_STATUS.md)

---

## 0. 用户决策记录（2026-09-23 已全部确认并冻结）

1. [x] **6 项关键决策已确认**（详见 [V1_FROZEN_SPEC.md](V1_FROZEN_SPEC.md)、DESIGN.md §19）：
   - [x] 转账采用"一行记录"模型（`account_id` 转出 / `target_account_id` 转入）—— **必须采用**
   - [x] 金额在数据库中存整数「分」（`INTEGER`，字段名 `*_minor`）—— **必须采用**
   - [x] 打包形态采用便携目录 `app-image`（免 WiX）
   - [x] 数据目录默认 `<程序目录>/data`，不可写回退 `%LOCALAPPDATA%\Billing\data`，**必须界面显式提示**
   - [x] v1 明确不做标签 / 附件（保留纯增量迁移扩展位）
   - [x] v1 只做中文界面 + 单一币种（人民币）
2. [x] 新增：**元↔分转换只允许在 `Money` 与 `RowMappers` 两处**（架构测试 T-Arch-09 强制）
3. [x] 新增：**变更控制流程**——不得为了"代码更漂亮"擅自改动已验证的数据模型，default 不允许
4. [ ] （可选）调整默认分类清单——当前保持设计稿；如需调整属"允许的改动"，改文档 + 种子脚本 + 断言测试即可
5. [x] 打包形态确定为便携目录，**不需要**安装向导（若日后需要，阶段 17 再引入 WiX）

---

## 1. 阶段 2：项目骨架 ✅ 已完成（2026-09-23）

- [x] `pom.xml`：Java 21、JavaFX 21.0.12、sqlite-jdbc 3.53.4.0、Jackson 2.17.2、POI 5.2.5、Logback 1.5.8、JUnit 5.12.2；插件 compiler/surefire/jar/dependency/javafx
- [x] 依赖版本固定并记录到 DESIGN.md §2.3
- [x] 目录结构按 DESIGN.md §14 建齐（含 `tools/`、`docs/`）
- [x] `Launcher` + `BillingApplication`（main 与 JavaFX 分离）
- [x] `AppPaths`（三级数据目录解析 + 真实写探测 + 云同步/网络盘检测）
- [x] `AppConfig`（`config/app.properties` 读取与模板自动生成）
- [x] `SingleInstanceLock`（`data/.billing.lock`）—— 实测第二个实例被拦截
- [x] Logback 配置：`application.log` / `error.log` / `audit.log` 三类滚动，UTF-8
- [x] 主窗口 Shell（左侧 12 项导航 + 顶栏 + 状态栏 + Toast 浮层 + 浅/深主题样式）
- [x] `mvn -q clean verify` 通过（28 项测试）；窗口可打开并干净退出；日志落盘
- [x] 阶段门 8 项检查全部执行并记录（见 CHANGELOG v0.2.0）

## 2. 阶段 3：数据库层 ✅ 已完成（2026-09-23）

- [x] `ConnectionManager`：PRAGMA 全量设置 + **读回校验**（WAL / synchronous=FULL / foreign_keys / busy_timeout / temp_store / cache_size）
- [x] `TxManager`：`runInTransaction` + ThreadLocal 嵌套复用 + 统一回滚
- [x] `Migrator`：版本检测、降级拒绝、迁移前备份、一个版本一个事务、脚本指纹钉住、关键字白名单
- [x] `V1__init.sql`（118 条语句：13 表 / 29 索引 / 8 触发器 / 2 视图 / 66 条分类种子）
- [x] `FirstRunInitializer`：默认账户「现金」、默认成员「我」、15 项默认设置
- [x] `IntegrityChecker`：quick_check / integrity_check / foreign_key_check / 7 项业务检查 / 余额一致性 / 结构指纹
- [x] `DbSnapshot`：`VACUUM INTO ?` + 独立校验（阶段 13 的 BackupManager 复用）
- [x] `cli/BillingCli`：initdb / check / check --full / stats / backup
- [x] **JUnit 复刻设计阶段 30 项验证用例**（技术债 TD-01 已结清）
- [x] 种子数据专项断言：两个「余额调整」都带 `exclude_from_stats=1`（BR-212 回归）
- [x] 数据库接入启动流程 + G-36 阻断式提示
- [x] 阶段门 8 项检查（91 项测试全绿；建库/体检/统计/备份端到端实测）

## 3. 阶段 4：领域模型 ✅ 已完成（2026-09-23）

- [x] `Money`：内部整数分 + BigDecimal 互转；元↔分转换的**唯一入口**；T-Money-01~08 共 31 项测试
- [x] 枚举：`TxnType` / `TxnStatus` / `TxnSource` / `AccountType` / `CategoryType` / `ActiveStatus`
- [x] 实体：`Txn`、`Account`、`Category`、`Member`（含变更副本与派生查询）
- [x] `BalanceEffect` + `LedgerEffects`：`effects`（新建）/ `reversed`（作废）/ `difference`（修改差值）/
      `merge` / `total`，共 17 项测试
- [x] `TxnQuery`（排序白名单枚举 + 左闭右开时间范围）+ `PageResult`
- [x] `T-Eff-06`：Java 效应累加与数据库视图重算**逐账户一致**（混合支出/收入/转账/余额调整/作废）
- [x] 架构约束测试新增 4 条：T-Arch-01（金额禁浮点）、T-Arch-03（SQL 分层）、
      T-Arch-09（元↔分单一入口）、T-Arch-11（domain 无依赖）
- [x] 阶段门 8 项检查（144 项测试全绿；CLI stats / check --full 复验通过）
- [x] 顺手修正：`Launcher` / `BillingCli` 内联 SQL 收敛到 `db/DbStatistics`（分层违规）

## 4. 阶段 5：Repository 数据访问层 ✅ 已完成（2026-09-23）

- [x] `JdbcSupport`：可空列/时间文本/LIKE 转义（只处理值，不接触 SQL 文本）
- [x] `RowMappers`：行 ↔ 领域对象（元↔分转换的第二个允许位置）
- [x] `TxnView`：列表读模型（内嵌 Txn + 显示名，提供账户/分类路径与统计口径判断）
- [x] `AccountRepository`：CRUD + `applyBalanceDelta`（余额唯一写入口）+ `overwriteBalance`（仅修复用）
- [x] `CategoryRepository`：两级树 / 可选性（排除停用与隐藏）/ 系统分类 / 名称+父级查找（无 delete）
- [x] `MemberRepository`：CRUD + 原子切换默认成员
- [x] `TxnRepository`：插入/更新/作废/撤销作废/整批作废/详情/分页/计数/按类型汇总/重复候选/引用统计/导出
- [x] 测试 63 项：T-Repo-01~09 全部覆盖（往返一致、分页边界、LIKE 转义、时间左闭右开、
      六种排序一致性、分类含子类、参数个数固定、引用统计）
- [x] 阶段门 8 项检查（207 项测试全绿；启动链路与 CLI 复验通过）

## 5. 阶段 6：Service 业务层 ✅ 已完成（2026-09-23）

- [x] `ErrorCodes` 错误编号分配器（序号持久化"尽力而为"，绝不成为失败路径的新依赖）
- [x] `infra/Json`（审计快照，超长转合法摘要）、`ValidationException`、`BusinessException`
- [x] `service/validation`：`ValidationResult`（收集全部错误后一次性抛出）+ `Validators`
- [x] `AuditService` + `AuditLogRepository`：成功同事务 / 失败独立事务两条契约
- [x] `SettingService` + `SettingRepository`：类型化读写、坏数据回退、写入留痕
- [x] `SafetySnapshotService`：预快照，失败即中止主操作
- [x] `AccountService`：校验/停用保护/删除保护/余额构成六项分解/以流水重算修复
- [x] `CategoryService`：停用联动子分类、父停用时子不可单独恢复、系统分类保护、名称与路径解析
- [x] `MemberService`：默认成员唯一性与切换规则
- [x] `app/AppServices`：唯一装配点，测试复用同一套装配
- [x] 阶段门 8 项检查（256 项测试全绿；启动链路含服务装配复验通过）

## 6. 阶段 7：核心记账 ✅ 已完成（2026-09-23）

- [x] `TransactionService`：支出 / 收入 / 转账统一走 `LedgerEffects.effects` 推导余额
- [x] `update(txnId, command)`：差值算法（改金额/换账户/改类型/转账方向互换一次覆盖）
- [x] `voidTxn(txnId, reason)` / `unvoid(txnId)`：反向效应 + 审计
- [x] `adjustBalance(accountId, actual, remark)`：差额在事务内计算（天然防重复执行），
      以系统分类账单承载，不计入收支统计
- [x] 防重复：`submitToken` 幂等（重复提交返回「已保存」而非报错）
- [x] 重复账单检测（G-09）、异常金额（G-11）、异常日期（G-12）、余额转负（G-17）—— 提示而不阻断
- [x] 查询与合计：分页、**统计口径合计**与**列表页脚合计**分开、账单修改轨迹
- [x] 测试 28 项：T-Txn-01~15（含**用真实数据库 CHECK 失败注入**验证转账原子性）
- [x] 阶段门 8 项检查（284 项测试全绿）

## 7. 阶段 8：账户 / 分类 / 家庭成员 UI ✅ 已完成（2026-09-23）

- [x] 控件库：`MoneyInput`/`MoneyField`（清洗、两位小数、超限提示）、`EmptyState`、加载遮罩
- [x] 5 个界面视图模型（账户列表、账户详情、分类、成员、余额调整）——界面逻辑可测
- [x] P-08 账户页（列表 + 总资产 + 停用/启用/删除保护 + 右侧 P-09 详情：余额构成六项与流水）
- [x] P-10 余额调整对话框（系统余额 → 实际余额 → 差额预览 → 生成调整账单）
- [x] P-11 分类管理（两级树展平、停用/恢复、系统分类锁标记、影响面提示、**无删除按钮**）
- [x] P-12 家庭成员管理（默认成员不可停用、账单数、默认切换）
- [x] 统一错误出口（错误编号 + 日志 + 四段式文案 + 复制/查看日志）
- [x] 页面加载与生命周期（`PageLoader` + `PageController`，切换时自动刷新）
- [x] 界面加载冒烟测试（真实工具箱加载三个 FXML，构建期就能发现 FXML 错误）
- [x] 阶段门 8 项检查（315 项测试全绿）

## 7b. 阶段 9：账单 UI ✅ 已完成（2026-09-23）

- [x] 记一笔（P-03）：三类型切换（支出/收入/转账）+ 快速模式与展开模式（「更多」折叠成员/时间/备注）；
      接入 `SaveOutcome` 的"需要确认"流程（疑似重复/异常金额/异常日期/余额转负）
- [x] `submitToken` 在界面上的生成与复用（表单打开时生成一次、确认重试时沿用，G-07/G-08）
- [x] 账单列表（P-04）：关键词/日期/类型/状态/账户/分类/成员筛选、排序白名单下拉、
      分页、批量选择、页脚合计（列表口径）与统计口径合计的区分展示
- [x] 账单详情（P-05）：全字段 + 修改/作废轨迹时间线（读审计）
- [x] 账单编辑（P-06）：复用 P-03 表单，`TxnEditViewModel.loadForEdit`
- [x] 作废与撤销作废（原因必填 + 常用候选 + 原因写入审计）
- [x] 批量操作（P-07）：影响面逐笔统计 + 事前快照 + 单事务 + 逐笔审计
- [x] `TxnEditViewModel` / `TxnListViewModel` 两个视图模型（界面逻辑可测，18 项测试）
- [x] 阶段门 8 项检查（333 项测试全绿）

## 7c. 阶段 10：预算与固定账单 ✅ 已完成（2026-09-24）

- [x] `BudgetService`：总预算与分类预算（`period_type` 月度/年度 + `category_id` 可空，BR-701）；
      同一周期同一分类**覆盖为更新**而不是报唯一索引错误（T-Bud-01）
- [x] 已用额实时汇总：`EXPENSE` + `NORMAL` + `exclude_from_stats=0` + 分类含子分类（BR-703/704/706）；
      **周期按 `txn_time` 归属**（BR-709）；查询与 `sumStatsByType` 同用 `v_txn_detail` 视图，口径不会分叉
- [x] 阈值分级 80 / 100 / 120（整数万分比判定，边界精确）+ 可逐条预算覆盖；剩余额为负时输出「已超支 ¥X」（BR-707）
- [x] 未设置预算时显示"未设置预算"而不是 0%（BR-710）
- [x] 「复制上期预算」按钮（用户主动触发，已存在的不覆盖，BR-708）
- [x] `RecurringService`：规则 CRUD（天/周/月/年 + 间隔 1–99，BR-801）+ 暂停/恢复/结束（BR-809/813）
- [x] **到期日锚点算法**（BR-807/808）：永远从 `start_date` 推算，`RecurringScheduleTest` 9 项用例钉死
      1/31 → 2/28 → 3/31、2/29 → 2/28 → 2/29
- [x] 草稿生成：只生成 PENDING 草稿、**绝不自动入账**（BR-802）+ `UNIQUE(rule_id, due_date)` 幂等（BR-803）
- [x] 单规则单轮最多 12 条草稿，超出提示"还有 N 期未生成"（BR-810）
- [x] 确认入账：事务内插入 `txn(source=RECURRING)` + 余额效应 + `CONFIRMED` + `confirmed_txn_id`（BR-804）；
      支持"改金额/改时间后入账"（BR-805）；确定性令牌 `RECURRING:<id>` 作为第三层防重
- [x] 跳过本次：`SKIPPED` + 原因必填（BR-806）；**清理过期草稿**为用户主动操作（`EXPIRED`）
- [x] 删除保护：产生过草稿的规则不能删除，只能结束（BR-814，见 CHANGELOG BUG-024）
- [x] 页面：P-13 预算总览（三色进度条）、P-14 预算编辑、P-15 固定账单列表、
      P-16 固定账单编辑（前 12 期预览）、P-17 待确认账单（同一菜单项下两个页签）
- [x] 状态栏「待确认账单 N 笔（点击处理）」+ 进入页面自动检查到期
- [x] 测试：`RecurringScheduleTest` 9 + `BudgetServiceTest` 10 + `RecurringServiceTest` 15 +
      `BudgetAndRecurringUiTest` 12 + 页面渲染 2
- [x] 阶段门 8 项检查（381 项测试全绿；CLI `check --full` 结构指纹一致）

## 7d. 阶段 11：统计与 Dashboard ✅ 已完成（2026-09-24）

- [x] `StatsScope` 单一口径定义 + **架构测试 T-Arch-10**（每条聚合 SQL 必须带明确口径；
      口径不得出现在界面层与业务层）
- [x] `StatsQueries`：收支合计、分类归并（一级分类含子分类）、日/月趋势、账户资金变化（5 条分组查询）、
      成员收支；全部从 `v_txn_detail` 读取，SQL 为完整字面量
- [x] `DateRange` / `PeriodTotals` / `TrendPoint` / `CategoryStat` / `AccountStat` / `MemberStat`
- [x] `ReportService`：月度、分类（含子分类下钻）、日/月趋势、年度 12 个月、账户、成员
- [x] `DashboardService`：6 指标卡（收入/支出/结余/总资产/待确认账单/预算提醒）+ 4 图表 + 最近 10 笔
- [x] **专项断言**：转账与「余额调整」不计入收支（T-Stats-01）；**总览、报表、预算三处对"本月支出"
      给出同一个数字**（T-Stats-02）
- [x] 趋势图**补齐每一天/每个月**（缺失的点会让折线把两天连成直线，看起来像"那天没花钱"）
- [x] 账户报表「期初 + 净变化 = 期末」逐账户成立；转账不影响总资产
- [x] 占比一律用万分比整数计算（`Money.shareBasisPoints` / `sharePercent`）
- [x] 页面 P-02 总览（6 卡 + 4 图 + 最近账单，待确认与预算卡片可点击直达）、
      P-18 财务分析（月度 / 分类 / 趋势 / 年度 / 账户 五个页签）
- [x] 顶栏「本月心跳」接入真实数字，切换页面自动刷新
- [x] 测试：`StatsReportTest` 13 + `DashboardAndReportUiTest` 6 + `T-Arch-10`
- [x] 阶段门 8 项检查（401 项测试全绿；CLI 结构指纹一致；启动进入总览页渲染成功）

## 7e. 阶段 12：导入导出 ✅ 已完成（2026-09-24）

- [x] `CsvParser`：编码探测（UTF-8 BOM / 严格 UTF-8 / GBK）+ 分隔符探测（按跨行一致性打分）+
      引号内的分隔符与换行 + `""` 转义
- [x] `ExcelParser`：.xlsx 与 .xls 同一套代码；**公式只取缓存值不执行**（BR-915）；
      合并单元格按左上角展开；日期统一成 `yyyy-MM-dd`
- [x] `TableHeaders`：自动识别表头行（银行导出的前导说明行不会把列名带偏）
- [x] `RowValues`：日期 7 种写法 + 自定义格式；金额复用 `Money.parse`；方向列识别借/贷、收/支
- [x] 导入向导（P-19，5 步）：选文件 → 映射列（**按列名自动猜一次**）→ 预览 → 确认 → 结果
- [x] 校验与预览（BR-904~907）：有效/警告/错误分类；错误定位到"第 N 行 + 原因 + 原文"；
      文件内重复（BR-909）与库中重复（BR-910）只警告不阻断
- [x] **单事务导入**（BR-903）：预快照失败即中止；任何一行失败整体回滚（T-Imp-05 实测 320 行零写入）
- [x] 批次留痕：失败也留（`FAILED` 记录 + 一条 FAILURE 审计，绝不留成功审计）
- [x] 整批撤销（BR-911/912）：复用批量作废逻辑，作废而非删除，重复撤销被拒
- [x] 导入档案（BR-913）：同名保存是更新，套用时可读回映射
- [x] 导出（BR-916~919）：CSV 带 UTF-8 BOM、xlsx 流式、文件名带时间戳从不覆盖、纯只读
- [x] 报表页「导出本月」（关掉 TD-11 的一半：导出已做，二级下钻仍留到阶段 15）
- [x] 测试：`ImporterParserTest` 9 + `ImportExportServiceTest` 20 + `ImportExportUiTest` 10 + 向导冒烟 1
- [x] 阶段门 8 项检查（441 项测试全绿；CLI 结构指纹一致；POI 的 log4j 噪音归入 logback）

## 7f. 阶段 13：备份与恢复 ✅ 已完成（2026-09-24）

- [x] `BackupService`：命名规范、六种类型、`backup_record` 登记、SHA-256 与行数、
      生成失败也登记（FAILED 留痕）
- [x] 保留策略（G-34 六条件）：类型可清理 / 不在最近 N 份内 / 文件名合规 /
      canonical 父目录就是备份目录 / 不是当前数据库文件 / 不是最近成功备份；**手工与升级前备份永不清理**
- [x] 孤儿文件：只展示不自动删，用户可"纳入管理"（先校验）
- [x] 备份校验（G-35）：生成后立即用独立连接打开 + quick_check + 读 schema + 统计行数；
      失败则删除文件并登记为损坏
- [x] 恢复流程（§4.3 十步 + G-33 三重保护）：强确认（手输「恢复」）→ PRE_RESTORE 快照 →
      关闭连接 → 旧库改名保留 → 复制备份 → 只读校验 → **余额一致性核对** → 写恢复记录 →
      失败**自动回滚到操作前**
- [x] 残留检测与"回滚到上一次恢复之前"（E-32）；`.replaced_` 文件不会被清理逻辑扫到
- [x] 启动自检：自动备份（按距上次备份时长判断，同日多次启动只一份）、时间回拨告警（G-14）、
      恢复残留提示；三者都不影响启动
- [x] 页面 P-20 数据安全（备份清单/立即备份/体检/清理/删除/恢复/回滚/孤儿纳入管理/打开目录）
- [x] CLI：`backups`（列出并标注可用性）、`restore <文件>`（与界面同一套流程）
- [x] 测试：T-Bak-01~06、T-Rst-01~04（含清理六条件、恢复失败回滚、确认词、残留回滚）
- [x] 阶段门 8 项检查（457 项测试全绿；启动日志确认自动备份生效；CLI 实测备份与列出）

## 7g. 阶段 14：防呆与异常收敛（下一步）

- [ ] **逐条过 G-01 ~ G-48**（SAFETY_RULES §2）：确认为"已有测试守着"或"补测试"或"人工验证记录"
- [ ] **逐条过 E-01 ~ E-32**（§3）：特别是错误对话框不出现类名/SQL/堆栈（T-Arch 之外的文案检查）
- [ ] 汇总一张对照表（编号 → 落地位置 → 验证方式），放进文档而不是只留在对话里
- [ ] 补上遗漏的防呆：目前已知的有 —— 金额粘贴非数字、超长输入、未来日期、同一秒的重复操作
- [ ] 统一错误出口复查：所有 `UiErrors.show` 的调用点都带最新数据、界面零堆栈
- [ ] 阶段门 8 项检查

## 8. 阶段 14 ~ 15（路线图）

| 阶段 | 主要内容 | 关键验收 |
| --- | --- | --- |
| 14 防呆与异常收敛 | 逐条落实 G-01~G-48、E-01~E-32 | 每条有测试或人工记录；界面零堆栈 |
| 15 UI 优化 | 主题、快捷键、缩放、无障碍 | 键盘全流程记账；150% 缩放不破版 |

## 9. 阶段 16 ~ 17（测试强化与打包）

- [ ] 一致性模糊测试 T-Fuzz-01/02
- [ ] 崩溃测试 T-Crash-01~06（fork JVM 强杀）
- [ ] 架构约束测试 T-Arch-01~08
- [ ] 性能测试 T-Perf-01~07（10 万笔）
- [ ] `jpackage` 打包脚本（绝对路径探测 `%JAVA_HOME%\bin\jpackage`）
- [ ] 便携目录产出：`Billing.exe` + `app/` + `runtime/` + `data/` + `backup/` + `export/` + `logs/` + `config/`
- [ ] 发布验收：干净账户免 JDK 运行、断网可用、升级/降级/换机演练

---

## 10. 已知问题 / 技术债

| 编号 | 内容 | 处理计划 |
| --- | --- | --- |
| ~~TD-01~~ | ~~设计阶段 DDL 验证用的是 Python sqlite3，非 sqlite-jdbc~~ | ✅ 阶段 3 已结清：30 项用例全部在 JUnit + sqlite-jdbc 中复刻并通过 |
| TD-02 | `import_profile.source_format` 与真实文件格式的在导入时校验细节未定 | 阶段 12 明确（含 .xls 的支持边界） |
| TD-03 | 报表具体图表类型与配色未细化 | 阶段 11 + 阶段 15 处理 |
| TD-04 | 未定义"数据清理"功能的具体范围（日志与审计的清理阈值） | 阶段 13 明确；默认保留全部，仅提供手动清理入口 |
| TD-05 | 多显示器/高 DPI 的实测数据未采集 | 阶段 15 在 125%/150% 缩放下实测并记录 |
| TD-06 | 新增迁移脚本必须遵守"触发器体以顶格 `END;` 结束"的书写约定，否则触发器会被腰斩 | 已写入 `SqlScriptSplitter` 类注释与 DATABASE_DESIGN §6.1；新增 V2 时补一条脚本格式测试 |
| TD-07 | 阶段 13 的 BackupManager 需在 `DbSnapshot` 之上实现命名规范、保留策略、`backup_record` 登记与恢复流程 | 阶段 13 |
| TD-08 | 账单列表的关键词搜索需按回车/点「查询」触发（其余筛选立即生效），用户可能困惑 | 阶段 15 界面走查确认；必要时给搜索框加提示文案 |
| TD-09 | 固定账单的待确认列表没有独立导航项（导航固定 12 项），在「固定账单」页的第二个页签里 | 阶段 15 走查"用户能否找到待处理账单"；状态栏入口已提供 |
| TD-12 | 导入存在错误行时不允许导入（BR-907 原文）；"只导入有效行、跳过错误行"未实现 | 阶段 14/15 评估是否补一个需显式确认的半自动入口 |
| TD-13 | 导入向导的控件连线只有"能构造出来"这一条冒烟测试 | 人工走查五步向导（WALKTHROUGH §2.6） |
| TD-14 | 「更改数据目录」界面未做（当前需手工改 `config/app.properties`） | 待定：涉及"移动数据库文件"这一危险动作，需要设计成"先备份 → 关闭 → 移动 → 重开"的流程；现可手工改配置 |
| TD-15 | Dashboard 指标卡与验收标准原文不同（用"待确认账单/预算提醒"替换了"今日支出/预算使用率"） | 待用户确认取舍（ACCEPTANCE_CRITERIA §8.2） |
| TD-11 | 分类报表的二级下钻接口已实现（`expenseChildrenTotals`）但界面交互未做 | 阶段 15；导出已在阶段 12 完成 |
| ~~TD-10~~ | ~~`TEST_PLAN` 的 T-Rec-14 与冻结 DDL 冲突（RESTRICT 外键下"删规则留草稿"不可能成立）~~ | ✅ 阶段 10 已结清：改为"产生过草稿只能结束、没草稿才能删除"，并同步修正测试计划 |
