# PHASE 5 性能报告

> 状态：P5-5 初测完成；非最终性能认证。
> 环境：Windows 10.0.26100 x64；AMD Ryzen 9 8945HX（16C/32T）；Java 21；SQLite；隔离临时库。
> 数据：100,000 笔支出，覆盖 12 个月、2 个一级分类、1 个账户；全部有 `resource_access`。
> 方法：`ReportPerformanceTest`（`@Tag("perf")`），显式运行：
> `mvn -B -q -Dtest=ReportPerformanceTest -Dperf.groups=perf -Dperf.excluded.groups= test`

## 1. 实测

| 项目 | 耗时 |
| --- | ---: |
| 生成 100,000 笔 + 资源归属 | 10,807 ms |
| 汇总 summary（年度） | 592 ms |
| 分类 category（TOP 20） | 583 ms |
| 成员 member | 583 ms |
| 成员×分类 memberCategories | 1,199 ms |
| 账户可见资金流 accountFlows | 1,012 ms |
| 预算 budget（无预算） | 4 ms |
| 年度 annual（12 月 + 分类/成员/账户/预算） | 3,327 ms |
| 报表 XLSX 导出（多 Sheet） | 547 ms |
| **完整六报表装载合计（串行）** | **约 7,200 ms** |

## 2. 判定

- 单报表首屏汇总 592ms，接近但未达到 PRD 的“普通刷新 500ms 内返回首屏摘要”目标。
- 完整六报表串行装载约 7.2s；当前工作台在后台线程执行并显示进度，UI 不直接卡死，但等待时间偏长。
- 年度报告是最大项（3.3s），主要来自 12 个月 totals + 分类/成员/账户/预算重复查询。
- 账户流 1.0s、成员×分类 1.2s 可接受但仍有优化空间。
- 未测量 JVM 堆峰值/OS RSS；未测 FX 线程阻塞的精确帧时间。
- 不宣称“10 万笔性能达标”；这是真实初测基线。

## 3. 优化建议（P5-5 后续）

1. 工作台首屏只装 summary；其他页签按需装载，避免一次 7.2s。
2. 年度报告复用已算好的 summary/category/member/account/budget，避免重复查询。
3. 合并可安全合并的月度 totals（保持完整字面量 SQL 与授权谓词）。
4. 账户流/成员×分类按需、分页或后台分段；先保证取消与旧结果丢弃。
5. 导出与报表装载共享结果包，避免重复查询。
6. 记录 JVM 堆/GC 与 FX 线程延迟；在优化后复测同一数据集。

## 4. 残余风险

- 当前账户流/成员×分类上限 100,000 行；超过时没有“截断”字段，需 P5-5 补明确状态。
- 账户流 `periodComplete=false`，不提供期初/期末；性能优化不得牺牲授权/隐私。
- 取消是协作式的，JDBC 查询不保证立即中断。

---

## 5. H4/H8 更新（2026-11-01）

后续优化与复测见 [PHASE5_PERFORMANCE_HARDENING.md](PHASE5_PERFORMANCE_HARDENING.md)。

要点：

- 工作台改为首屏只装载 summary，其他页签按需装载；
- 缓存键包含 actor/role/session/分析版本/期间/比较/TOP N；
- 100K 冷启动 summary **139 ms**，常规中位数 **134 ms**；
- 100K 常规 category 139 ms、member 146 ms、structural 767 ms、accounts 671 ms、annual 1,195 ms；
- 1K/10K/100K 均有中位数/P95/CPU/GC/堆记录；
- 旧报告的 592ms/7.2s 是单次全量装载基线，不能与新懒加载数字直接比较。
