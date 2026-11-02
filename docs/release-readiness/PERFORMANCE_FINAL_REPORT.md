# G4 — 性能最终报告

日期：2026-11-02
命令：

```
mvn -B -Dtest=ReportPerformanceMatrixTest,PerformanceTest,ReportPerformanceTest \
  -Dperf.groups=perf -Dperf.excluded.groups= test
```

结果：9 tests / 0 failures / 0 errors，BUILD SUCCESS（1 分 39 秒）。

## 1. 报表矩阵 1K / 10K / 100K

| 规模 | 冷 summary | summary 中位/P95 | category | member | structural | accounts | annual | peak heap | GC 次数/耗时 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| 1K | 9 ms | 0 / 1 ms | 0 / 1 ms | 0 / 1 ms | 10 / 10 ms | 6 / 7 ms | 11 / 11 ms | 54 MB | 0 / 0 ms |
| 10K | 8 ms | 7 / 7 ms | 7 / 7 ms | 9 / 10 ms | 73 / 78 ms | 68 / 69 ms | 101 / 103 ms | 175 MB | 5 / 21 ms |
| 100K | 129 ms | 132 / 132 ms | 129 / 131 ms | 145 / 148 ms | 802 / 812 ms | 663 / 689 ms | 1186 / 1202 ms | 658 MB | 23 / 268 ms |

说明：peak heap 是测试进程峰值（含 100K 夹具与报告包），不是生产 UI 常驻内存。

## 2. 100K 专项

`ReportPerformanceTest`（100K 行）：

```
summary 511 ms
category 508 ms
members 524 ms
memberCategories 970 ms
structural 1506 ms
accounts 1057 ms
budget 0 ms (EMPTY)
annual 3123 ms
xlsx 60 ms
```

`PerformanceTest`（100K 行）：

```
export 100K rows 4116 ms
monthly stats 2 ms
yearly category 0 ms
trends 2 ms / 0 ms
dashboard snapshot 4 ms
budget usage 0 ms
paging 0 ms / 0 ms
```

## 3. GUI 响应

- 账单列表 100 次刷新：avg 99.02 ms，P95 111.99 ms（1440×900，合成 3 身份账本）。
- 报表 100 次页签切换：无错误对话框；最终页面正常。
- 30 次查询失败→恢复：avg 4148.53 ms，P95 4194.03 ms（包含错误对话框显示/关闭等待）。

## 4. 未测量

- SQL 执行次数：未接入 SQL 计数器，无法给出精确 statement count。
- JavaFX UI 线程帧时间/卡顿：只记录操作耗时，没有逐帧 profiler。
- 冷启动到主窗口可交互：只做启动 smoke，没有多次冷启动统计。
- 真实 100K 账本的 100 次页签切换：矩阵测试在 Service 层，GUI 压力用合成小账本。

## 5. 结论

1K/10K 操作均在毫秒级；100K 的结构/账户/年度报表在 0.7–3.2 秒范围，summary/category/member 在 0.13 秒左右。没有发现因本轮授权修复引入的性能回归。上述未测量项不能写成 PASS。
