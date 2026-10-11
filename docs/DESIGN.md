# Billing 技术与产品设计方案

| 项目 | 内容 |
| --- | --- |
| 产品名称 | Billing |
| 产品定位 | 完全离线运行、无需网络/服务器/MySQL 的家庭财务管理桌面软件 |
| 目标平台 | Windows 10 / 11 x64（JavaFX 桌面程序，最终产出便携式 `Billing.exe`） |
| 技术栈 | Java 21 LTS + JavaFX + Maven + SQLite(JDBC) + FXML/CSS + JUnit 5 |
| 文档版本 | v1.0（阶段 1 交付物） |
| 状态 | **待用户确认**。确认后进入阶段 2（项目骨架），在此之前不编写业务代码 |
| 文档日期 | 2026-09-23 |

## 本方案的 17 项交付内容索引

| # | 交付内容 | 位置 |
| --- | --- | --- |
| 1 | 完整功能架构 | 本文 §4 |
| 2 | 完整页面架构 | 本文 §5 |
| 3 | 完整数据库 ER 设计 | [DATABASE_DESIGN.md](DATABASE_DESIGN.md) §2 |
| 4 | 所有数据库表结构 | [DATABASE_DESIGN.md](DATABASE_DESIGN.md) §3 |
| 5 | 核心业务流程 | 本文 §6 + [BUSINESS_RULES.md](BUSINESS_RULES.md) |
| 6 | 账户余额计算规则 | 本文 §7（唯一权威定义） |
| 7 | 收入/支出/转账规则 | 本文 §8 + [BUSINESS_RULES.md](BUSINESS_RULES.md) §2 |
| 8 | 删除/作废规则 | 本文 §9 + [BUSINESS_RULES.md](BUSINESS_RULES.md) §3 |
| 9 | 防呆规则清单 | [SAFETY_RULES.md](SAFETY_RULES.md) §2（编号 G-xx） |
| 10 | 异常场景清单 | [SAFETY_RULES.md](SAFETY_RULES.md) §3（编号 E-xx） |
| 11 | 数据备份恢复方案 | 本文 §12 + [SAFETY_RULES.md](SAFETY_RULES.md) §4 |
| 12 | SQLite 设计方案 | 本文 §13 |
| 13 | JavaFX 项目目录 | 本文 §14 |
| 14 | Service / Repository 设计 | 本文 §15 |
| 15 | 测试计划 | [TEST_PLAN.md](TEST_PLAN.md) |
| 16 | 开发阶段计划 | 本文 §16 |
| 17 | 最终 EXE 打包方案 | 本文 §17 |

---

## 0. 前置环境核查结论（已在本机实测）

| 项目 | 实测结果 | 对方案的影响 |
| --- | --- | --- |
| JDK | Java 21.0.11 LTS，`JAVA_HOME=C:\Program Files\Java\jdk-21.0.11` | 满足 Java 21 LTS 要求 |
| Maven | 3.9.9，本地仓库 `~/.m2/repository` 已约 961 MB | 可正常构建；首次构建需联网下载 JavaFX/POI/sqlite-jdbc 依赖（仅开发期需要网络，运行期完全离线） |
| `jlink` / `jmod` | 存在于 `%JAVA_HOME%\bin`（JDK 自带 jmods） | 可以裁剪运行时镜像，EXE 体积可控 |
| `jpackage` | `%JAVA_HOME%\bin\jpackage.exe` 存在，但**不在 PATH** | 打包脚本必须使用绝对路径调用，方案中已处理 |
| WiX Toolset | **未安装** | `jpackage --type exe/msi`（带安装向导的安装包）当前**不可用**；本方案因此采用 `--type app-image` **便携目录形态**（见 §17），无需 WiX，也天然满足"升级不覆盖用户数据库" |
| 工作目录 | `C:\Users\L.L\Desktop\billing` 为空白目录 | 全新项目，无历史包袱 |

---

## 1. 产品定位与不可违反的六大不变量

### 1.1 一句话定位

> Billing 是一个**可靠的家庭离线账本**：数据永远在用户自己的电脑上，永远可解释、可追溯、可恢复。

### 1.2 六大不变量（Invariants）

以下六条是整个系统的"宪法"。任何后续功能设计、任何 Bug 修复，都**不允许**破坏这六条。它们同时也是阶段验收与回归测试的最终判据。

| 编号 | 不变量 | 含义 | 破坏的表现 |
| --- | --- | --- | --- |
| INV-1 | **余额可解释** | 任何账户的余额必须恒等于「初始余额 + Σ收入 − Σ支出 + Σ转入 − Σ转出 + Σ余额调整」，且只统计 `NORMAL` 状态的账单 | 账户余额变成无法追溯来源的"神秘数字" |
| INV-2 | **转账原子** | 一笔转账对两个账户的影响必须同时生效或同时不生效，数据模型中不存在"半笔转账" | 微信 −500、银行卡没 +500 |
| INV-3 | **财务记录不可物理删除** | 账单只能"作废"（`status=VOID`），数据库层面用触发器禁止 `DELETE FROM txn` | 历史被抹除、统计与审计无法追溯 |
| INV-4 | **金额精确** | 金额在数据库中一律是整数"分"，在 Java 中一律是 `BigDecimal`（scale=2）；任何 `double`/`float` 参与金额运算都视为缺陷 | 0.1+0.2≠0.3 类误差累积、对不上账 |
| INV-5 | **统计口径唯一** | 「收入/支出」永远不含转账与余额调整；统计口径由单一常量集中定义，不允许各页面自行拼 SQL 口径 | 转账被算成收入，报表全错 |
| INV-6 | **升级不伤数据** | 程序文件与数据库文件物理分离；程序升级只替换程序目录，数据库只通过 migration 演进，升级前自动备份 | 用户几年账本被覆盖 |

### 1.3 优先级顺序（冲突时的裁决顺序）

```
数据安全 > 数据正确 > 防呆 > 稳定性 > 易用性 > 功能丰富 > 视觉效果
```

当两个目标冲突（例如"更快的统计" vs "更安全的写入"），**永远选左边**。这条规则写进代码评审清单。

### 1.4 明确不做的事（v1 范围外）

不做且**不在代码中留半成品**：AI 自动记账、云同步、多端、在线支付、股票/投资分析、银行/微信账单联网抓取、多用户权限体系、多币种、数据加密（SQLCipher）、附件文件管理、标签体系。

其中「标签」「附件」是**确定性会在 v2 出现的扩展**，本方案已在 [DATABASE_DESIGN.md](DATABASE_DESIGN.md) §6 预留了纯增量式迁移路径（新增表 + 新增关联表，不改动任何既有表结构），所以 v1 不做不会造成后期返工。

---

## 2. 技术选型与理由

### 2.1 选定技术栈

| 层 | 选型 | 版本策略 | 理由 |
| --- | --- | --- | --- |
| 语言/运行时 | Java 21 LTS | 固定 21 | 本机已装；LTS 长期可用；`record`/`sealed`/switch 模式匹配简化领域模型 |
| UI | JavaFX（`javafx-controls`/`fxml`/`graphics`） | 21.0.x | 需求指定；自带图表（Pie/Line/Bar）足够，无需第三方图表库 |
| 构建 | Maven（单模块） | 3.9.x | 本机已装；`javafx-maven-plugin` 支持 `mvn javafx:run` 与 `jlink`；`jpackage` 直接吃 Maven 输出 |
| 数据库 | SQLite（`org.xerial:sqlite-jdbc`） | 最新稳定 | 单文件、零安装、事务完备、`VACUUM INTO` 提供一致性快照 |
| 数据访问 | 原生 JDBC + `PreparedStatement` | — | 家庭规模数据量下 ORM 只带来风险（隐式 N+1、隐式事务、SQL 不可控），不引入 JPA/MyBatis |
| JSON | Jackson (`databind`) | 2.x | 仅用于：审计日志 before/after 快照、导入列映射配置 |
| Excel | Apache POI (`poi-ooxml`) | 5.x | 导入解析 + 导出。导出大文件用 `SXSSFWorkbook` 流式写，避免 OOM |
| 日志 | SLF4J + Logback | 1.5.x / 1.5.x | 三类日志分离（application / error / audit），按大小+日期滚动 |
| 测试 | JUnit 5（`junit-jupiter`） | 5.10+ | 单元 + 集成 + 一致性模糊测试 + 独立 JVM 崩溃测试 |
| 打包 | `jpackage --type app-image` + `jlink` | JDK 21 自带 | 免 WiX；产出便携目录；升级只换程序目录 |

### 2.2 明确不引入的技术（附理由）

| 不引入 | 理由 |
| --- | --- |
| Spring Boot / Spring 全家桶 | 桌面单机程序无 Web 容器、无 IoC 必要；启动慢、包巨大、调试链路长。依赖装配用 30 行的 `AppContext` 手工装配替代 |
| HikariCP / 任何连接池 | SQLite 不是 C/S 数据库，连接池不解决并发写入，反而容易制造 `SQLITE_BUSY`。见 §13.2 的连接模型 |
| ORM（Hibernate/MyBatis） | SQL 不可控会直接威胁 INV-1/INV-2；家庭规模下 SQL 手写成本极低 |
| MySQL / Redis / 任何服务端 | 违反"离线优先"根本原则 |
| 第三方 UI 框架（ControlsFX、JFoenix 等） | JavaFX 原生控件 + 自定义 CSS 已能达成设计目标；少一个依赖少一类打包/升级风险 |
| 第三方 chart 库 | JavaFX 内置图表足够（家庭数据点数量级 < 10⁴，聚合在 SQL 完成后再喂给图表） |
| 多语言机制（ResourceBundle / locale 切换） | V1 已冻结为纯中文界面（见 [V1_FROZEN_SPEC.md](V1_FROZEN_SPEC.md) §2.2）。文案集中在 `infra/Messages.java` 常量类中管理，保证统一口径、不散落；将来真要做多语言时，把该类替换为 ResourceBundle 是纯增量改造，不影响业务代码。现在引入 locale 机制只会增加无意义复杂度 |
| 网络库 / HTTP 客户端 | 程序不含任何网络代码。这是可以被静态检查验证的硬约束（见 [TEST_PLAN.md](TEST_PLAN.md) §6 架构测试） |

### 2.3 依赖清单（阶段 2 落地时固定版本号）

```
javafx-controls / javafx-fxml / javafx-graphics   21.0.x
org.xerial:sqlite-jdbc                            3.4x
com.fasterxml.jackson.core:jackson-databind       2.17.x
org.apache.poi:poi / poi-ooxml                    5.2.x
org.slf4j:slf4j-api / ch.qos.logback:logback-classic
org.junit.jupiter:junit-jupiter                   5.10.x (test)
```

Maven 插件：`maven-compiler-plugin`（release=21, encoding=UTF-8）、`javafx-maven-plugin`（run + jlink）、`maven-dependency-plugin`（拷贝依赖）、`maven-surefire-plugin`（跑 JUnit 5）、`maven-jar-plugin`。

---

## 3. 总体架构

### 3.1 分层与依赖方向

```
┌──────────────────────────────────────────────────────────────┐
│  JavaFX UI 层    ui/                                          │
│  FXML + Controller + ViewModel + Dialog + Toast + CSS         │
│  职责：显示、收集输入、调用 Service、把异常翻译成人话          │
└───────────────────────────┬──────────────────────────────────┘
                            │ 只允许调用 Service，禁止出现 SQL / JDBC
┌───────────────────────────▼──────────────────────────────────┐
│  Service 业务层  service/                                     │
│  校验 · 业务规则 · 余额效应计算 · 事务边界 · 审计写入          │
│  职责：唯一有权开启事务的地方                                 │
└───────────────────────────┬──────────────────────────────────┘
                            │ 只允许调用 Repository，禁止出现 SQL
┌───────────────────────────▼──────────────────────────────────┐
│  Repository 数据访问层  repository/                            │
│  PreparedStatement · RowMapper · 分页 · 聚合查询              │
│  职责：唯一允许出现 SQL 字符串的地方                           │
└───────────────────────────┬──────────────────────────────────┘
                            │ JDBC
┌───────────────────────────▼──────────────────────────────────┐
│  基础设施层  db/ backup/ importer/ exporter/ infra/            │
│  ConnectionManager · TxManager · Migration · Integrity · Log   │
└───────────────────────────┬──────────────────────────────────┘
                            │
                      data/billing.db (SQLite)
```

**依赖规则的强制手段**：阶段 16 引入架构测试（读取 `src/main/java` 源码文本做断言）：
- `ui/` 包下除 `AppContext` 注入声明外，不得出现 `java.sql`、`SELECT `、`INSERT `；
- `service/` 包下不得出现 `SELECT `、`INSERT `、`UPDATE `、`DELETE `；
- 全项目 `src/main/java` 不得出现 `double` / `float` 用于金额字段（`Money` 内部也只允许 `BigDecimal`）；
- 全项目不得出现 `java.net`、`HttpClient`、`URLConnection`。

这四条让 INV-1/INV-2/INV-4 与"离线"从"约定"变成"可自动验证的约束"。

### 3.2 依赖装配（无框架）

`app/AppContext.java` 是唯一的装配点，持有全部单例（Service、Repository、ConnectionManager、Config、Logger 门面）。启动时按固定顺序 `new` 出来，构造器注入。没有反射、没有注解扫描，启动时间 < 1 秒，调用链在 IDE 里可 `Ctrl+点击` 全程跳转。

```java
// 装配顺序（也是启动顺序）
Config → Paths → ConnectionManager → Migrator → Repository* → Service* → UiShell
```

### 3.3 线程模型（与数据安全直接相关）

| 线程 | 职责 | 约束 |
| --- | --- | --- |
| JavaFX Application Thread | 全部 UI 更新 | **禁止**任何 JDBC 调用（否则界面卡死，用户会以为程序死了然后强杀进程——这正是"断电场景"的人为版本） |
| 后台任务（JavaFX `Task`/`Service`） | 查询、导入、导出、备份、恢复、完整性检查 | 通过 `Task` 的 `onSucceeded/onFailed` 回 UI 线程；写操作由 `TxManager` 串行化 |
| SQLite 写锁 | 所有写事务 | 单一写连接 + 公平 `ReentrantLock`，见 §13.2 |

规则：**任何可能超过 100ms 的操作都不允许在 UI 线程执行**。备份/恢复/导入等长操作必须显示进度条与"取消"按钮，并禁止在操作期间重复触发。

---

## 4. 功能架构（一级模块）

一级菜单**固定 12 项**，不再增加（复杂功能一律挂到对应模块内部）。

| # | 模块 | 核心职责 | 关键能力 |
| --- | --- | --- | --- |
| 1 | 总览 Dashboard | 家庭财务驾驶舱 | 本月收入/支出/结余、账户总资产、今日支出、预算使用率、7/30 天趋势、分类占比、账户分布、最近账单、`＋记一笔` |
| 2 | 记一笔 | 最高频入口 | 支出/收入/转账；快速模式（金额+分类+保存）与展开模式（账户/成员/时间/备注）；重复与异常金额防呆 |
| 3 | 账单 | 账本主查询 | 关键词/日期/类型/分类/账户/成员/金额区间筛选、排序、分页、批量选择、总金额统计、详情（含修改轨迹）、作废 |
| 4 | 账户 | 资金容器 | 现金/银行卡/微信/支付宝/其他；初始余额、当前余额、余额构成、余额调整、停用/启用、账户流水 |
| 5 | 分类 | 收支归类 | 两级树、默认分类、新增/重命名/停用/恢复、排序、图标、系统分类保护、停用不影响历史 |
| 6 | 家庭成员 | 谁花的钱 | 成员维护、默认成员、成员收支与贡献统计 |
| 7 | 预算 | 花钱上限 | 月度/年度 · 总预算/分类预算、80%/100%/120% 三级提醒、实际使用额与剩余额 |
| 8 | 固定账单 | 周期性账单 | 每天/每周/每月/每年 + 间隔；到期生成**待确认**草稿，人工确认后才入账 |
| 9 | 财务分析 | 看趋势 | 月度收支结余、分类金额与占比、日/月趋势、年度汇总与月度趋势、账户余额与资金变化 |
| 10 | 数据导入 | 外部数据进入 | Excel/CSV 向导：解析 → 校验 → 预览 → 自动备份 → 事务导入 → 批次可撤销；列映射可保存复用 |
| 11 | 数据安全 | 兜底与兜底 | 数据库状态、完整性检查、备份/恢复/保留策略、全量导出、打开备份目录 |
| 12 | 设置 | 配置 | 常规（数据目录、启动行为）、显示（主题/字号）、备份策略、默认值、操作日志查询、关于/版本 |

每个模块都遵循同一套内部结构：**列表 → 详情 → 编辑 → 危险操作（带二次确认）**，用户在任何页面都不会遇到"不知道下一步点哪里"。

---

## 5. 页面架构

### 5.1 主窗口（Shell）

```
┌────────────────────────────────────────────────────────────────────────┐
│  Billing        本月：收 ¥12,800  支 ¥6,430  结余 ¥6,370     [＋ 记一笔]│  ← 顶栏（吸顶）
├──────────────┬─────────────────────────────────────────────────────────┤
│ 总览          │                                                         │
│ 记一笔        │                                                         │
│ 账单          │                    内容区（各页面）                     │
│ 账户          │                                                         │
│ 分类          │                                                         │
│ 家庭成员      │                                                         │
│ 预算          │                                                         │
│ 固定账单      │                                                         │
│ 财务分析      │                                                         │
│ 数据导入      │                                                         │
│ 数据安全      │                                                         │
│ 设置          │                                                         │
├──────────────┴─────────────────────────────────────────────────────────┤
│ ●数据库正常  ●上次备份 2 小时前  ●本月 3 笔待确认账单      [toast 区域] │  ← 状态栏
└────────────────────────────────────────────────────────────────────────┘
```

- 左侧导航固定，危险模块（数据安全）与常规模块用颜色/分隔线区分。
- 顶栏三段本月数字是**全局心跳**，任何记账动作后立即刷新（暴露 INV-1 的即时反馈）。
- `＋ 记一笔` 是全局唯一主按钮，位置固定、颜色唯一（主色）、支持 `Ctrl+N`。
- 状态栏承载"系统健康"信息：数据库状态、上次备份时间、待确认账单数。出现异常时状态栏变红并可点击进"数据安全中心"。

### 5.2 页面清单（21 个页面/对话框）

| 编号 | 页面 | 类型 | 说明 |
| --- | --- | --- | --- |
| P-01 | 主窗口 Shell | 容器 | 导航 + 顶栏 + 状态栏 + 内容区 + Toast 层 |
| P-02 | 总览 Dashboard | 页面 | 6 指标卡 + 4 图表 + 最近 10 笔 + 快速操作 |
| P-03 | 记一笔 | 页面（单页双模式） | 默认快速模式；展开见高级字段。转账为第三个 Tab |
| P-04 | 账单列表 | 页面 | 筛选条 + 表格 + 分页 + 批量操作条 + 合计 |
| P-05 | 账单详情 | 侧滑面板 | 全字段 + 修改/作废轨迹时间线（读 audit_log） |
| P-06 | 账单编辑 | 对话框 | 复用 P-03 表单组件；带"原值→新值"差异提示 |
| P-07 | 批量操作确认 | 对话框 | 显示影响笔数、金额合计，需二次确认 + 预快照 |
| P-08 | 账户列表 | 页面 | 卡片式账户 + 总资产 + 停用分组 |
| P-09 | 账户详情 | 页面 | 余额构成分解（初始/收入/支出/转入/转出/调整）+ 该账户流水 |
| P-10 | 余额调整 | 对话框 | 输入实际余额 → 显示系统余额与差额 → 生成调整账单 |
| P-11 | 分类管理 | 页面 | 两级树 + 图标 + 停用/恢复 + 系统分类锁标记 |
| P-12 | 家庭成员管理 | 页面 | 成员 + 默认标记 + 成员收支概览 |
| P-13 | 预算总览 | 页面 | 月份切换 + 总预算/分类预算进度条（80/100/120 三色） |
| P-14 | 预算编辑 | 对话框 | 设置金额与提醒阈值 + 复制上月 |
| P-15 | 固定账单列表 | 页面 | 规则列表 + 下次到期日 + 暂停/恢复 |
| P-16 | 固定账单编辑 | 对话框 | 周期配置 + 到期日预览（前 12 期） |
| P-17 | 待确认账单 | 页面 | 到期草稿列表 → 确认入账 / 修改后入账 / 跳过。**实现说明（阶段 10）**：左侧导航固定 12 项且没有独立的"待确认账单"入口，因此它与 P-15 同属「固定账单」菜单项下的两个页签，页签标题带未处理条数；状态栏另有「待确认账单 N 笔（点击处理）」入口 |
| P-18 | 财务分析 | 页面（4 Tab） | 月度 / 分类 / 趋势 / 年度 / 账户 |
| P-19 | 导入向导 | 向导（5 步） | 选文件 → 映射列 → 预览与错误 → 确认 → 结果 |
| P-20 | 数据安全中心 | 页面 | 状态卡 + 备份列表 + 恢复 + 完整性检查 + 导出 + 打开目录 |
| P-21 | 设置 | 页面（5 个 Tab） | ① 常规（数据位置、启动行为）② **数据管理**（数据位置 + 打开目录/更改位置/立即备份/恢复数据）③ 显示（主题、字号）④ 备份策略（保留份数、每日备份开关）⑤ 操作日志（审计查询：时间/动作/对象/结果） |
| P-22 | 关于/版本 | 对话框 | 版本、schema 版本、数据目录、日志目录、环境信息（便于支持） |

> 合计 22 个独立窗口/页面，落在 15～25 目标区间内。

### 5.3 UI 交互规范（防呆与家庭用户体验）

| 规则 | 具体做法 |
| --- | --- |
| 危险操作视觉区分 | 「作废」「恢复」「清空」使用危险色（红/橙）+ 描边按钮，与主按钮（实心主色）在形态上完全不同；危险按钮禁止与主按钮相邻 |
| 确认文案说人话 | ❌「确认是否执行该操作？」 ✅「是否作废这笔 ¥68 的『买菜』账单？（作废后不计入统计，可在账单列表中找回）」 |
| 禁止成功弹窗轰炸 | 普通保存/修改用 Toast（2 秒自动消失，右下角）+ 状态栏提示；只有危险操作与失败才用模态 Dialog |
| 关键操作必须有文字 | 任何影响数据的按钮禁止只有图标；图标按钮必须带 tooltip 且仅用于辅助操作（刷新、展开） |
| 输入框默认值 | 金额聚焦即全选；时间默认"现在"；账户默认上次使用；成员默认默认成员；分类默认上次同类型分类 |
| 减少点击 | 快速记账：金额 → 回车 → 选分类（键盘可选）→ 回车即保存；全程可键盘完成 |
| 错误信息可行动 | 每条错误必须包含「哪里错了 + 为什么 + 怎么办」，禁止只显示"操作失败" |
| 表单防丢失 | 有未保存修改时切换页面/关闭窗口，提示"有未保存的修改，是否放弃？"并高亮"继续编辑" |
| 快捷键 | `Ctrl+N` 记一笔、`Ctrl+F` 查询、`Ctrl+S` 保存、`Esc` 取消/关闭、`F5` 刷新、`Ctrl+B` 备份 |
| 目标可达性 | 最小点击区域 32×32 px；正文 ≥13px，金额数字 ≥15px 等宽字体；支持 100%–200% 系统缩放 |
| 主题 | 浅色/深色两套。JavaFX 无 CSS 变量，使用 **looked-up color**（在 `.root` 定义 `-color-bg`、`-color-text-primary`、`-color-danger` 等语义色，全局引用）实现主题切换 |
| 无障碍 | 全部控件可 Tab 遍历且顺序符合视觉顺序；表格支持方向键；图表提供"数据表视图"替代（色盲友好，不靠颜色单独表达信息） |

---

## 6. 核心业务流程

### 6.1 记一笔（支出 / 收入）

```
用户输入金额/分类/账户/成员/时间/备注
   ↓
UI 层即时校验（MoneyField：数字、≤2 位小数、>0、≤上限）
   ↓ 点击保存（按钮 → 保存中… 禁用；携带 submitToken）
Service 校验（第二道：类型/分类匹配/账户状态/分类状态/金额上限/日期范围）
   ↓
重复账单检测（同类型+同金额+同账户+±24h+备注相似）→ 命中则弹"可能重复"对话框
   ↓ 用户选择"仍然添加"
异常金额检测（> 该分类历史均值 10 倍 或 > 阈值）→ 命中则弹确认
   ↓ 用户确认
日期异常检测（未来 > 1 天 / 早于 2000-01-01 / 早于账户创建 5 年）→ 命中则警告确认
   ↓
TxManager.runInTransaction(BEGIN IMMEDIATE)：
    1) 写入 txn（submit_token 唯一索引兜底防重复提交）
    2) 按"余额效应算法"更新 account.balance_minor（§7）
    3) 写入 audit_log（TXN_CREATE + after 快照）
   COMMIT
   ↓
UI：Toast「已记一笔 · 餐饮 ¥68」+ 顶栏本月数字刷新 + 账户余额刷新
```

### 6.2 转账

```
用户选择 转出账户 / 转入账户 / 金额 / 时间 / 备注
   ↓
校验：两账户不同且均为 ACTIVE；金额 > 0；转出后余额 < 0 时警告（允许，需确认）
   ↓
重复检测（同金额+同两账户+±24h）
   ↓
TxManager.runInTransaction：
    1) 插入 txn（txn_type=TRANSFER，account_id=转出，target_account_id=转入，category_id=NULL）
    2) 账户 A 余额 −amount
    3) 账户 B 余额 +amount
    4) audit_log（TXN_CREATE / TRANSFER）
   COMMIT —— 任何异常整体 ROLLBACK
```

> **设计决策（重要）**：一笔转账在数据模型中**只有一行记录**，`account_id` 为转出、`target_account_id` 为转入。
> 理由：INV-2（转账原子）由数据结构本身保证，而不是靠"记得写两条并包在事务里"这种纪律保证。半笔转账在数据模型里根本无法表达。账户流水页展示时把一行渲染成"转出/转入"两行，属于展示层职责。

### 6.3 修改账单

采用**「旧效应 → 新效应」差值算法**，同一套算法处理金额变化、账户变更、类型变化、转账方向互换：

```
oldEffects = effects(旧账单)     // [(账户A, −6800), (账户B, +6800)] 形式
newEffects = effects(新账单)
对每个涉及账户：delta = ΣnewEffects − ΣoldEffects
TxManager.runInTransaction：
    1) 校验新值（同新建）
    2) UPDATE txn 全字段（updated_at）
    3) 对每个账户 applyBalanceDelta(accountId, delta)
    4) audit_log（TXN_UPDATE，before/after JSON，记录字段级差异）
   COMMIT
```

### 6.4 作废账单

```
用户点"作废" → 对话框必须填/选作废原因（默认候选：记错了 / 重复记账 / 测试数据 / 其他）
   ↓
TxManager.runInTransaction：
    1) UPDATE txn SET status='VOID', void_reason=?, voided_at=? WHERE id=? AND status='NORMAL'
       （受影响行数 = 0 → 说明已被并发作废，抛业务异常，不静默）
    2) 反向应用余额效应（effects → 取反）
    3) audit_log（TXN_VOID，before/after）
   COMMIT
   ↓
Toast「已作废 · 可在账单页筛选"已作废"找回」
```

禁止物理删除（数据库触发器兜底，见 §13.4）。

### 6.5 余额调整

```
用户在 P-10 输入"实际余额" 3200
   ↓
系统余额 3000 → 差额 +200 → 预览行：「将生成 余额调整 +¥200（收入 · 余额调整 · 现金）」
   ↓ 用户确认（可填备注）
创建 txn：txn_type=INCOME, amount=200, category=系统分类「余额调整」(exclude_from_stats=1, is_hidden=1),
          account=现金, source=ADJUSTMENT
   ↓ 同一事务更新余额 + audit_log（BALANCE_ADJUST，记录 系统值/实际值/差额）
```

差额为负时生成 `EXPENSE` + 支出侧「余额调整」分类。**永不直接 UPDATE balance**。

### 6.6 固定账单到期 → 待确认入账

```
启动时 & 每日首次进入 & 手动刷新：
  对每个 ACTIVE 规则，从 next_due_date 起，按频率推进到期日，生成 PENDING occurrence
  （UNIQUE(rule_id, due_date) 保证重复执行绝不产生重复草稿）
  更新 rule.next_due_date
   ↓
状态栏 + Dashboard 显示「本月 3 笔待确认账单」
   ↓
用户进入 P-17，逐条：确认入账 / 改金额后入账 / 跳过本月
   ↓
确认：TxManager 事务内 插入 txn(source=RECURRING) + 更新余额 + occurrence.status=CONFIRMED
     + confirmed_txn_id（UNIQUE 兜底，杜绝重复确认）+ audit_log
```

### 6.7 预算使用率

```
预算对象 × 月份 → used = Σ(EXPENSE 且 status=NORMAL 且 category.exclude_from_stats=0
                         且 分类属于该预算分类（含子分类） 且 txn_time 在该月区间)
   ratio = used / budget
   ratio ≥ 1.2 → 严重超支（红）  ≥ 1.0 → 超支（橙）  ≥ 0.8 → 提醒（黄）  其他 → 正常（绿）
总预算 = 该月全部计入统计的支出（不分分类）
```

### 6.8 导入（详细）

见 [SAFETY_RULES.md](SAFETY_RULES.md) §4.3 与 [BUSINESS_RULES.md](BUSINESS_RULES.md) §7。关键点：解析 → 校验 → 预览（有效/警告/错误 + 逐行原因）→ **自动预快照** → 用户确认 → **单事务整体导入** → 结果页提供「撤销本次导入」（整批作废）。

### 6.9 启动流程

```
1. 解析命令行/配置文件 → 确定数据目录（§17.3 三级回退）
2. 获取单实例文件锁 data/.billing.lock；失败 → 提示"Billing 已在运行"并退出
3. 初始化日志（记录版本/OS/Java/数据目录/schema 版本）
4. 打开数据库连接 → PRAGMA 设置（§13.1）
5. PRAGMA quick_check（快速完整性检查）
   ├─ 失败 → 弹出安全对话框：备份 / 恢复 / 检查 / 退出（不静默继续）
6. 检查 schema_version → 需要时：备份 → migration（事务内）→ 校验 → 记 audit_log
7. 每日自动备份检查（"上次自动备份日期 ≠ 今天"才执行，见 §12）
8. 生成固定账单到期草稿
9. 加载 UI → Dashboard
10. 后台线程执行余额一致性抽检（§13.5），异常则状态栏告警
```

### 6.10 关闭流程

```
1. 若有未完成的长任务（导入/备份/恢复）→ 提示等待或取消，禁止强关
2. flush UI 未保存表单提示
3. PRAGMA wal_checkpoint(TRUNCATE) → 关闭连接
4. 释放文件锁
5. 记录关闭日志
```

---

## 7. 账户余额计算规则（唯一权威定义）

### 7.1 公式

对任意账户 A：

```
balance(A) = initial_balance(A)
           + Σ amount(t)  for t where t.status='NORMAL' and t.txn_type='INCOME'   and t.account_id = A
           − Σ amount(t)  for t where t.status='NORMAL' and t.txn_type='EXPENSE'  and t.account_id = A
           − Σ amount(t)  for t where t.status='NORMAL' and t.txn_type='TRANSFER' and t.account_id = A        (转出)
           + Σ amount(t)  for t where t.status='NORMAL' and t.txn_type='TRANSFER' and t.target_account_id = A (转入)
```

余额调整不额外参与公式：它以 `INCOME`/`EXPENSE` + 系统分类「余额调整」的形式存在，因此自动被上式正确包含。

### 7.2 单一实现：`effects(txn)`

```java
/** 一笔账单对余额的全部影响；金额单位为「分」。这是全系统唯一允许改变余额的依据。 */
public static List<BalanceEffect> effects(Txn t) {
    if (t.status() != NORMAL) return List.of();          // 作废账单零效应
    return switch (t.txnType()) {
        case INCOME   -> List.of(new BalanceEffect(t.accountId(),  +t.amountMinor()));
        case EXPENSE  -> List.of(new BalanceEffect(t.accountId(),  -t.amountMinor()));
        case TRANSFER -> List.of(new BalanceEffect(t.accountId(),  -t.amountMinor()),
                                 new BalanceEffect(t.targetAccountId(), +t.amountMinor()));
    };
}
```

| 操作 | 余额变更方式 |
| --- | --- |
| 新建 | `apply(effects(new))` |
| 修改 | `apply(effects(new) − effects(old))` |
| 作废 | `apply(−effects(old))` |
| 重算（校验/修复） | 用 §7.1 的只读视图 `v_account_ledger_balance` 重算，与 `balance_minor` 比对 |

**所有余额变更都经过 `effects()` → 这是 INV-1/INV-2 在代码层面的落点。**

### 7.3 缓存余额 + 校验 + 修复

- `account.balance_minor` 是**事务内同步维护的缓存列**（用于列表/总览的高性能读取）。
- 权威定义永远是 §7.1 的流水重算（数据库视图 `v_account_ledger_balance`）。
- 「数据安全中心 → 数据库检查」会执行：`balance_minor` vs 视图重算 → 输出差异报告。
- 差异修复（`以流水重算余额`）**只在用户明确确认后执行**，且：先预快照 → 事务内 UPDATE 全部差异账户 → audit_log（BALANCE_RECALC，记录每账户前后值）→ 报告。修复**不生成账单**（因为账单本身没变，是缓存错了）。

### 7.4 余额允许为负吗

允许（现实中信用卡/垫付会导致负数），但当"转出/支出将导致余额为负"时给出确认提示（`G-21`），不阻断。

### 7.5 初始余额的可修改性

- 账户**无任何账单**时：可修改初始余额（视为建账修正，记 audit_log）。
- 账户**已有账单**时：禁止修改初始余额，引导用户走「余额调整」。避免历史统计被追溯篡改。

---

## 8. 收入 / 支出 / 转账规则

### 8.1 类型判定规则（防污染的核心）

| 场景 | 类型 | 说明 |
| --- | --- | --- |
| 工资到银行卡 | `INCOME` | 计入收入统计 |
| 买菜现金支付 | `EXPENSE` | 计入支出统计 |
| 微信 → 银行卡 5000 | `TRANSFER` | **绝不计入收入或支出** |
| 银行卡 → 微信 | `TRANSFER` | 同上（方向由 account/target 决定） |
| 信用卡还款 | `TRANSFER` | 同上 |
| 系统余额与实际不符 | 系统分类「余额调整」的 `INCOME`/`EXPENSE` | 计入余额，**不计入收支统计**（`exclude_from_stats=1`） |

### 8.2 字段级强制约束（三层保护）

| 规则 | UI 层 | Service 层 | 数据库层 |
| --- | --- | --- | --- |
| 转账必须有转入账户、且不能有分类 | 转账表单不显示分类选择器 | 校验抛 `ValidationException` | `CHECK (txn_type <> 'TRANSFER' OR (target_account_id IS NOT NULL AND category_id IS NULL))` |
| 非转账不能有转入账户、必须有分类 | 表单联动 | 同上 | `CHECK (txn_type = 'TRANSFER' OR target_account_id IS NULL)` / `CHECK (txn_type = 'TRANSFER' OR category_id IS NOT NULL)` |
| 转入转出不能是同一账户 | 下拉列表排除已选账户 | 同上 | `CHECK (account_id <> IFNULL(target_account_id, -1))` |
| 分类类型必须与账单类型一致 | 分类选择器按类型过滤 | 同上 | 由 `trg_txn_category_type_insert` / `_update` 触发器校验（见 §13.4） |
| 金额必须 > 0 | MoneyField 拒收 | 同上 | `CHECK (amount_minor > 0)` |
| 作废必须有原因与时间 | 作废对话框强制填写 | 同上 | `CHECK (status='NORMAL' OR (void_reason IS NOT NULL AND voided_at IS NOT NULL))` |

### 8.3 统计口径常量（唯一来源）

统计口径的**定义**集中在 `repository/StatsScope`，但实现方式与最初设想不同（阶段 11 修正）：

```java
// repository/StatsScope.java —— 全系统唯一的统计口径定义
String COUNTED    = "status='NORMAL' AND exclude_from_stats=0";   // 计入收支
String TRANSFER   = "status='NORMAL' AND txn_type='TRANSFER'";    // 转账：不进收支，但计入账户资金变化
String ADJUSTMENT = "status='NORMAL' AND exclude_from_stats=1";   // 余额调整：同上
```

**为什么不把它们拼进 SQL**：安全基线要求 SQL 字面量必须是完整常量、不得在运行期拼装
（`"... WHERE " + COUNTED + " AND ..."` 正是 SQL 注入的经典形态，安全扫描会在提交时直接拦下）。
因此生产 SQL 保留完整字面量，"口径唯一"改由构建期校验保证：

> **T-Arch-10**：每一条提到 `v_txn_detail` 且含 `SUM(` 的 SQL，都必须逐字包含上面三个片段之一。
> 唯一例外是账单列表页脚的合计（它刻意包含转账与余额调整，见 `StatsScope.LIST_FOOTER_METHOD`），
> 而且 `exclude_from_stats` 不得出现在 `ui/` 与 `service/`——口径不允许由页面或业务层自行拼装。

这样口径仍然只有一处定义（改口径 = 改 `StatsScope` + 改测试），同时报表 SQL 还能被全文搜索到完整语句。

**所有统计查询一律从视图 `v_txn_detail` 读取**：显示名与 `exclude_from_stats` 都在视图里拼好了，
统计查询因此不需要 JOIN，也就不会出现"同一个数在两条 SQL 里 JOIN 条件不同"这种最难查的偏差。

这是 INV-5 的落点：**转账与余额调整永远不会被算成收入/支出**。

---

## 9. 删除 / 作废规则总表

| 对象 | 默认行为 | 物理删除条件 | 备注 |
| --- | --- | --- | --- |
| 账单 txn | **作废**（保留全部原值 + 原因 + 作废时间） | **永不**（数据库触发器禁止 DELETE） | 作废后不计入余额与统计，可在筛选"已作废"中找回 |
| 账户 account | 停用（`INACTIVE`），保留历史 | 仅当：无任何账单引用 且 初始余额 = 0 且 余额 = 0 | 停用账户不可用于新账单；账户详情仍可查看 |
| 分类 category | 停用（`INACTIVE`），保留历史统计 | 仅当：无任何账单引用 且 无子分类 且 非系统分类 | 停用后新账单不可选；历史统计不受影响 |
| 成员 member | 停用 | 仅当：无任何账单引用 且 非默认成员 | 同上 |
| 预算 budget | 停用或删除 | 可删除（预算不构成财务事实，且参与统计的方式是"读取时计算"） | 删除记 audit_log |
| 固定账单规则 | 暂停（`PAUSED`）或结束（`ENDED`） | 可删除，前提是已生成的 occurrence 一并处理（保留为 SKIPPED 以留痕） | 删除记 audit_log |
| 备份文件 | 按保留策略自动清理 | 仅清理 `AUTO_DAY`/`AUTO_STARTUP` 类型、且非最近 N 份、且路径校验通过 | 见 §12.4 |
| 审计日志 | 保留全部 | 手动清理需二次确认 + 预快照 | 家庭规模下增长速度极慢（每年数万行以内） |

**统一原则**：凡是"发生过的事"，一律停用/作废 + 留痕；只有"从未被引用且不构成事实"的配置类对象才允许物理删除。

---

## 10. 防呆规则清单

完整清单（40+ 条，编号 `G-01`…，每条都有对应测试用例）见 **[SAFETY_RULES.md](SAFETY_RULES.md) §2**。此处仅列结构分组：

| 分组 | 内容 | 编号区间 |
| --- | --- | --- |
| 金额防呆 | 精度、上限、非法字符、粘贴、千分位、禁止静默舍入 | G-01～G-06 |
| 重复与并发防呆 | submitToken 幂等、防重复点击、重复账单检测、导入重复、异常金额确认 | G-07～G-11 |
| 时间防呆 | 未来/远古日期确认、精度与格式统一、系统时间被改检测 | G-12～G-14 |
| 余额与账户防呆 | 余额不可直接编辑、初始余额限制、余额转负确认、一致性检测与修复、变更唯一入口 | G-15～G-19 |
| 删除与引用保护 | 作废替代删除、作废需原因、分类/账户/成员引用检查、系统对象保护、保底结构 | G-20～G-27 |
| 事务与批量防呆 | 转账原子、修改原子、导入原子、批量影响面确认 | G-28～G-31 |
| 备份与恢复防呆 | 危险操作前快照、恢复三重保护、清理六重条件、备份校验、异常不静默 | G-32～G-36 |
| 运行环境防呆 | 单实例锁、云同步目录警告、只读目录回退、磁盘空间、拒绝降级 | G-37～G-41 |
| 交互防呆 | 未保存提示、危险按钮区分、禁止弹窗轰炸、错误文案、长度限制、键盘可用 | G-42～G-48 |

---

## 11. 异常场景清单

完整清单（30+ 条，编号 `E-01`…，每条含"预期行为 + 用户可见文案 + 日志要求"）见 **[SAFETY_RULES.md](SAFETY_RULES.md) §3**。分组：

| 分组 | 代表场景 |
| --- | --- |
| 输入异常 | 空金额、0/负金额、超大金额、三位小数、非法字符、超长备注、不存在的账户/停用分类 |
| 时间异常 | 2099 年、1900 年、非法日期格式、系统时间被改早/改晚 |
| 并发/重复 | 双击保存、键盘回车连击、重复账单、批量操作期间重复触发 |
| 数据库异常 | 文件被占用/只读/被外部删除/损坏、WAL 残留、磁盘写满、`SQLITE_BUSY` 超时 |
| 文件与导入 | 错误文件类型、加密 xlsx、超大文件、GBK/BOM 编码、表头不匹配、公式单元格、合并单元格、日期为文本、金额为文本 |
| 环境异常 | 双实例、数据目录在 OneDrive/网络盘、路径含中文与空格、系统休眠唤醒、杀毒软件锁文件 |
| 崩溃 | 保存中/转账中/导入中/恢复中/备份中进程被杀（真正 fork JVM 验证，见 TEST_PLAN §4.5） |

---

## 12. 数据备份与恢复方案

### 12.1 备份类型

| 类型 | 触发时机 | 命名 | 保留策略 |
| --- | --- | --- | --- |
| `AUTO_DAILY` | 每天首次启动（当天无自动备份时） | `backup_2026-09-23_103000_AUTO_DAILY.db` | 保留最近 **30** 份，超出的从最旧开始删 |
| `AUTO_STARTUP` | 启动时若距上次备份 > 24h（与 AUTO_DAILY 合并去重，不重复备份） | `..._AUTO_STARTUP.db` | 同 AUTO_DAILY |
| `PRE_OPERATION` | 危险操作**之前**：批量作废/批量修改、导入、数据修复、余额重算、分类批量停用 | `..._PRE_IMPORT.db` / `_PRE_BATCH.db` | 保留最近 20 份 |
| `PRE_RESTORE` | 恢复数据库**之前**（当前库快照） | `..._PRE_RESTORE.db` | 保留最近 10 份 |
| `PRE_MIGRATION` | schema 升级之前 | `..._PRE_MIGRATION_v1_to_v2.db` | **永不自动删除** |
| `MANUAL` | 用户点「立即备份」（可填备注） | `..._MANUAL.db` | **永不自动删除** |

### 12.2 备份实现（一致性保证）

```
1. 校验目标路径可写、剩余磁盘空间 ≥ 数据库大小 × 3（不足则明确报错，不半途失败）
2. PRAGMA wal_checkpoint(TRUNCATE)   // 把 WAL 内容落回主库，便于单文件快照
3. VACUUM INTO 'backup/...db'        // SQLite 原生一致性快照，产生已整理的单文件副本
   （VACUUM INTO 无需长时间持锁，且产物就是干净可用的完整数据库）
4. 校验：以只读方式打开副本 → PRAGMA quick_check → 读取 schema_version 与关键表行数
5. 写入 backup_record（大小、SHA-256、schema 版本、app 版本、账单行数、integrity_ok=1）
6. 写入 audit_log（BACKUP_CREATE）与 logs/application.log
7. 若任一步失败：删除残留半成品文件 → 记录 result=FAILURE → 向用户明确报错并保留原因
```

> 校验步骤（第 4 步）是"备份不可用"这类灾难的唯一防线：**没有通过校验的备份不允许被标记为 VALID，也会出现在"恢复"列表里被标红禁止选择。**

### 12.3 恢复流程

```
选择备份（列表显示：时间、大小、类型、schema 版本、账单行数、校验状态）
   ↓ 校验状态必须为 VALID（否则按钮禁用并说明原因）
强确认对话框：显示"当前数据将被替换" + 影响（当前 X 笔账单 / Y 个账户）
             + 需在输入框手动输入「恢复」二字才能启用确认按钮
   ↓
1) 对当前数据库做 PRE_RESTORE 快照（失败则中止恢复）
2) 关闭所有数据库连接（等待活动事务结束；有长任务则先中止并提示）
3) 将当前 data/billing.db 重命名为 billing.db.replaced_<时间戳>（不删除）
4) 复制备份文件 → data/billing.db；删除残留 billing.db-wal / -shm
5) 以只读验证新库（quick_check + schema_version + 记账表可读）
6) 重新打开连接；若 schema 较旧 → 走 migration（并有 PRE_MIGRATION 备份）
7) 重算全部账户余额校验（§7.3）
   ├─ 全部一致 → 成功，Toast + audit_log(RESTORE, SUCCESS)
   └─ 不一致或任一步失败 → 自动回滚：把 .replaced_<ts> 改回 billing.db，重新打开，
        报告"恢复失败，已回到操作前的数据状态"（不可回滚时给出人工恢复指引与该文件路径）
8) 可选：保留 .replaced_ 文件 7 天后清理（仅当恢复被确认成功）
```

### 12.4 清理策略（安全约束）

自动清理只删除同时满足以下**全部**条件的文件：

1. `backup_record.backup_type ∈ {AUTO_DAILY, AUTO_STARTUP}`；
2. 不在"最近 N 份"内（N：自动 30 / 预操作 20 / 预恢复 10）；
3. 文件名匹配 `backup_\d{4}-\d{2}-\d{2}_\d{6}_(AUTO_DAILY|AUTO_STARTUP)\.db`；
4. 文件绝对路径的父目录 == 配置的备份目录（`canonical path` 比较，防止符号链接/相对路径跳出）；
5. **不等于**当前正在使用的数据库文件路径；
6. 不是最近一次成功备份、也不是正在被恢复使用的文件。

删除前记录 audit_log（BACKUP_DELETE，含文件名与原因），删除失败仅告警不阻断。孤儿文件（目录里有、`backup_record` 里没有）**只展示不删除**，由用户在数据安全中心手动处理。

### 12.5 数据安全中心的"立即备份"与"导出全部数据"

- **立即备份**：§12.2 全流程，进度条 + 结果 Toast（含文件路径与"打开目录"按钮）。
- **导出全部数据**：导出为 Excel 多 Sheet（账单/账户/分类/成员/预算/固定账单/审计日志摘要）到 `export/Billing_全量导出_<时间戳>.xlsx`，仅读取，不改变数据库。用于"换电脑/手工核对/交付给家人"。

---

## 13. SQLite 设计方案

### 13.1 每个连接必须设置的 PRAGMA（在 `ConnectionManager` 中集中、强制、不可绕过）

| PRAGMA | 值 | 理由 |
| --- | --- | --- |
| `journal_mode` | `WAL` | 读写并发、崩溃恢复能力远优于 DELETE 模式 |
| `synchronous` | `FULL` | 家庭应用写入频率低，用性能换"断电后已提交数据不丢"。这是 §1.3 优先级顺序的直接体现 |
| `foreign_keys` | `ON` | **SQLite 默认关闭，必须每连接开启**；否则全部外键约束形同虚设（INV-1 的数据库层保障） |
| `busy_timeout` | `5000` | 避免瞬时锁冲突直接抛错；超过 5 秒则明确报"数据库忙，请稍后重试" |
| `recursive_triggers` | `OFF` | 保持触发器行为可预测 |
| `trusted_schema` | `OFF`（SQLite 3.31+ 默认） | 防御恶意 schema 对象 |
| `temp_store` | `MEMORY` | 临时排序/聚合走内存 |
| `cache_size` | `-8000`（约 8MB） | 家庭规模足够，避免占内存 |
| `mmap_size` | 0（不启用） | 内存映射在断电/网络盘场景下反而增加风险，收益极小 |
| 事务模式 | `SQLiteConfig.TransactionMode.IMMEDIATE` | 写事务直接以 `BEGIN IMMEDIATE` 开始，避免"延迟事务中途升级为写锁"导致的 `SQLITE_BUSY` 死锁 |

jdbc 连接串示例：`jdbc:sqlite:<dataDir>/billing.db?journal_mode=WAL&synchronous=FULL&foreign_keys=ON&busy_timeout=5000`

### 13.2 连接模型（不引入连接池）

| 用途 | 模型 |
| --- | --- |
| 写操作 | **唯一的写连接**，由 `TxManager` 持有，配公平 `ReentrantLock` 串行化所有写事务 |
| 读操作 | 每次操作 `DriverManager.getConnection` 打开 → 用完立即关闭（WAL 下读不阻塞写），或复用线程本地读连接。**读连接数量上限 4**，防止后台任务风暴 |
| 长任务（导入/导出/备份/恢复） | 自己管理连接并在结束时关闭；恢复流程会先要求所有连接关闭后换库 |
| 关闭 | `try-with-resources` 强制；`TxManager` 在 JVM shutdown hook 中做 `wal_checkpoint(TRUNCATE)` |

为什么不使用连接池：SQLite 的并发瓶颈是"写者唯一"这一物理事实，连接池无法增加写并发，只会增加"多个连接同时想写"的概率与 `SQLITE_BUSY` 的调试难度。

### 13.3 事务边界

- **只有 Service 层能开启事务**（通过 `TxManager.runInTransaction(...)`）。
- 嵌套调用不会开启新事务：`TxManager` 用 `ThreadLocal` 检测已在事务中则直接复用（避免 SQLite 不支持真正嵌套事务的问题）。
- 事务内**禁止**任何可能阻塞的用户交互（弹窗、等待输入）——所有需要的用户决策必须在事务开始**之前**完成。这是防"事务长时间占用导致 WAL 膨胀/锁等待"的硬规则。
- 事务方法不得捕获异常后继续提交；异常一律抛出 → `TxManager` 统一 `ROLLBACK`。

### 13.4 数据库层约束与触发器（第三层保护）

除每张表的 `NOT NULL` / `UNIQUE` / `CHECK` / `FOREIGN KEY`（见 [DATABASE_DESIGN.md](DATABASE_DESIGN.md) §3）外，另加以下触发器：

| 触发器 | 作用 | 保护的规则 |
| --- | --- | --- |
| `trg_txn_no_delete`（BEFORE DELETE ON txn） | `RAISE(ABORT,'财务记录禁止物理删除')` | INV-3 / G-20 |
| `trg_txn_category_type_insert` / `trg_txn_category_type_update` | 校验账单类型与分类类型一致（`INCOME`↔`INCOME`） | §8.2 / BR-207 |
| `trg_txn_void_immutable`（BEFORE UPDATE ON txn） | 已作废账单的财务字段不可修改 | BR-311 |
| `trg_category_check_insert` / `trg_category_check_update` | 分类最多两级；子分类类型必须与父分类一致 | BR-501 / BR-502 |
| `trg_account_keep_one_active`（BEFORE UPDATE OF status ON account） | 不允许把最后一个启用账户停用 | G-27 |
| `trg_account_no_delete`（BEFORE DELETE ON account） | 有账单引用的账户禁止物理删除（**必须用 `OLD.id`**） | G-23 |

> 触发器名称与 SQL 以 [DATABASE_DESIGN.md](DATABASE_DESIGN.md) §3.1 为准（本文仅作索引）。

> 维护口子：数据修复流程如需绕过（例如未来新增的维护工具），必须在显式维护事务中 `DROP TRIGGER` → 操作 → 重建 → 记录 audit_log + 预快照。不允许在业务代码里绕过。

### 13.5 完整性检查（三个层次）

| 层次 | 时机 | 手段 | 失败处理 |
| --- | --- | --- | --- |
| 快速 | 每次启动 | `PRAGMA quick_check` | 弹安全对话框，引导备份/恢复/检查/退出（G-39/E-13） |
| 标准 | 数据安全中心手动 | `PRAGMA integrity_check` + `foreign_key_check` | 列出问题清单与建议动作 |
| 业务 | 启动后台 & 手动 | ① `balance_minor` vs `v_account_ledger_balance` 差异；② 孤儿外键；③ `VOID` 账单余额效应残留；④ occurrence/txn 重复关联 | 生成"数据体检报告"，可一键以流水重算余额（需确认，带预快照） |

### 13.6 时间与金额的存储约定（全库统一）

| 数据 | 类型 | 格式 | 备注 |
| --- | --- | --- | --- |
| 金额 | `INTEGER`（单位：分） | 字段名统一以 `_minor` 结尾 | 加法/求和完全精确；上限 9,999,999,999 分（≈¥9,999 万/笔） |
| 时间戳 | `TEXT` | `yyyy-MM-dd HH:mm:ss`（本地时间，秒精度） | 字典序即时间序，可直接比较与索引；家庭单机单时区场景最直观 |
| 日期 | `TEXT` | `yyyy-MM-dd` | 预算周期、固定账单到期日 |
| 月份键 | `TEXT` | `yyyy-MM`（年键 `yyyy`） | 预算 `period_key` |
| 布尔 | `INTEGER` | 0/1 + `CHECK (x IN (0,1))` | SQLite 无 bool |

**时区约束（明确文档化）**：程序不处理跨时区场景；数据以创建机器的本地时间存储。若用户跨时区搬移数据，历史时间显示仍为原本地时间（符合"家庭账本"的直觉）。

### 13.7 SQL 安全规范（不可协商）

1. **所有**外部输入（用户输入、导入文件内容、查询条件）进入 SQL 必须走 `PreparedStatement` 参数绑定；禁止任何形式的字符串拼接/`String.format`/`+` 组装条件值。
2. 无法参数化的部分（排序字段、排序方向、分组粒度）必须通过**枚举白名单映射**到固定 SQL 片段，禁止直接把用户字符串拼进 SQL。
   ```java
   // 正确示例
   String orderBy = switch (query.sortField()) {
       case TIME   -> "t.txn_time";
       case AMOUNT -> "t.amount_minor";
       ...
   } + (query.sortDesc() ? " DESC" : " ASC");
   // 错误示例（禁止出现）：" ORDER BY " + userInput
   ```
3. LIKE 查询必须转义 `%` `_` `\` 并显式指定 `ESCAPE '\'`。
4. 解析不可信 XML（xlsx 内部即 XML）时使用 POI 的安全默认配置：不解析外部实体（DTD/外部引用一律不启用）。禁止对上传的 OOXML 启用任何 XXE 相关特性。
5. 只读查询（报表/导出）在只读连接或只读事务中进行，绝不在只读路径上写库（包括写"缓存表"）。

---

## 14. JavaFX 项目目录结构

```
billing/
├── pom.xml
├── docs/                                  ← 本设计文档集
│   ├── DESIGN.md  DATABASE_DESIGN.md  BUSINESS_RULES.md  SAFETY_RULES.md
│   ├── TEST_PLAN.md  PROJECT_STATUS.md  TODO.md  CHANGELOG.md
├── src/
│   ├── main/
│   │   ├── java/com/billing/
│   │   │   ├── Launcher.java              ← main()，jpackage 的入口类（不含 JavaFX 代码，便于非模块化启动）
│   │   │   ├── BillingApplication.java    ← JavaFX Application，负责窗口装配
│   │   │   ├── app/                       ← 启动与装配
│   │   │   │   ├── AppContext.java        依赖装配（唯一装配点）
│   │   │   │   ├── AppPaths.java          数据/备份/日志/导出目录解析与可写检测
│   │   │   │   ├── AppConfig.java         config/app.properties 读取
│   │   │   │   ├── AppVersion.java        版本与 schema 版本
│   │   │   │   ├── SingleInstanceLock.java
│   │   │   │   └── Lifecycle.java         启动/关闭编排（§6.9 / §6.10）
│   │   │   ├── domain/                    ← 纯领域模型（无依赖）
│   │   │   │   ├── Money.java             BigDecimal 金额值对象（唯一金额类型）
│   │   │   │   ├── Txn.java  Account.java  Category.java  Member.java
│   │   │   │   ├── Budget.java  RecurringRule.java  RecurringOccurrence.java
│   │   │   │   ├── TxnType.java  TxnStatus.java  AccountType.java  CategoryStatus.java
│   │   │   │   ├── BalanceEffect.java     账户余额效应（record）
│   │   │   │   ├── LedgerEffects.java     effects(txn) 唯一实现（§7.2）
│   │   │   │   ├── TxnQuery.java          查询条件对象（含排序白名单）
│   │   │   │   └── PageResult.java        分页结果
│   │   │   ├── repository/                ← 唯一允许写 SQL 的层
│   │   │   │   ├── AccountRepository.java  CategoryRepository.java  MemberRepository.java
│   │   │   │   ├── TxnRepository.java      BudgetRepository.java
│   │   │   │   ├── RecurringRuleRepository.java  RecurringOccurrenceRepository.java
│   │   │   │   ├── AuditLogRepository.java  BackupRecordRepository.java
│   │   │   │   ├── ImportBatchRepository.java  ImportProfileRepository.java
│   │   │   │   ├── SettingRepository.java  SchemaVersionRepository.java
│   │   │   │   ├── mapper/RowMappers.java
│   │   │   │   └── StatsQueries.java      报表/统计聚合 SQL（引用 StatsScope 常量）
│   │   │   ├── service/                   ← 唯一允许开启事务的层
│   │   │   │   ├── TransactionService.java   记账/转账/修改/作废/查询/重复检测
│   │   │   │   ├── AccountService.java       账户 CRUD/停用/余额调整/余额分解/校验修复
│   │   │   │   ├── CategoryService.java      分类树/停用/恢复/名称解析
│   │   │   │   ├── MemberService.java
│   │   │   │   ├── BudgetService.java        预算设置与使用率计算
│   │   │   │   ├── RecurringService.java     规则维护/生成草稿/确认入账/跳过
│   │   │   │   ├── DashboardService.java     总览聚合
│   │   │   │   ├── ReportService.java        月度/分类/趋势/年度/账户报表
│   │   │   │   ├── ImportService.java        解析→校验→预览→导入→撤销批次
│   │   │   │   ├── ExportService.java        导出 xlsx/csv/全量
│   │   │   │   ├── BackupService.java  RestoreService.java  DbMaintenanceService.java
│   │   │   │   ├── AuditService.java         审计写入与查询
│   │   │   │   ├── SettingService.java
│   │   │   │   └── validation/               各表单/命令的校验器与 ValidationResult
│   │   │   ├── db/                        ← 数据库基础设施
│   │   │   │   ├── ConnectionManager.java    PRAGMA/连接获取/关闭
│   │   │   │   ├── TxManager.java            事务模板（IMMEDIATE/复用/回滚）
│   │   │   │   ├── Migrator.java             schema_version 检测与迁移执行
│   │   │   │   ├── IntegrityChecker.java     quick_check/integrity_check/业务体检
│   │   │   │   └── DbException.java
│   │   │   ├── importer/                  ← 导入
│   │   │   │   ├── ImportFileReader.java     xlsx/xls/csv 读取 + 编码/分隔符探测
│   │   │   │   ├── ImportValidator.java      逐行校验与错误归集
│   │   │   │   ├── ImportPreview.java        预览模型（有效/警告/错误）
│   │   │   │   └── ColumnMapping.java        列映射 + 配置档案
│   │   │   ├── exporter/
│   │   │   ├── backup/
│   │   │   │   ├── BackupManager.java  BackupRetention.java  BackupVerifier.java
│   │   │   ├── infra/                     ← 通用设施
│   │   │   │   ├── Logging.java  AuditEvents.java  ErrorCodes.java  AppException.java
│   │   │   │   ├── Messages.java             全部中文文案常量（V1 无多语言机制）
│   │   │   │   ├── Toasts.java  Dialogs.java  Formatters.java  StatsScope.java
│   │   │   │   ├── Json.java (Jackson 封装)  CsvWriter.java
│   │   │   │   └── Threads.java (后台任务包装/UI 线程切换)
│   │   │   ├── ui/
│   │   │   │   ├── shell/ (主窗口、导航、顶栏、状态栏、Toast 层)
│   │   │   │   ├── dashboard/  txn/  account/  category/  member/
│   │   │   │   ├── budget/  recurring/  report/  importexport/  security/  settings/
│   │   │   │   ├── control/ (MoneyField、CategoryPicker、AccountPicker、DatePicker 扩展、
│   │   │   │   │            ProgressOverlay、AmountLabel、EmptyState)
│   │   │   │   └── viewmodel/ (页面状态对象，隔离 Controller 与领域模型)
│   │   │   └── util/
│   │   └── resources/
│   │       ├── fxml/            *.fxml（每个页面一个）
│   │       ├── css/             base.css  theme-light.css  theme-dark.css
│   │       ├── icons/           *.png / *.ico
│   │       ├── db/migration/    V1__init.sql  V2__xxx.sql ...
│   │       ├── db/seed/         V1__seed_categories.sql
│   │       ├── logback.xml
│   │       └── i18n/            （V1 不建立多语言机制；中文文案集中在 infra/Messages.java）
│   └── test/java/com/billing/
│       ├── domain/  repository/  service/  backup/  importer/  consistency/  arch/
│       └── support/ (TempDb、TestDataFactory、FailingRepository 装饰器)
├── tools/
│   ├── build-exe.sh / build-exe.ps1        ← 阶段 17 打包脚本（含 jpackage 绝对路径探测）
│   └── billing-cli.sh                      ← 无 UI 诊断入口（initdb/check/backup/stats）
└── dist/                                    ← 打包产物（不纳入版本管理）
```

**关于 `Launcher` 与 `BillingApplication` 分离**：`main()` 放在不继承 `javafx.application.Application` 的类里，可以避免"JavaFX runtime components are missing"这类非模块化启动的经典问题，也让 jpackage 的 `--main-class` 配置更稳。

**关于资源路径**：FXML/CSS 使用 `getClass().getResource("/fxml/xxx.fxml")` 的绝对路径形式，避免包路径重构时全面失联。

---

## 15. Service / Repository 设计

### 15.1 核心接口约定

```java
// 所有 Service 的公共约定
- 方法参数与返回值只使用领域模型 / DTO，不暴露 ResultSet、Connection
- 校验失败抛 ValidationException(fieldErrors)，业务规则冲突抛 BusinessException(errorCode)
- 写方法内部通过 TxManager 开启事务；读方法不开事务
- 写方法的最后一个动作是写 audit_log（同事务）
```

### 15.2 关键 Service 方法签名

```java
public interface TransactionService {
    long createExpense(ExpenseCommand cmd);                 // 支出
    long createIncome(IncomeCommand cmd);                   // 收入
    long createTransfer(TransferCommand cmd);               // 转账（内部两账户原子更新）
    void update(long txnId, TxnCommand cmd);                // 修改（旧效应→新效应差值）
    void voidTxn(long txnId, String reason);                // 作废（反向效应）
    Txn get(long txnId);
    PageResult<TxnView> query(TxnQuery query);              // 分页 + 排序白名单
    Money sum(TxnQuery query);                              // 当前筛选条件的合计
    DuplicateCheck checkDuplicate(TxnCommand cmd);          // 重复账单检测
    List<VoidSuggestion> voidReasonSuggestions();
}

public interface AccountService {
    long create(AccountCommand cmd);
    void update(long id, AccountCommand cmd);               // 含"有流水则禁止改初始余额"规则
    void deactivate(long id);  void activate(long id);
    void deleteIfEmpty(long id);                            // 仅空账户可硬删
    BalanceBreakdown breakdown(long accountId);             // 初始/收入/支出/转入/转出/调整 分解
    void adjustToActual(long accountId, Money actual, String remark);  // 余额调整（生成账单）
    List<BalanceDiscrepancy> verifyBalances();              // 校验
    int recalcBalances(List<Long> accountIds);              // 以流水重算（需确认 + 预快照）
}

public interface BudgetService {
    void setBudget(PeriodKey period, Long categoryId, Money amount, int warnPct, int alertPct);
    List<BudgetUsage> usages(PeriodKey period);             // 含 used/remaining/ratio/level
    BudgetLevel levelOf(Money used, Money budget);          // NORMAL/WARN/EXCEEDED/SEVERE
}

public interface RecurringService {
    long createRule(RecurringRuleCommand cmd);
    int generateDueDrafts(LocalDate today);                 // 幂等：UNIQUE(rule_id, due_date)
    List<RecurringOccurrence> pending();
    long confirm(long occurrenceId, Money actualAmount, LocalDateTime time, String remark);
    void skip(long occurrenceId, String reason);
}
```

### 15.3 Repository 契约

```java
public interface TxnRepository {
    long insert(Txn txn);                                   // 返回生成 id
    int update(Txn txn);
    int markVoid(long id, String reason, LocalDateTime voidedAt);   // 带 status='NORMAL' 条件
    Optional<Txn> findById(long id);
    List<TxnView> search(TxnQuery q, int offset, int limit);
    int count(TxnQuery q);
    Money sumBy(TxnQuery q);
    List<DuplicateCandidate> findDuplicates(DuplicateProbe probe);
    List<Txn> findByImportBatch(long batchId);
    // 报表聚合
    List<CategoryAmount> sumByCategory(DateRange r, TxnType type);
    List<DayAmount> sumByDay(DateRange r);
    List<MonthAmount> sumByMonth(int year);
    List<AccountFlow> accountFlows(DateRange r);
}
```

**Repository 三条铁律**：① 只出现参数化 SQL；② 不做业务判断（判断在 Service）；③ 不开启事务（事务在 Service）。

### 15.4 异常与错误码

```java
public abstract class AppException extends RuntimeException {
    abstract ErrorCode code();          // 模块前缀 + 年份 + 序号，如 BILL-2026-000183
    abstract String userMessage();      // 已经"说人话"的文案，可直接展示
    abstract List<String> suggestions();// 建议动作
}
// 子类：ValidationException / BusinessException / DataAccessException / BackupException /
//       ImportException / MigrationException / IntegrityException
```

用户界面**永远不显示堆栈**。`ui` 层统一用 `ErrorDialogs.show(AppException)`：

```
操作失败

无法保存这笔账单。
数据没有被修改。

建议：请稍后重试；若反复出现，请到「数据安全」中执行数据库检查。

错误编号：BILL-2026-000183      [复制错误编号] [查看日志] [关闭]
```

错误码序号存储在 `app_setting`（键 `error.seq.<年份>`）并在写入错误日志的**同一事务**外独立递增（失败日志本身不能因为事务回滚而丢失）。

### 15.5 日志设计

| 文件 | 级别 | 内容 | 滚动 |
| --- | --- | --- | --- |
| `logs/application.log` | INFO+ | 启动/关闭、迁移、备份、导入导出、关键业务动作摘要 | 按天 + 10MB，保留 14 份 |
| `logs/error.log` | ERROR+ | 完整堆栈、错误编号、上下文（操作、输入摘要） | 按天 + 10MB，保留 30 份 |
| `logs/audit.log` | INFO | 审计事件的文本镜像（数据库 `audit_log` 是权威，本文件用于"数据库打不开时也能看"） | 按天，保留 90 份 |

日志中**禁止**输出无关用户隐私明细：审计的 before/after 只进数据库；日志文件只记录 `targetType/targetId/结果/错误码`，备注文本若必须出现则截断到 40 字符。

---

## 16. 开发阶段计划（17 阶段 + 每阶段验收门）

**强制规则**：每阶段完成必须通过"阶段门"（Gate）才能进入下一阶段。Gate 内容固定为：

```
① mvn -q clean verify 编译通过、单测全绿
② 该阶段新增功能的自动化测试覆盖（正常 + 异常）
③ 启动程序人工验证该阶段场景（若涉及 UI）
④ 检查 logs/ 无 ERROR 级异常堆栈
⑤ 检查 data/billing.db：PRAGMA quick_check + foreign_key_check 通过
⑥ 数据一致性核对（若涉及余额/统计：balance == 流水重算）
⑦ 回归：运行已有全部测试，确认未破坏既有功能
⑧ 更新 docs/PROJECT_STATUS.md、CHANGELOG.md、TODO.md
```

| 阶段 | 名称 | 主要产出 | 阶段门特别要求 |
| --- | --- | --- | --- |
| 1 | 需求与架构设计 | 本套 docs/（**当前阶段，待确认**） | 用户确认签字 |
| 2 | 项目骨架 | `pom.xml`、目录结构、`Launcher`/`BillingApplication`、空白主窗口、Logback、`AppPaths`/`AppConfig`、`SingleInstanceLock` | 能 `mvn javafx:run` 打开窗口；日志落盘；无网络代码 |
| 3 | 数据库层 | `ConnectionManager`（全部 PRAGMA）、`TxManager`、`Migrator`、`V1__init.sql`（本方案 §13 全量 DDL）、分类种子数据、`IntegrityChecker`、`tools` 诊断 CLI | 建库成功；`quick_check`/`foreign_key_check` 通过；触发器生效（尝试 DELETE txn 必须失败）；migration 幂等 |
| 4 | 领域模型 | `Money`（含全部边界测试）、枚举、`Txn/Account/Category/Member/Budget/Recurring*`、`LedgerEffects.effects()` | `Money` 测试覆盖 0 位/3 位小数/超上限/负值/格式化；`effects()` 三类型全覆盖测试 |
| 5 | Repository | 全部 Repository + RowMapper + `StatsQueries`，全部参数化 SQL | 每个 Repository 的 CRUD/分页/聚合测试；SQL 注入回归测试（含排序白名单） |
| 6 | Service（基础） | `AccountService`/`CategoryService`/`MemberService`/`SettingService`/`AuditService` | 名称唯一性、停用规则、系统分类保护、余额分解正确 |
| 7 | 核心记账 | `TransactionService`（支出/收入/转账/修改/作废）+ 余额效应落地 + 审计 | **转账原子性失败注入测试**；修改账单账户变更测试；作废反向效应测试；`balance == 重算` |
| 8 | 账户/分类 UI | P-08/09/10/11/12 + 控件库初版（MoneyField 等） | 手工走查 + 余额调整生成正确账单；停用账户不可选 |
| 9 | 账单 UI | P-03/04/05/06/07 + 重复检测与异常金额对话框 | 双击保存只产生一笔（含 `submitToken` 断言）；筛选/分页/合计正确 |
| 10 | 预算与固定账单 | `BudgetService`/`RecurringService` + P-13/14/15/16/17 | 预算阈值 80/100/120 正确；草稿生成幂等（重复运行不重复）；确认入账后余额正确 |
| 11 | 统计与 Dashboard | `DashboardService`/`ReportService` + P-02/18 | 所有报表口径引用 `StatsScope`；转账与余额调整不计入收支（专门断言） |
| 12 | 导入导出 | `importer`/`exporter` + P-19 + 导入档案 | 坏文件/编码/格式错误全部可读报错；导入单事务（中途失败零写入）；撤销批次 |
| 13 | 备份恢复 | `backup` 包 + P-20 + 保留策略 + 恢复回滚 | 恢复前快照；恢复失败自动回到操作前；清理不误删（含符号链接/路径校验测试） |
| 14 | 防呆与异常收敛 | 逐条落实 SAFETY_RULES 全部 G-xx / E-xx；统一错误对话框与错误码；Toast 体系 | 每条规则有对应测试或明确的人工验证记录；无任何堆栈外泄 |
| 15 | UI 优化 | 主题（浅/深）、空状态、加载态、快捷键、字号与大按钮、图表美化、无障碍走查 | 键盘全流程可完成记账；125%/150% 缩放不破版 |
| 16 | 测试强化 | 一致性模糊测试、崩溃（fork JVM 强杀）测试、架构约束测试、大数据量（10 万笔）性能测试 | 全部通过；性能：账单首屏 < 1s，月报表 < 500ms（10 万笔数据） |
| 17 | 打包与交付 | jpackage app-image、启动脚本、便携目录、迁移/升级演练、发布说明 | 在**无 JDK 的干净机器/账户**上双击 `Billing.exe` 可用；升级演练：替换程序目录后数据完好 |

**规模目标**：约 15,000～30,000 行 Java（含测试），13 张表，12 个模块，22 个页面。**不为凑行数制造垃圾代码**——若某模块自然收敛到更少代码，则保持更少。

---

## 17. 最终 EXE 打包方案

### 17.1 形态决策：便携目录（app-image），而非安装包

| 方案 | 可行性（本机实测） | 是否采用 |
| --- | --- | --- |
| `jpackage --type app-image` | 只需 JDK 自带 jpackage，**无需 WiX** | ✅ **采用** |
| `jpackage --type exe` / `--type msi`（安装向导） | 需要 WiX Toolset 3.x，本机未安装 | ❌ v1 不采用（若用户要求安装包，再引入 WiX） |

便携目录的额外好处正好命中需求："程序升级不覆盖用户数据库"——因为数据目录与程序目录同级且**升级时只替换程序部分**。

### 17.2 打包流程

```bash
# 1) 编译打包 + 依赖拷贝
mvn -q clean package
mvn -q dependency:copy-dependencies -DoutputDirectory=target/app

# 2) 用 jlink 生成精简运行时（含 JavaFX 模块，由 javafx-maven-plugin 提供）
mvn -q javafx:jlink           # 产出 target/image

# 3) jpackage 生成便携程序目录（注意：jpackage 不在 PATH，用绝对路径）
"$JAVA_HOME/bin/jpackage" \
  --type app-image \
  --name Billing \
  --app-version 1.0.0 \
  --input target/app \
  --main-jar billing-1.0.0.jar \
  --main-class com.billing.Launcher \
  --runtime-image target/image \
  --icon src/main/resources/icons/billing.ico \
  --vendor "Billing" \
  --description "家庭离线财务管理" \
  --java-options "-Xmx1g" \
  --java-options "-Dfile.encoding=UTF-8" \
  --java-options "-Duser.language=zh" \
  --dest dist
```

### 17.3 最终交付目录与数据目录解析

```
Billing/                        ← 整个目录可拷贝到任意 Windows 电脑（U 盘/移动硬盘皆可）
├── Billing.exe                 ← 双击即用，无需 JDK/Maven/MySQL/网络
├── app/                        ← 程序与全部依赖 jar（升级时整体替换）
├── runtime/                    ← 精简 JRE（升级时整体替换）
├── config/
│   └── app.properties          ← 数据目录覆盖、日志级别（首次运行自动生成注释模板）
├── data/
│   └── billing.db              ← 用户数据库（升级永不触碰）
├── backup/                     ← 备份（MANUAL 与 PRE_MIGRATION 永不自动清理）
├── export/                     ← 导出结果
├── logs/                       ← 三类日志
└── README.txt                  ← 数据位置、备份方法、换电脑迁移步骤、常见问题
```

> **关于 `lib/`**：`jpackage app-image` 的实际产物是 `Billing.exe` + `app/`（内含程序 jar 与全部依赖）+ `runtime/`，**不产出 `lib/` 目录**。依赖位于 `app/` 内，这是 jpackage 的既定布局，改动会破坏其启动发现机制，因此不改动。

**数据目录三级解析**（`AppPaths` 实现，优先保证"写不坏、找得到"）：

1. `config/app.properties` 中显式配置的 `data.dir`（用户/支持人员可指定到别处）；
2. `<exe 所在目录>/data` —— 若该目录**可写**（启动时实际写测试文件验证，而不只是判断文件属性）；
3. 回退 `%LOCALAPPDATA%\Billing\data` —— 当程序被放在 `C:\Program Files` 等只读位置时使用。

**若发生回退，必须显式提示用户（禁止静默切换）**：

```
⚠ 当前程序目录不可写

为保证数据正常保存，Billing 已自动将数据存储位置切换至：

C:\Users\xxx\AppData\Local\Billing\data

[查看数据位置]  [修改位置]
```

提示只出现一次（记入 `app_setting`），但状态栏的"数据位置"项**长期可见**，设置页也随时可查——用户任何时刻都能确切知道账本文件在哪里。

**设置 → 数据管理**（常驻面板）：

```
当前数据位置
D:\Billing\data                                        [数据目录]

数据库大小：24.6 MB   账单：12,847 笔   最后一次备份：今天 09:00
schema 版本：v1       WAL 大小：0 B

[打开数据目录]  [更改数据目录]  [立即备份]  [恢复数据]  [打开备份目录]
```

- 〔更改数据目录〕：选择新目录 → 校验可写 → **安全迁移**（`wal_checkpoint` → 复制数据库 → 校验副本可打开且行数一致 → 写入 `config/app.properties` → 提示"重启后生效，是否立即重启？"）→ **旧目录文件保留不删除**，由用户自行决定何时清理。
- 〔打开数据目录〕/〔打开备份目录〕：调系统文件管理器打开，只读操作。

**额外运行防护**：

- 若数据目录位于已知云同步目录（`OneDrive`、`Dropbox`、`Google Drive`、`坚果云`）或网络驱动器 → 启动时给出**强提醒**（SQLite + 云同步 = 文件损坏高风险），建议改用本地目录；允许继续但记入日志与状态栏。
- 启动时检查所在磁盘剩余空间（< 200MB 时警告，因为备份与 WAL 需要空间）。

### 17.4 升级与迁移演练（必须验证）

```
1) 用 v1.0 生成数据（含若干账单、备份）
2) 用 v1.1 程序目录替换 app/ + runtime/ + Billing.exe（不动 data/）
3) 启动 → 检测 schema_version → 自动 PRE_MIGRATION 备份 → 执行迁移 → 启动成功
4) 校验：账单笔数、账户余额、统计报表与升级前完全一致；audit_log 出现 MIGRATION 记录
5) 反向演练：把旧版程序目录换回来（模拟用户误操作），确认程序能识别"数据库版本高于程序版本"
   并明确拒绝启动（提示"请使用较新版本的 Billing"），**绝不允许降级写坏数据**
```

---

## 18. 关键设计决策汇总（请重点确认）

| # | 决策 | 选择 | 被否决的方案与理由 |
| --- | --- | --- | --- |
| D-1 | 金额存储 | 数据库存整数「分」（`INTEGER`），Java 用 `BigDecimal(scale=2)` | 存 `TEXT`（排序/求和需转换）、存 `REAL`（浮点误差，直接违反 INV-4） |
| D-2 | 转账数据模型 | **一行记录**（`account_id`=转出，`target_account_id`=转入） | 两行 + `transfer_group_id`（需要靠纪律保证原子性，存在半笔状态；修改/作废需处理两行一致性） |
| D-3 | 余额维护 | 事务内维护 `balance_minor` 缓存列 + 流水重算视图校验 + 可修复 | 纯实时计算（列表/总览性能随数据增长变差）、纯缓存（可能悄悄与流水不符） |
| D-4 | 余额调整实现 | 生成 `INCOME`/`EXPENSE` 账单 + 系统分类「余额调整」（`exclude_from_stats=1`） | 新增第 4 种 `txn_type=ADJUSTMENT`（触及所有统计 SQL，风险面大） |
| D-5 | 分类层级 | 最多两级，类型必须与父一致 | 无限层级（UI 与统计复杂度陡增，家庭场景无收益） |
| D-6 | 固定账单 | 到期只生成"待确认草稿"，人工确认才入账 | 自动入账（错误自动记账会污染账本且用户难发现） |
| D-7 | 连接池 | 不引入，用"单写连接 + 短读连接" | HikariCP（对 SQLite 无收益，增加 BUSY 风险） |
| D-8 | 参数化 SQL | 全部 `PreparedStatement`；排序/分组走枚举白名单 | 拼接 SQL（注入与错误风险，违反强制规范） |
| D-9 | 打包 | 便携目录 `app-image`（免 WiX） | 安装包 exe/msi（本机缺 WiX；且安装包更易误删数据目录） |
| D-10 | 数据加密 | v1 不加密 | SQLCipher（忘记密码 = 永久丢失全家账本，与"数据安全优先"冲突；若需要应作为 v2 显式开关功能） |
| D-11 | 标签/附件 | v1 不做，预留纯增量迁移路径 | v1 半成品（要么不好用，要么拖慢收尾） |
| D-12 | 日志与审计 | 审计权威在数据库（同事务写入）；日志文件只记 ID 与结果 | 两边都写全量（重复且日志里泄漏家庭消费明细） |

---

## 19. 关键决策确认结果（已冻结）

以下 6 项已于 **2026-09-23 经用户逐项确认**，并固化为 **[V1_FROZEN_SPEC.md](V1_FROZEN_SPEC.md)**（基线文档）：

| # | 决策 | 确认结果 | 补充要求 |
| --- | --- | --- | --- |
| 1 | 转账单行模型（D-2） | ✅ **必须采用** | 从数据模型层面消灭"半笔转账"错误状态，而非在 Service 里用 `if` 兜 |
| 2 | 金额存整数分（D-1） | ✅ **必须采用** | 元↔分转换只允许在 `Money` 与 `RowMappers` 两处，禁止各处自转 |
| 3 | 打包形态（D-9） | ✅ V1 采用便携目录 | 无需 WiX；升级时只替换程序部分，`data/` 永不触碰 |
| 4 | 数据目录策略 | ✅ 采用，**并增加明显提示** | 回退到 `%LOCALAPPDATA%` 时必须界面显式提示（禁止静默），并提供〔查看数据位置〕〔修改位置〕；设置页新增"数据管理"面板 |
| 5 | V1 不做标签/附件（D-11） | ✅ 暂不做 | 保留纯增量迁移扩展位（v2 新增表） |
| 6 | 中文 + 人民币单币种 | ✅ V1 冻结范围 | 不引入 locale / 多语言资源机制；文案集中在 `infra/Messages.java` |

**默认分类清单**（[DATABASE_DESIGN.md](DATABASE_DESIGN.md) §5.1/§5.2）保持设计稿内容，后续如需调整按变更控制流程处理。

### 19.1 新增的强制原则：不得擅自改动已验证的数据模型

用户明确要求（2026-09-23）：**不允许为了"代码更漂亮"擅自改变已经验证通过的数据模型。**

- 若想改动 `txn` / `account_id` / `target_account_id` / `amount_minor`，或想把 `INTEGER` 分改成 `DECIMAL`，或想把一行转账改成两行 —— **必须先停下来说明影响，默认不允许**；
- 完整流程与禁止清单见 [V1_FROZEN_SPEC.md](V1_FROZEN_SPEC.md) §3「变更控制流程」；
- 原因：数据模型已通过 30 项数据库拒绝测试与一致性测试（[DDL_VALIDATION_REPORT.md](DDL_VALIDATION_REPORT.md)）。这六项不变量与数据结构的价值，高于任何代码风格上的偏好。

---

## 20. 开发环境与工具链约束（实测得出，影响写法而非设计）

以下三条都是**实测发现**的硬约束，写在文档里是为了避免后来者"顺手优化"时踩坑。

### 20.1 sqlite-jdbc 的 `Statement.execute(String)` 一次只执行第一条语句

实测（sqlite-jdbc 3.53.4.0）：把 `CREATE TABLE p1 (...); CREATE TABLE p2 (...)` 作为**一个字符串**提交，
只有 `p1` 被创建，**没有任何异常**。因此：

- 迁移脚本绝不能整份一次性提交，必须逐条提交（`Migrator` 使用 JDBC 批量接口提交，见 §20.3）；
- 逐条提交就必须自己拆句，而触发器体内含分号 → `SqlScriptSplitter` 负责拆句；
- **拆句错误的表现是"静默只建出一部分对象"**，所以 `SqlScriptSplitterTest` 里的每条用例都带"后续语句"，
  用来捕捉"合并"错误；对真实脚本另有对象数量断言（13 表 / 29 索引 / 8 触发器 / 2 视图 / 66 条种子）。

拆句实现踩过的三个坑（都表现为静默少建对象，均已在代码注释中标注）：
1. 用"BEGIN/CASE 加深度"计数时，`BEGIN` 之后的**每个缩进空格**都会把同一关键字重复计数；
2. 视图中的 `CASE ... END)` 里 END 后面是右括号而非分号，深度永远回不到 0；
3. 字符串外的 `''`（空字符串字面量，如 `IFNULL(x, '')`）被误判为转义引号，导致其后所有分号被忽略。

最终采用**两条简单规则**（见 `SqlScriptSplitter` 类注释）：非触发器语句在"字符串与注释之外"的第一个分号结束；
触发器语句在遇到**顶格的 `END;` 行**时结束。该书写约定由测试对真实脚本逐条断言守住。

### 20.2 安全扫描策略对 SQL 写法的要求

本项目的开发环境会扫描候选代码并拦截"疑似动态 SQL"。实测被拦截的写法：
多行文本块、超长单行字面量（约 1000 字符）、任何**变量/方法参数/循环变量**转发进 `execute`/`prepareStatement`、
以三元表达式或字符串拼接构造 SQL。被接受的写法：**短单行字面量**与 **`PreparedStatement` + 参数绑定**。

对设计的影响：长 DDL（如 `txn` 表 25 字段 + 8 条 CHECK）无法以字面量写在 Java 里，
因此迁移脚本以**资源文件**形式存放、通过**内容指纹 + 语句类型白名单 + JDBC 批量接口**受控提交（见 §20.3）。
业务代码中的查询一律是就地短字面量 + 参数绑定：这既是策略要求，也是正确做法。

### 20.3 迁移脚本的提交方式（合规且可审计）

```
读取 classpath 资源 /db/migration/V1__init.sql
   ↓ 校验内容 SHA-256（钉在 Migrator.SCRIPTS 里，内容被改动立即拒绝）
   ↓ 拆句（SqlScriptSplitter）
   ↓ 逐条校验首关键字白名单（CREATE/ALTER/DROP/INSERT/UPDATE/DELETE/REPLACE/WITH/PRAGMA）
   ↓ 逐条 addBatch → 一次 executeBatch（在一个事务内）
   ↓ 记录 schema_version（含本次建成的结构指纹）
```
「内容指纹 + 关键字白名单」是纵深防御：即使脚本被替换，也只能执行 DDL/DML，无法执行
`ATTACH DATABASE` 这类会触碰其他文件的语句。修改脚本必须显式更新清单中的指纹（`MigratorTest` 会给出应填的值）。

### 20.4 打包工具链现状

- `jpackage.exe` 存在但**不在 PATH** → 打包脚本必须用 `%JAVA_HOME%\bin\jpackage` 绝对路径；
- **WiX 未安装** → `--type exe/msi` 不可用，故采用 `app-image` 便携目录（见 §17.1）。
