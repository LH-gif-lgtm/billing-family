# Billing 项目诊断报告

> 诊断日期：2026-10-09 ｜ 诊断范围：`pom.xml`、`src/main/java`（177 个类 / 30,517 行）、
> `src/test/java`（66 个类 / 16,567 行）、`docs/`（21 份 Markdown）、根目录工程配置
> 诊断方式：只读代码与文档，静态核对；**未修改任何代码**
> 诊断依据：每条结论都给出 `文件:行` 或可复现的统计命令

---

## 0. 总体判断

这是一个**工程质量显著高于一般个人项目**的代码库：分层清晰、约束可自动化验证、
有架构测试把"约定"变成"构建失败"、注释解释的是"为什么"而不是"做了什么"。
DDL 指印、余额单点推导、幂等令牌、恢复失败自动回滚等设计都做得很扎实。

因此本报告**不做笼统的褒贬**，只列可执行的问题。核心结论是两条：

1. **工程基建缺一环**：项目有 `.gitignore`，但没有 `.git`——30k 行代码、冻结 schema、
   自述的"变更控制流程"目前完全靠文档纪律兜底，没有任何机器可回滚的历史。
2. **架构上最大的体验风险**：界面层**没有任何异步**，所有耗时操作都在 JavaFX 应用线程执行，
   导致备份 / 体检 / 恢复 / 导入 / 大报表都会**冻结窗口**，且现有"加载遮罩"实际不生效。

---

## 1. 问题清单（按优先级）

### P0-1　项目未纳入版本控制

**现象**：根目录存在 `.gitignore`（写得很规范，已排除 `target/ dist/ data/ backup/ export/ logs/`），
但 `git rev-parse --is-inside-work-tree` 返回 `fatal: not a git repository`，且不存在 `.git` 目录。

**证据**：
```
ls -d .git            → No such file or directory
git rev-parse ...     → fatal: not a git repository
.gitignore            → 存在（第 1~42 行）
```

**影响**：
- 无法 `diff` / 回滚 / 分支实验；一次误改数据结构就不可逆。
- 项目自述的核心原则是"不得为了代码更漂亮擅自改动已验证的数据模型"（`V1_FROZEN_SPEC` §3）、
  "schema v1 全程未改动（指纹锁定）"——**这些承诺目前没有任何机械手段保障**，只能靠人不犯错。
- 20 份阶段性文档（PROJECT_STATUS / CHANGELOG / ACCEPTANCE）本质上是在**用文档手写 git 的职责**。

**优化方向**（不含代码改动）：
1. `git init` 并做首次提交，tag 标记当前状态为 `schema-v1` / `v2.0.0`（与 `AppVersion` 对齐）。
2. 把 `docs/` 的每份文档视为交付物一起入库，让"文档与代码同步演进"变成可 diff 的事实。
3. 补充 `.gitignore`：当前工具目录 `.commandcode/ .learnings/ .mimosa/ .rollback/` 未排除，
   建议一并加入；`.workbuddy/` 保留（项目记忆）。
4. 后续任何"变更控制"走分支 + PR 式自审，而不是改完再补文档。

---

### P0-2　界面层全同步：耗时操作会冻结窗口

**现象**：整个 `com.billing.ui` 包**没有任何 `javafx.concurrent`**（`Task` / `Service` / `Executor`），
唯一的并发原语是 3 处仅用于"请求焦点"的 `Platform.runLater`。

**证据**：
```
grep -rn "javafx.concurrent" src/main/java     → 空
grep -rn "Task<|Service<|Executor|Thread" ui/  → 仅 3 处 Platform.runLater(requestFocus)
DataSafetyController.onShow()      : 127-136   ← 同步 reload
DataSafetyController.runAction()   : 284-294   ← 同步执行 action.get()
DataSafetyController.restoreSelected() : 209-237 ← 同步恢复
```

**会冻结窗口的具体操作**（都在应用线程上跑）：
| 操作 | 位置 | 大致耗时来源 |
| --- | --- | --- |
| 立即备份 / 每日备份 | `BackupService` | `VACUUM INTO` + SHA-256 + 独立连接校验 + 行数统计 |
| 体检（逐份校验） | `DataSafetyViewModel::verifyAll` | 逐个打开备份库执行 `quick_check` |
| 恢复 / 回滚 | `RestoreService` | 关连接 → 改名 → 复制 → 校验 → 写记录 |
| 导入 Excel/CSV | `ImportService`（单事务） | 解析 + 逐行校验 + 单事务写入 |
| 财务分析 / 总览 | `ReportService` / `DashboardService` | 10 万行下的聚合与导出（自测 4.3s） |

**影响**：用户看到的是"点一下卡住几秒到十几秒"，且期间无任何反馈——因为下一个问题。

**优化方向**：
- 引入**单线程后台执行器**（`Executors.newSingleThreadExecutor` + JavaFX `Task`）。
  写路径天然安全：`TxManager.inTransaction` 已经用**公平锁**串行化所有写事务（`TxManager:33,43`），
  从后台线程调用不需要改 Service 层，只需在完成回调里 `Platform.runLater` 更新 UI。
- 原则：**事务内不弹窗**（`TxManager` 类注释已写明这条硬规则），把它作为"哪些逻辑必须在线程外"的边界。
- 给耗时操作加取消能力（`Task.cancel`），尤其是导入与体检。

---

### P0-3　"加载遮罩"实际不会显示

**现象**：`loading.set(true)` → 同步执行 → `loading.set(false)` 全部发生在**同一个渲染脉冲**内，
JavaFX 来不及重绘，遮罩从未真正出现在屏幕上。

**证据**：`DataSafetyController.java:127-136`
```java
public void onShow() {
    loading.set(true);
    try { viewModel.reload(); }        // 同步阻塞，占满当前 FX 脉冲
    catch (...) { ... }
    finally { loading.set(false); }    // 遮罩还没画出来就被关掉
}
```
绑定见同文件 `:94-95`（`loadingOverlay.visibleProperty().bind(loading)`）。

**影响**：`loadingOverlay` 的 FXML 与绑定代码是"看起来有反馈、实际没有"，比没有更误导。

**优化方向**：与 P0-2 一并解决——遮罩应该在**后台任务启动前**显示、在 `Task.setOnSucceeded`
里隐藏；若暂不做异步，至少把 `set(false)` 放进 `Platform.runLater`，让遮罩有机会渲染一帧。

---

### P1-1　文档与代码口径漂移（用户可见文档尤其明显）

**现象**：同一条信息在不同文档里数字不一致，且**面向用户的 README 用的是旧数字**。

**证据**：
| 指标 | 文档声称 | 实测 |
| --- | --- | --- |
| 测试总数 | README `:68,:119` = **483**；ACCEPTANCE `:122,:186,:187` = **483**；PROJECT_STATUS `:15,:19` = **567** | 二者互相矛盾 |
| main 代码行 | README `:69` = 约 **28,000** | **30,517** |
| test 代码行 | README `:69` = 约 **11,600** | **16,567** |
| 文档份数 | README `:69` = **14 份** | `docs/*.md` = **21** |
| main 类数 | PROJECT_STATUS `:15` = 175 | **177** |

**影响**：README 是用户/评审的第一入口，483 vs 567 的差异会直接动摇"工程质量"的可信度；
PROJECT_STATUS 内部也不自洽（`:19` 说 567，`:160` 阶段 16 说 483）。

**优化方向**：把"测试数量、代码行数、文档数"改为**构建时生成的单一事实来源**
（例如 surefire 报告数 + 一行脚本产出），README 只引用不再手写；或至少统一一次口径并写入 CHANGELOG。

---

### P1-2　"短读连接"设计名实不符

**现象**：`ConnectionManager` 的类注释（`:15-21`）声明模型是"唯一写连接 + 每次操作新建短读连接"，
并提供了 `newReadConnection()`（`:222`）。但该方法的调用点**全项目仅 2 处**，
而统计聚合（`StatsQueries`）走的是**写连接**。

**证据**：
```
grep -rn "newReadConnection" src/main  → 2 处
StatsQueries.sumIncomeByAccount : 236   → connections.writeConnection().prepareStatement(...)
```
也就是说，报表/总览这些**只读聚合**实际占用了唯一写连接。

**影响**：
- 单线程 UI 下暂无并发问题，因此不是 bug；但**一旦按 P0-2 引入后台线程**，
  长报表查询会与"记一笔"的写事务争抢同一连接（虽然 `TxManager` 锁能兜住，但读也会排在写锁后面）。
- 文档与实现不一致，会让后来维护者按错误的心智模型改代码。

**优化方向**：二选一并保持一致——要么让统计分析真正使用 `newReadConnection()`（WAL 下读不阻塞写，
这正是文档承诺的收益），要么修正文档，承认"读也走写连接、靠单线程 + 锁串行"。

---

### P1-3　`PRAGMA synchronous = FULL` 的耐久性/延迟取舍值得复核

**现象**：连接对每条连接施加 `journal_mode=WAL` + `synchronous=FULL`（`ConnectionManager:153-154`），
即**每次事务提交都 fsync**。

**影响**：这是"最保守的耐久性"设置。代价是写入延迟显著升高——记账是高频小事务，
每笔一次 fsync 在机械盘/云盘目录下可能达数十毫秒。
WAL 模式下业界常用 `synchronous=NORMAL`（崩溃不会损坏数据库，最多丢最近几个事务）。

**优化方向**（属**取舍复核**，非缺陷）：
- 项目定位是"家庭离线记账 + 每日自动备份 + 危险操作前快照"，丢最后几个事务的风险已被备份层大幅对冲。
- 建议做一次实测对比（现有 `Perf` 测试框架可直接复用）：若写延迟收益明显，
  可评估在**保留每日备份**的前提下放宽到 `NORMAL`；若确认要最强耐久性，则在 `DESIGN.md` 里把
  "为什么明知影响性能也要 FULL"写成显式决策记录，避免后来人被误以为遗漏。

---

### P1-4　Excel 导入整表载入内存

**现象**：`ExcelParser` 用 `WorkbookFactory.create` 打开后 `readRecords()` 把整个工作表读成
`List<List<String>>`。

**证据**：`ExcelParser.java:65,71,106-112`

**影响**：家庭账本通常几百到几千行，可接受；但 `.xlsx` 的内存占用与行数线性相关，
银行导出的长流水或误选大文件时会有明显内存峰值。

**优化方向**：若希望覆盖更大文件，POI 的 `XSSFReader + SheetContentsHandler`（SAX 事件模式）
可流式读取，只保留当前行。属**可选增强**，优先级取决于用户实际导入规模。

---

### P2-1　若干类已接近维护上限

**实测最大的 main 类**（行数）：
```
824  repository/TxnRepository.java
802  service/TransactionService.java
713  service/ImportService.java
667  service/RecurringService.java
565  backup/BackupService.java
532  ui/importer/ImportWizardDialog.java
```
超长方法（>80 行）：`BackupService.cleanup()` 87 行、`DemoDataSeeder.createTransactions()` 127 行、
`SettingsController.initialize()` 91 行、`SqlScriptSplitter.split()` 93 行。

**影响**：`TransactionService` 注入 8 个依赖、同时承担"新建/修改/作废/余额调整/导入批量写入/校验/警告收集"，
是典型的"上帝服务"。功能内聚但可读性与可测性随规模下降。

**优化方向**：按子域拆分，例如
`DuplicateDetector`（重复候选）、`WarningCollector`（G-09/11/12/17 的确认项）、
`BalanceAdjuster`（余额调整）；`TxnRepository` 的查询/写操作可按用途拆成两三个协作者。
**注意**：这属于"内部重构"，不触碰数据模型，符合项目的变更控制边界。

---

### P2-2　演示数据生成器混在主代码中

**现象**：`cli/DemoDataSeeder.java`（367 行）位于 `src/main/java`，用于给账本预置 8 个月演示数据。

**影响**：演示/测试用途的代码进入了产品二进制；`DemoDataSeeder` 里也有全项目最长的单个方法（127 行）。

**优化方向**：迁移到 `src/test` 或 `tools/`，产品包只保留运行必需代码。

---

### P2-3　性能测试默认被排除，日常构建不会发现回归

**现象**：`pom.xml:31-32,149-150` 把 `perf` 组默认 `excludedGroups`，需手工加参数才能跑。

**影响**：合理（避免每次构建都跑 10 万行压测），但也意味着**性能回归在常规构建中不可见**。

**优化方向**：保留默认排除，但增加一个**独立的夜间/发版前任务**（可用本工具的计划任务能力）
定期跑 `-Dperf.groups=perf -Dperf.excluded.groups=` 并记录趋势，把"0~5ms 查询 / 4.3s 导出"变成有时间轴的基线。

---

### P2-4　全局可变单例与工具目录混入

**现象**：
- `AppContext.current` 是静态可变单例（`AppContext.java:16,64`），UI 层通过它取服务；
  单窗口桌面应用下可接受，但会削弱可测性与生命周期控制。
- 项目根混入 `.commandcode/ .learnings/ .mimosa/ .rollback/` 等工具产物，未在 `.gitignore` 中。

**优化方向**：`AppContext` 保持现状即可（有测试支撑），但建议在 `DESIGN.md` 注明"为何接受全局单例"；
工具目录按 P0-1 一并 `gitignore` 或清理。

---

## 2. 建议的推进顺序

| 批次 | 内容 | 理由 |
| --- | --- | --- |
| 第 1 批（半天） | **git init + 首次提交 + tag**；统一文档口径；补 `.gitignore` | 零代码风险，立刻恢复"可回滚、可 diff"的工程底线 |
| 第 2 批（1~2 天） | **UI 异步化 + 修好加载遮罩**（P0-2/P0-3） | 唯一影响普通用户日常体感的问题，写路径已被公平锁保护，改动面可控 |
| 第 3 批（按需） | 读连接模型对齐、`synchronous` 取舍实测、Excel 流式 | 属"设计澄清 / 性能调优"，需先定结论再动手 |
| 第 4 批（迭代） | 拆分上帝服务、迁移 DemoDataSeeder、性能基线任务 | 内部质量与长期维护，不改变对外行为 |

---

## 3. 一句话总结

**地基（数据正确性、防呆、测试）已经打得很牢；短板在"工程基建"与"运行时体验"——
先补上版本控制，再把耗时操作搬离 UI 线程，这两步的投入产出比最高。**

---

### 附：本次诊断使用的主要核对命令

```bash
# 规模统计（main/test 行数与文件数）
python -c "..."          # 见诊断过程：main 177 类 / 30,517 行；test 66 类 / 16,567 行
# 异步使用情况
grep -rn "javafx.concurrent" src/main/java          # 空
# 版本控制
git rev-parse --is-inside-work-tree                 # fatal: not a git repository
# 用户可见文档口径
grep -rn "483\|567" README.md docs/PROJECT_STATUS.md docs/ACCEPTANCE_CRITERIA.md
```
