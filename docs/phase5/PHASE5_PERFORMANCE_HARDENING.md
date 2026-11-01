# H4 性能、懒加载与缓存加固

> 日期：2026-11-01
> 状态：1K/10K/100K 可重复矩阵已实测；首屏只装载 summary，其他页签按需装载；缓存键包含身份/权限/数据版本。
> 未修改 Schema；未增加网络或新依赖。

---

## 1. 基准方法

测试：`ReportPerformanceMatrixTest`（`@Tag("perf")`，默认排除）。

```bat
mvn -B -Dtest=ReportPerformanceMatrixTest ^
  -Dperf.groups=perf -Dperf.excluded.groups= test
```

每个规模使用独立临时数据库、独立 `AppServices` 装配：

- 1,000 / 10,000 / 100,000 笔支出；
- 365 天分布，2 个分类，1 个账户，全部有 `resource_access`；
- 每项操作先 warm-up，再重复 5 次（structural/accounts/annual 为 3 次）；
- 记录墙钟中位数、P95、当前线程 CPU 中位数、GC 次数/时间；
- 冷启动 summary 单独记录（第一次查询）。

环境：Windows 10.0.26100 x64；AMD Ryzen 9 8945HX；Java 21；SQLite；隔离临时库。

---

## 2. 实测结果

### 2.1 冷启动 summary

| 数据量 | 冷启动 summary |
| ---: | ---: |
| 1,000 | 12 ms |
| 10,000 | 10 ms |
| 100,000 | **139 ms** |

### 2.2 100,000 笔

| 操作 | 中位数 | P95 | CPU 中位数 |
| --- | ---: | ---: | ---: |
| summary | 134 ms | 143 ms | 140 ms |
| category | 139 ms | 144 ms | 140 ms |
| member | 146 ms | 152 ms | 140 ms |
| structural | 767 ms | 790 ms | 734 ms |
| accounts | 671 ms | 673 ms | 656 ms |
| annual | 1,195 ms | 1,221 ms | 1,187 ms |
| GC（整轮） | 20 次 | 230 ms | — |
| 查询后已用堆 | 8 MB（GC 后） | — | — |

### 2.3 10,000 / 1,000 笔

| 操作 | 10K 中位数 | 10K P95 | 1K 中位数 | 1K P95 |
| --- | ---: | ---: | ---: | ---: |
| summary | 9 | 9 | 0 | 1 |
| category | 17 | 18 | 1 | 1 |
| member | 13 | 16 | 1 | 1 |
| structural | 76 | 78 | 14 | 15 |
| accounts | 63 | 66 | 11 | 12 |
| annual | 95 | 97 | 18 | 19 |

> 1K 的 0 ms 表示低于 1 ms 计时粒度；不是“零成本”。

---

## 3. 优化内容

### 3.1 首屏只装载 summary

`ReportCenterController.startLoad` 只调用 `viewModel.loadSummary`。分类、成员、结构、账户、预算、年度在页签首次选中时装载：

```text
首屏：1 个 summary 查询
分类页签：支出分类 + 收入分类
成员页签：成员 + 成员×分类
其他页签：各自单查询
```

完整结果包只在导出/打印时后台装载；已装载的页签结果直接复用。

### 3.2 页签缓存键

`ReportCenterViewModel` 的缓存键包含：

- `identityId`、`memberId`、`householdId`、`role`；
- `sessionId`；
- `AnalysisRevision`（SQLite `total_changes` + `data_version`）；
- 当天日期；
- 报表类型 + 页签 facet（区分“成员”与“成员×分类”）；
- 期间、比较方式、TOP N、分类方向。

因此：

- 切换身份不会复用上一身份结果；
- 权限/授权/数据变化会改变分析版本，旧缓存失效；
- 跨日自动失效；
- 同一页签重复打开命中缓存，不重复查询；
- 缓存上限 32 条，LRU 淘汰。

测试：`ReportCenterViewModelCacheTest` 2 项，验证相同键命中、数据变化后失效、成员/成员×分类不串结果。

### 3.3 懒加载 UI 测试

`FxmlLoadTest.reportTabsLoadOnDemand`：

1. 首屏汇总卡出现；
2. 未打开分类页签时 `expenseTable` 为空；
3. 选择分类页签后，支出分类表出现数据；
4. 首屏汇总仍存在。

### 3.4 取消/竞态

- 首屏与页签分别有 ticket；`requestTicket` / `sectionTicket` 与 session generation、actor 复核；
- 切换页签会取消旧页签任务；
- 切换期间/刷新会取消首屏与页签任务；
- 旧任务结果被丢弃，不覆盖新结果；
- 导出/打印在后台装载完整包，交付前再次校验 actor/ generation；
- 取消仍是协作式的：JDBC 查询本身不保证立即中断；结果不会交付。

---

## 4. 结论

- 100K 冷启动 summary **139ms**，低于 500ms 目标；
- 100K 常规 summary 中位数 **134ms**；
- 首屏不再等待约 7.2s 的六报表串行装载；
- 最慢的年度报告 **1.2s**，在后台页签装载，不阻塞首屏；
- 未声称“所有操作 <500ms”：structural/accounts/annual 仍高于 500ms，已如实记录。

---

## 5. 残余

1. 未接入 JDBC 层 SQL 计数器；当前只按查询方法/代码路径审计，不能给出运行期 SQL 条数。
2. 未测 FX 线程帧时间；懒加载已把查询放到后台线程，UI 测试验证首屏和页签可用。
3. 堆数据是 GC 后已用堆，不是峰值/RSS；100K 种子阶段峰值未单独记录。
4. 年度 1.2s 仍是最大项；本次未改 SQL，避免未经批准新增/改写数据访问层。
5. `members` 与 `memberCategories` 共享 `ReportType.MEMBER`，已用 facet 区分；后续新增同类型页签必须继续提供 facet。

---

## 6. F5 运行质量补充（2026-11-01 第二轮）

在同一隔离矩阵上增加峰值堆采样（每 20ms 采样一次，daemon sampler）：

| 数据量 | 峰值堆 | GC 次数 | GC 时间 | 查询后 GC 堆 |
| ---: | ---: | ---: | ---: | ---: |
| 1,000 | 55 MB | 1 | 1 ms | 8 MB |
| 10,000 | 167 MB | 4 | 11 ms | 8 MB |
| 100,000 | 559 MB | 21 | 285 ms | 8 MB |

第二轮 100K 墙钟（机器负载较首轮高）：

- cold summary 167ms；summary 中位数 167ms / P95 174ms；
- category 171 / 173ms；
- member 179 / 193ms；
- structural 991 / 1,066ms；
- accounts 823 / 860ms；
- annual 1,474 / 1,510ms。

结论：

- 首屏 summary 在 100K 下仍低于 500ms 目标；
- 峰值堆 559MB 需要关注，但没有观察到持续增长；这是首次全量读取/序列化的峰值，不是常驻内存；
- annual 仍是最慢项（约 1.5s），未为追求数字继续改 SQL；
- SQL 运行期计数仍未接入 JDBC 层，无法给出精确查询条数；
- FX Application Thread 长任务未逐帧测量；懒加载已把查询放后台线程。
