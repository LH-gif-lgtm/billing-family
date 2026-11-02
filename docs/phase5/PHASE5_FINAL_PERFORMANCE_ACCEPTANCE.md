# PHASE5 FINAL PERFORMANCE ACCEPTANCE（F5）

> 日期：2026-11-02
> 测试：`ReportPerformanceMatrixTest`（JUnit Tag `perf`，独立临时账本）
> 命令：`mvn -B -Dtest=ReportPerformanceMatrixTest -Dperf.groups=perf -Dperf.excluded.groups= test`
> 结论：**墙钟/内存/GC PASS；SQL 计数与 FX 帧时间未测，F5 PARTIAL。**

## 1. 数据集

| 数据量 | seed 耗时 | 说明 |
| ---: | ---: | --- |
| 1K | 103 ms | 1,000 账单 |
| 10K | 573 ms | 10,000 账单 |
| 100K | 12,705 ms | 100,000 账单 |

每次使用独立临时 SQLite，schema v2（20 表 / 34 索引 / 8 触发器 / 2 视图），不接触真实账本。

## 2. 报表读取

| 数据量 | 冷 summary | summary 中位数 | summary p95 | 分类 p95 | 成员 p95 |
| ---: | ---: | ---: | ---: | ---: | ---: |
| 1K | 12 ms | 0 ms | 1 ms | 1 ms | 1 ms |
| 10K | 8 ms | 6 ms | 7 ms | 7 ms | 8 ms |
| 100K | 148 ms | 152 ms | 156 ms | 164 ms | 180 ms |

| 数据量 | 结构分析中位数 | 账户分析中位数 | 年度报告中位数 |
| ---: | ---: | ---: | ---: |
| 1K | 15 ms | 12 ms | 14 ms |
| 10K | 66 ms | 58 ms | 109 ms |
| 100K | 895 ms | 822 ms | 1,443 ms |

- 100K summary 中位数 152 ms，低于 500 ms 目标；
- 100K 结构/账户/年度在 0.8–1.5 秒量级，属于可接受但需继续观察的交互延迟；
- 未发现“越跑越慢”的线性退化（每项 5 次，取中位数/p95）。

## 3. 内存与 GC

| 数据量 | 峰值堆 | GC 次数 | GC 总耗时 | 完成后堆 |
| ---: | ---: | ---: | ---: | ---: |
| 1K | 37 MB | 1 | 1 ms | 8 MB |
| 10K | 167 MB | 4 | 10 ms | 8 MB |
| 100K | 563 MB | 21 | 278 ms | 8 MB |

- 100K 峰值堆 563 MB，较上一轮 559 MB 基本持平；
- GC 后堆稳定在 8 MB，未观察到持续增长；
- 100K 大账本仍有明显内存压力，建议后续观察缓存上限与导出峰值。

## 4. 未测

- 运行期 SQL 执行次数/重复查询/缓存命中/失效/导出查询计数：未接入安全 JDBC 计数；
- JavaFX 帧间隔 p50/p95/p99、长任务阻塞：未做逐帧采样；
- 15 分钟连续交互稳定性：未完成；
- 1K/10K/100K 的 CSV/XLSX/打印布局全矩阵：本轮未全部重跑（CSV/XLSX 在 F1 用 9 笔数据验证）。

## 5. 结论

**F5 PARTIAL。** 关键墙钟、内存、GC 有可重复实测；SQL 计数和 FX 帧时间缺失，不能声称“性能全部达标”。
