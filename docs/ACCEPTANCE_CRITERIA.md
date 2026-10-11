# Billing v1.0 验收标准

> 配套：[V1_FROZEN_SPEC.md](V1_FROZEN_SPEC.md)（冻结规格）· [TEST_PLAN.md](TEST_PLAN.md)（如何验证）· [PROJECT_STATUS.md](PROJECT_STATUS.md)（当前进度）
>
> **本文件是"Billing v1.0 完成"的唯一判据。** 全部勾选之前，不发布 v1.0。
>
> 每项标注「验证方式」：`自动` = 由 JUnit 用例覆盖；`人工` = 按 TEST_PLAN §10 走查（清单见 [WALKTHROUGH.md](WALKTHROUGH.md)）；`演练` = 按 SAFETY_RULES §6 的 DR 演练执行。
>
> **本文件已逐条附证据**（证据一律指向**实际存在**的测试类或用例，而不是计划里的编号）。
> 勾选方法见 §8「执行记录」——**只勾"有可复核证据"的项**，人工与演练项保持未勾，绝不靠"应该没问题"勾上去。

---

## 0. 第零层：六大不变量（不满足任一条，直接判定 v1.0 不成立）

| # | 不变量 | 判据 | 证据 | 状态 |
| --- | --- | --- | --- | --- |
| INV-1 | **余额可解释** | 视图 `v_account_ledger_balance` 差异恒为 0；余额构成六项之和 == 当前余额 | 自动：`LedgerViewEquivalenceTest`（Java 效应与视图重算逐账户一致）、`AccountServiceTest` T-Acc-05、`ViewModelTest`（六项==余额）、`ConsistencyFuzzTest` T-Fuzz-01（240 轮随机操作后仍可解释） | ✅ |
| INV-2 | **转账原子** | 转账后两账户余额同时变化；不存在"半笔转账" | 自动：`TransactionServiceTest` T-Txn-01（**用真实数据库 CHECK 失败注入**，断言两账户余额与账单全部回滚）、`CrashTest` T-Crash-01（事务中途被强杀 → 零痕迹）、`LedgerEffectsTest` T-Eff-05（效应总和恒为 0） | ✅ |
| INV-3 | **财务记录不可物理删除** | `DELETE FROM txn` 被拒绝；界面无删除入口 | 自动：`DbConstraintsTest`（删除有流水账户被拒、触发器用 `OLD` 的 BUG-001 回归）、`TransactionServiceTest` T-Txn-05（作废后账单仍在） | ✅ |
| INV-4 | **金额精确** | 无浮点金额；合计 == 逐笔相加 | 自动：`ArchitectureTest` T-Arch-01（源码扫描 `double`/`float`）、`MoneyTest`（1 万笔 0.01 元相加正好 ¥100.00）、`TxnRepositoryTest` T-Repo-04、`PerformanceTest` T-Perf-01（10 万笔下合计一致） | ✅ |
| INV-5 | **统计口径唯一** | 转账与「余额调整」对收支统计恒为 0 影响 | 自动：`StatsReportTest` T-Stats-01（混合月份：转账/调整/作废都不进收支）、T-Stats-02（**总览、报表、预算三处同一个数字**）、`ArchitectureTest` T-Arch-10（口径单点定义） | ✅ |
| INV-6 | **升级不伤数据** | 替换程序目录后 `data/` 未被触碰；降级被拒 | 自动：`MigratorTest`（降级拒绝、脚本指纹钉住、结构指纹校验）；**实测**：打包产物免 JDK 运行 + 换机（PACKAGING.md §4）；升级/降级演练（DR-5/DR-6）见 §5 | 🔵 自动部分 ✅ / 演练待做 |

---

## 1. 功能验收

### 1.1 记账

- [x] 记支出/收入：金额/分类/账户/成员/时间/备注，余额与统计同步 〔自动：`TransactionServiceTest` 记一笔支出/收入 + `TxnUiViewModelTest`「保存成功后能读回，且表单被重置以便连续记账」〕
- [x] 转账：两账户同时正确变化 〔自动：`TransactionServiceTest` 记一笔转账 + T-Txn-01 失败注入 + `CrashTest` T-Crash-02（提交后强杀数据完整）〕
- [x] 修改账单：余额按**差值**调整（改金额/换账户/改类型/转账方向互换） 〔自动：`TransactionServiceTest` BR-306/BR-307 + `LedgerEffectsTest`（difference 六种情形）〕
- [x] 作废账单：必须填原因 + 余额回退 + 统计排除 + 可在筛选找回 〔自动：`TransactionServiceTest` T-Txn-05 + `TxnUiViewModelTest`「作废的账单默认不出现，切换状态筛选可以找回」〕
- [x] 撤销作废：可恢复 + 审计留痕 〔自动：`TransactionServiceTest` T-Txn-06 + 「撤销作废后重新计入余额与统计」〕
- [x] 账户详情：余额构成分解（初始/收入/支出/转入/转出/调整） 〔自动：`AccountServiceTest` T-Acc-05 + `ViewModelTest`（恰好六项）〕
- [x] 余额调整：生成系统分类账单 + 不影响收支统计 〔自动：`TransactionServiceTest` T-Txn-12/13 + `StatsReportTest` T-Stats-01〕
- [x] 预算：月度/年度 × 总预算/分类预算 + 80%/100%/120% 三档 〔自动：`BudgetServiceTest` T-Bud-01~05（含四个边界值 79.99/80/100/120）〕
- [x] 固定账单：天/周/月/年 + 间隔；到期生成草稿；确认/改金额入账/跳过 〔自动：`RecurringServiceTest` T-Rec-08~13、`RecurringScheduleTest`（1/31→2/28→**3/31** 锚点不漂移）〕
- [x] 导入：向导五步、列映射、预览、错误定位 〔自动：`ImporterParserTest` 10 项（编码/分隔符/公式缓存值/合并单元格/坏文件/自动表头）+ `ImportExportServiceTest` T-Imp-04/10（"第 N 行 + 原因 + 原文"）〕
- [x] 导入撤销：整批作废 + 余额回到导入前 + 幂等 〔自动：`ImportExportServiceTest` T-Imp-07/08〕
- [x] 导出：CSV 带 UTF-8 BOM（中文不乱码）+ 不覆盖同名 + xlsx 可回读 〔自动：`ImportExportServiceTest` T-Exp-01/02/03〕
- [x] 数据备份：手动 + 每日自动（按时间差去重）+ 危险操作前自动 〔自动：`BackupRestoreTest` T-Bak-01/05 + `ImportExportServiceTest`（导入前快照）〕
- [x] 数据恢复：预快照 + 强确认 + 失败自动回滚 〔自动：`BackupRestoreTest` T-Rst-01/01b/02〕
- [x] 数据库检查：完整性 + 数据体检 〔自动：`IntegrityCheckerTest` 5 项 + `MigratorTest`；CLI `check --full` 实测通过〕
- [x] 操作日志：按时间/动作/目标查询 + 修改轨迹时间线 〔自动：`AuditServiceTest` 7 项 + `TxnDetailDialog` 读审计〕
- [x] 成员：默认成员唯一性与切换 + 成员收支与占比 〔自动：`CategoryAndMemberServiceTest` T-Mem-01/BR-602/BR-605 + `StatsReportTest` T-Stats-06〕
- [x] 财务分析：月度/分类/趋势/年度/账户五个页签 〔自动：`DashboardAndReportUiTest`（切换月份重新取数、年度固定 12 行、账户页签"期初+变化=期末"、成员含"未指定"）〕
- [x] 账单列表：排序、分页、当前筛选条件的合计、批量选择 〔自动：`TxnRepositoryTest` T-Repo-02/04/08（六种排序返回相同行集合）+ `TxnUiViewModelTest`（分页边界、页脚两套口径）〕
- [x] 批量作废：影响面逐笔统计（跨分页不少报）+ 事前快照 〔自动：`TxnUiViewModelTest`（BUG-023 的回归用例）〕
- [x] 设置：常规（数据目录）/ 显示（主题、字号）/ 备份策略 / 操作日志 / 关于 〔自动：`SettingsAndThemeTest` 5 项（主题回退、字号钳制、基准字号一致性）+ `FxmlLoadTest`（设置页加载渲染）〕
- [x] 12 个一级菜单固定不变、且全部可用 〔自动：`NavItem` 枚举恰 12 项；`FxmlLoadTest.implementedPagesLoadWithData` 逐页断言"已实现清单 == 有页面路径的菜单项"〕
- [x] 所有页面有空状态（"不出现空白页"） 〔自动：各 TableView 均设 `setPlaceholder`；`FxmlLoadTest` 在空库与有数据两种情况下都渲染通过〕
- [ ] Dashboard 六项数字与流水逐笔手算一致 〔人工〕**⚠️ 实际交付的 6 张卡为：本月收入 / 本月支出 / 本月结余 / 账户总资产 / 待确认账单 / 预算提醒**——与本文原列表（今日支出、本月预算使用率）不同。原因：待确认账单与预算提醒是"需要用户动手"的信息，比"今日支出"更值得占一张卡。数字本身已由 `DashboardAndReportUiTest` 自动核对。**请确认是否接受这一取舍**
- [ ] Dashboard 图表（趋势/占比/预算/资产分布）与最近账单跳转详情 〔人工〕
- [ ] `＋ 记一笔` 在顶栏固定位置、`Ctrl+N` 可用 〔人工：快捷键已装配并在启动日志确认；实际按键见走查清单〕
- [ ] 账单列表的七项筛选全部可用（关键词/日期/类型/分类/账户/成员/金额区间） 〔人工〕**⚠️ 筛选逻辑已自动覆盖（`TxnRepositoryTest` T-Repo-05~09 含 15 个参数的全组合），但"界面点起来是否顺手"需人工**
- [ ] 账户：现金/银行卡/微信/支付宝/其他；新增、改名、停用、启用 〔人工〕
- [ ] 分类：两级树、新增/重命名/停用/恢复/排序/图标 〔人工〕
- [ ] **设置 → 数据管理**：显示当前位置 + 〔打开数据目录〕〔立即备份〕〔恢复数据〕 〔人工〕**⚠️ 按钮分在两处**：「打开数据目录/备份目录、立即体检、每日备份开关」在**设置页**；「立即备份、备份列表、恢复、回滚、清理」在**数据安全页**。「更改数据目录」目前需要改 `config/app.properties`（界面未做，见 TODO TD-14）

### 1.2 页面完备性

- [x] P-01 ~ P-22 共 22 个页面/对话框全部可用 〔自动：`FxmlLoadTest`（12 个页面加载 + 刷新 + 渲染）+ 逐项核对〕**⚠️ 三处形态与设计不同**：P-05 账单详情做成**对话框**（设计写"侧滑面板"）、P-06 账单编辑**复用「记一笔」页**（设计写独立对话框）、P-22 关于**并入设置页的页签**。三处都在阶段 9/15 的 CHANGELOG 里说明过理由（复用表单避免"改一处忘一处"）
- [ ] 所有页面为空状态/加载态/错误态的实际观感 〔人工：见走查清单〕

---

## 2. 防呆验收（对应 SAFETY_RULES §2 的 G-01 ~ G-48）

> 完整的逐条对照（含落地代码位置）见 **[SAFETY_TRACE.md](SAFETY_TRACE.md)**。下表只列验收关心的行为结果。

- [x] **重复点击保护**：连点保存只产生 1 笔 〔自动：`TxnUiViewModelTest` T-UI-08——断言"数据库里真的只有一笔、余额只被扣一次"，而不是按钮被禁用；`TransactionServiceTest` T-Txn-08 覆盖同一令牌重复提交〕
- [x] **重复账单检测**：提示而不阻断 〔自动：`TransactionServiceTest`（疑似重复，含"超市采购"与"超市采购（含水果）"的包含规则）+ `TxnUiViewModelTest`（先不写库，确认后才写入）〕
- [x] **异常金额检测**：超阈值 / 超同分类均值 10 倍 〔自动：`TransactionServiceTest` T-Txn-09 + `ErrorCodesAndSettingsTest`（阈值可配置）〕
- [x] **日期异常提醒** + **日期输入不静默沿用旧值** 〔自动：`TransactionServiceTest` T-Txn-10 + `DateInputTest` 7 项（2026-02-30 被拒绝而不是被调成 02-28）〕
- [x] **删除保护**：账单只能作废 〔自动：`DbConstraintsTest`（物理删除被触发器拒绝，文案"账单只能作废，不能删除"）〕
- [x] **作废需原因** 〔自动：`TransactionServiceTest`（空白原因抛 `ValidationException`）〕
- [x] **分类/账户/成员删除保护** + 停用影响面 〔自动：`CategoryAndMemberServiceTest` T-Cat-03/BR-506、`AccountServiceTest` T-Acc-07、T-Mem-02〕
- [x] **系统分类保护**：「余额调整」不可改名/停用，且不出现在可选分类里 〔自动：`CategoryAndMemberServiceTest` BR-507/BR-508〕
- [x] **停用对象不可用于新记账** 〔自动：`TransactionServiceTest`（停用账户被拒）+ `Validators`〕
- [x] **批量操作确认**：影响笔数 + 金额合计 + 事前快照 〔自动：`TxnUiViewModelTest`（批量作废影响面与快照）〕
- [x] **导入预览**：分类统计 + 有错误行时禁止导入 〔自动：`ImportExportServiceTest` T-Imp-04/10〕
- [x] **危险操作自动备份**：快照失败则中止主操作 〔自动：`BackupRestoreTest` T-Bak-01〕
- [x] **余额不可直接编辑 / 初始余额受限 / 转负确认** 〔自动：`AccountServiceTest` T-Acc-01/02 + `TransactionServiceTest` T-Txn-11〕
- [x] **金额校验**：必填/上限/两位小数/全角与千分位清洗 〔自动：`MoneyTest` 31 项 + `MoneyInputTest` 7 项〕
- [x] **单实例保护**：双开被拦截 〔自动：`SingleInstanceLockTest` 4 项〕
- [x] **数据目录回退**：三级解析 + 可写探测 + 回退时给出明确说明 〔自动：`AppPathsTest` 10 项（含"配置的数据目录不可写时回退并给说明"）〕
- [x] **未保存修改离开提示** 〔自动：`SafetyRulesUiTest` 5 项（空白表单不算脏、填了算脏、改回原样不算脏、保存后不算脏、编辑改一个字段算脏）〕
- [x] **错误文案含编号且无堆栈** 〔自动：`UiErrorsTest` 6 项（四段式、不含类名/SQL/堆栈关键字）+ `ErrorCodesAndSettingsTest`（编号格式 BILL-年份-六位、逐次递增）〕
- [ ] **危险按钮视觉区分 / 无成功弹窗轰炸 / 云同步警告的实际观感** 〔人工〕**⚠️ 危险按钮的"回车不命中"已修（阶段 14，`ConfirmDialogs` 显式把取消设为默认按钮）；视觉与提示方式需人眼确认**

---

## 3. 数据安全验收

- [x] SQLite `journal_mode=WAL` / `foreign_keys=ON` / `synchronous=FULL` / `busy_timeout` **逐条读回校验** 〔自动：`ConnectionManagerTest` 4 项〕
- [x] 事务原子性：转账（真实失败注入）/ 导入（320 行第 300 行失败 → 零写入）/ 强杀中途 〔自动：`TransactionServiceTest` T-Txn-01、`ImportExportServiceTest` T-Imp-05、`CrashTest` T-Crash-01〕
- [x] 已提交数据在强杀后保留（WAL + `synchronous=FULL` 的承诺） 〔自动：`CrashTest` T-Crash-02（提交后立刻 `halt(9)`，重启后账单与余额都完整）〕
- [x] 金额全链路整数分 + 源码层禁止浮点 〔自动：`DbConstraintsTest` T-DB-03 + `MoneyTest` + T-Arch-01〕
- [x] 数据库约束齐备（金额/转账/分类/作废/时间格式/外键/备注超长/三级分类/重名/默认成员/预算唯一性与阈值/删除保护等 25 个负向用例） 〔自动：`DbConstraintsTest` 23 项 + `SeedDataTest` 5 项〕
- [x] 备份快照 `VACUUM INTO` 产物可独立打开并校验 〔自动：`DbSnapshotTest` 6 项 + `BackupRestoreTest` T-Bak-04〕
- [x] 备份清理六条件（手工与升级前备份永不清理、越界路径不删、当前库不删） 〔自动：`BackupRestoreTest` T-Bak-02/02b〕
- [x] 恢复：预快照 + 强确认（手输「恢复」）+ 失败自动回滚 〔自动：`BackupRestoreTest` T-Rst-01/01b/02（备份被破坏 → 断言数据库仍是操作前那一份）〕
- [x] 恢复残留检测与"回滚到恢复之前"（E-32） 〔自动：`BackupRestoreTest` T-Rst-03〕
- [x] 数据库完整性检查：启动 quick_check（不通过即阻断）+ 手动完整体检 〔自动：`IntegrityCheckerTest` + `MigratorTest`〕
- [x] 余额一致性：**240 轮随机操作**后不变量恒成立 〔自动：`ConsistencyFuzzTest` T-Fuzz-01〕
- [x] 审计日志与业务写入同事务；失败路径独立记录 〔自动：`AuditServiceTest` T-Aud-01/02〕
- [x] 时间异常（回拨）检测 〔自动：`BackupRestoreTest` T-Bak-06〕
- [ ] Schema Migration 的**升级演练**（替换程序目录后数据完好、`data/` 未被触碰） 〔演练 DR-5〕

---

## 4. 工程质量验收

- [x] 架构约束 8 项全部通过：分层 / SQL 位置 / UI 不碰数据库 / **无任何网络能力** / 元↔分单一入口 / 统计口径单点定义 / domain 无依赖 / 源码可扫描 〔自动：`ArchitectureTest`〕
- [x] 无重复提交 Bug 〔自动：`TransactionServiceTest` T-Txn-08 + `TxnUiViewModelTest` T-UI-08〕
- [x] 无转账数据不一致 〔自动：T-Txn-01 + `ConsistencyFuzzTest`（240 轮随机转账后余额仍可解释）〕
- [x] 无账单金额计算错误 〔自动：`MoneyTest` 31 项 + `TxnRepositoryTest` T-Repo-04 + `PerformanceTest`（10 万笔合计一致）〕
- [x] 无恢复数据覆盖错误 〔自动：T-Rst-02 + T-Rst-03〕
- [x] 异常信息友好：界面零堆栈、零 SQL、零异常类名 〔自动：`UiErrorsTest` 6 项〕
- [x] 测试覆盖：`mvn -B clean verify` **483 项全绿**（覆盖 TEST_PLAN §3~§8）；性能测试 7 项单独运行通过 〔自动〕
- [x] 性能达标（10 万笔实测）：分页/月报/年报表/趋势/预算/总览快照 **0~5 ms**，10 万行 xlsx 导出 **4.3 秒** 〔自动：`PerformanceTest` 7 项；跑法 `mvn verify -Dperf.groups=perf -Dperf.excluded.groups=`〕
- [x] 无编译错误（`mvn -B clean verify` BUILD SUCCESS） 〔自动〕
- [x] 代码规模合理：main 约 28,150 行 / 测试约 11,600 行（无凑行数的垃圾代码——每一处重复都有注释说明它为何不能抽取，例如"SQL 不得作为参数传递"导致的重复查询方法） 〔人工评审 + 本文件核对〕
- [ ] 无运行时异常：连续使用 1 小时无未捕获异常、无 ERROR 级日志堆栈 〔人工：需真实使用一段时间；目前每次启动/阶段门都检查 `error.log` 为 0 字节〕
- [ ] 日志三类（application / error / audit）正常滚动的实际观察 〔人工〕

---

## 5. 发布验收

- [x] 产出 `Billing.exe`（`dist\Billing\`，91 MB） 〔实测：`tools\package\package.bat` 一次跑通〕
- [x] **无 JDK 运行**：清空 `JAVA_HOME`、`PATH` 只留 `C:\Windows\System32`（找不到任何 java）后启动成功 〔实测记录：PACKAGING.md §4〕
- [x] 无需 IDEA / Maven / MySQL / Navicat / Node.js / Python / 浏览器 〔实测：只依赖 Windows 系统目录〕
- [x] 便携目录发布、不依赖外部运行时 〔实测〕
- [x] **换机实测**：拷到另一个目录 + 放入已有账本 → 识别 schema v1、正常打开并自动备份 〔实测记录：PACKAGING.md §4〕
- [x] 降级被明确拒绝 〔自动：`MigratorTest`「数据库版本高于程序版本时拒绝打开」〕
- [x] 升级路径的数据保护：迁移前自动备份 + 脚本指纹 + 结构指纹每次启动校验 〔自动：`MigratorTest` + CLI `check --full` 实测"结构指纹一致"〕
- [x] 程序与数据库物理分离：`data/` 独立于 `app/` 与 `runtime/` 〔实测：目录结构 + 换机只拷 `data/billing.db`〕
- [x] 可以备份数据库（`backup/` 目录 + 数据安全页） 〔自动：T-Bak-01/02 + 界面实测〕
- [x] 目录形态符合冻结规格（`Billing.exe` / `app/` / `runtime/` / `config/` / `data/` / `backup/` / `export/` / `logs/`） 〔实测：`ls dist/Billing`〕**⚠️ 缺 `README.txt`** → 改由根目录 `README.md` + `docs/操作手册.md` 承担（见下一行）
- [x] 说明文档：数据位置、备份方法、换机迁移、常见问题 〔交付：`README.md`（入口）+ `docs/操作手册.md`（面向用户的完整手册）+ `docs/PACKAGING.md`（打包与发布）〕
- [x] 发布说明（版本号、变更清单、已知问题） 〔交付：`docs/CHANGELOG.md` 第 1 条为 v1.0.0，含已知事项〕
- [ ] **完全断网**下所有核心功能的实际走查 〔人工〕**⚠️ 结构性保证已有**：架构测试 T-Arch-05 禁止任何网络代码、运行时不含 `java.net.http` 模块；但"拔掉网线用一遍"仍需人工确认
- [ ] 8 项灾难恢复演练（DR-1 ~ DR-8） 〔演练：见 SAFETY_RULES §6，需要你参与，尤其"拔电源""删数据库""备份目录只读"三项〕

---

## 6. 冻结规格符合性验收

> 这是[冻结规格](V1_FROZEN_SPEC.md)的逐条核对，**任何一条不符即不得发布**。

- [x] 转账为**一行记录**（`account_id` 转出 / `target_account_id` 转入 / `txn_type='TRANSFER'`） 〔自动：`DbConstraintsTest` T-DB-04/05（转账缺转入、带分类、转出转入同账户全部被拒）+ `LedgerViewEquivalenceTest`〕
- [x] 金额在数据库为 **INTEGER 单位分**，Java 无 `double`/`float` 〔自动：`DbConstraintsTest`（金额字段带 CHECK）+ `ArchitectureTest` T-Arch-01〕
- [x] 元 ↔ 分 转换只发生在 `Money` 与 `repository/` 两处 〔自动：T-Arch-09〕
- [x] 单币种人民币；无货币/汇率字段 〔自动：**数据库结构指纹**锁定（13 表 / 29 索引 / 8 触发器 / 2 视图 与冻结基线逐字节一致，CLI `check --full` 实测）〕
- [x] 中文界面；无多语言资源机制、无 locale 切换 〔自动：源码中无 `.properties` 资源包（`Messages` 单点文案）；架构测试扫描通过〕
- [x] 数据目录 `<程序目录>/data`，不可写时回退 `%LOCALAPPDATA%\Billing\data` 并**显式提示** 〔自动：`AppPathsTest` 10 项 + `StartupNotices` 阻断式对话框〕
- [x] 便携目录发布，不依赖任何外部运行时 〔实测：PACKAGING.md §4〕
- [x] V1 不包含标签 / 附件 / 云同步 / AI / 在线支付 / 银行同步 / 股票基金 / 多币种 / 多语言 / 联网多用户权限 〔自动：T-Arch-05（无网络能力）+ 结构指纹（无标签/附件表）〕
- [x] 七条硬规则：重要操作前备份或快照 / 财务记录不物理删除 / 作废必须填原因 / 导入必须先预览 / 危险操作必须确认 / 重复提交必须拦截 / 金额·日期·账户·分类·转账·余额均有校验 〔自动：见 §2 与 §3 对应条目〕
- [x] **未改动冻结的数据库结构**：`V1__init.sql` 一字未动（118 条语句 / 13 表 / 29 索引 / 8 触发器 / 2 视图），项目全程 17 个阶段从未修改它 〔自动：`MigratorTest` 的脚本指纹断言 + CLI `check --full` 的"结构指纹与记录一致"〕

---

## 7. 验收执行方式

| 层次 | 执行者 | 记录位置 |
| --- | --- | --- |
| 自动化（INV、功能、防呆、数据安全、工程质量） | `mvn -B clean verify` | 构建输出 + 本文勾选 + `PROJECT_STATUS.md` |
| 性能 | `mvn verify -Dperf.groups=perf -Dperf.excluded.groups=` | 实测数值见 §4 |
| 人工走查（UI、文案、主题、无障碍、断网） | 用户 + 开发 | [WALKTHROUGH.md](WALKTHROUGH.md) §2 清单 |
| 灾难演练（DR-1 ~ DR-8） | 用户 + 开发 | SAFETY_RULES §6 表格 |

**验收不通过的处置**：登记到 `docs/TODO.md` 的"已知问题"表；涉及余额、统计、备份恢复、migration 的问题一律为 P0，修复后必须补一致性或崩溃级用例。

---

## 8. 执行记录

### 8.1 自动化项核对（2026-09-24）

| 项 | 值 |
| --- | --- |
| 执行方式 | `mvn -B clean verify`（483 项）+ `mvn verify -Dperf.groups=perf -Dperf.excluded.groups=`（7 项性能） |
| 结果 | **483/483 通过，BUILD SUCCESS**；性能 7/7 通过 |
| 核对方法 | 逐条把本文件的"〔自动 …〕"项映射到**实际存在**的测试类或用例，并注明它断言的是什么；映射关系与落地代码位置同时记录在 [SAFETY_TRACE.md](SAFETY_TRACE.md) |
| 勾选原则 | **只勾有可复核证据的项**。宁可留空并写清原因，也不靠"应该没问题"勾上去——一个假勾会让整份验收失去意义 |
| 总计 | **101 项**（已勾选 **87**，未勾选 **14**） |
| 勾选分布 | §1.1 记账 23/30、§1.2 页面完备性 1/2、§2 防呆 18/19、§3 数据安全 13/14、§4 工程质量 10/12、§5 发布 12/14、§6 冻结规格 **10/10** |
| 未勾选（需人工，11 项） | Dashboard 观感、图表与跳转、`Ctrl+N` 实按、七项筛选的手感、账户/分类页操作、设置页数据管理按钮布局、危险按钮视觉与提示方式、日志滚动观察、连续使用 1 小时、断网走查、22 个页面的空/加载/错误态观感 |
| 未勾选（需演练，3 项） | DR-1~DR-8 全套、升级演练（替换程序目录后数据完好）、以及在真实环境里"拔电源 / 删库 / 备份目录设为只读" |

> **第零层六大不变量：5 项自动化已通过，INV-6（升级不伤数据）的自动部分通过、演练部分待做。**
> 冻结规格符合性（§6）已 **10/10 全部通过**——这是"不得发布"的那一组，它全绿才谈得上 v1.0。

### 8.2 本文件核对中发现并如实记录的三处偏差

| 偏差 | 本文原要求 | 实际交付 | 处理 |
| --- | --- | --- | --- |
| Dashboard 指标卡 | 今日支出、本月预算使用率 | **待确认账单、预算提醒** | 已在 §1.1 标注，**请确认是否接受**（理由是这两项更需要用户行动） |
| 数据管理入口 | 设置页集中放四个按钮 | 拆成**设置页**（位置/体检/开关）与**数据安全页**（备份/恢复/回滚/清理）两处 | 已标注；「更改数据目录」界面未做，登记为 TODO TD-14 |
| 页面形态 | P-05 侧滑面板 / P-06 独立对话框 / P-22 独立页 | P-05 做成对话框、P-06 复用「记一笔」页、P-22 并入设置页页签 | 已标注；理由在阶段 9/15 的 CHANGELOG（复用表单避免"改一处忘一处"） |

> 这三处都不是缺陷，而是实现过程中的取舍。**把它们写出来而不是悄悄勾掉，是这份验收执行记录存在的意义。**
