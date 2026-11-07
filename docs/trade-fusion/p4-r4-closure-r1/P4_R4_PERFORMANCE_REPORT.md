# P4_R4_PERFORMANCE_REPORT

## 1. Repository 查询基线

`FundFlowPerformanceTest`，真实临时 SQLite，真实 Repository：

| 流水数 | 首页 | 中间页 | 末页 |
|---:|---:|---:|---:|
| 1,000 | 2 ms | 1 ms | 1 ms |
| 5,000 | 3 ms | 6 ms | 5 ms |
| 10,000 | 6 ms | 12 ms | 12 ms |

每页 20 条；全部通过 `< 3000 ms` 断言。堆内存增量在 20 行查询下小于测量粒度，记录为 0 字节，不代表进程零内存。

## 2. GUI 首开

`fundFlowPerformanceThroughRealWindows`：

```text
10,000 笔资金流水
绑定身份后重建工作台：106 ms
打开“往来资金 → 资金流水”：894 ms
堆使用增量：20,971,520 bytes（约 20 MB）
首页 20 行，来源单号/类型/金额完整
```

截图：`r1-fund-flow-10000.png`。

## 3. 结论

- 10,000 笔流水没有把分页改成一次加载；GUI 只加载 20 行。
- 查询耗时随数据量近似线性，10k 仍为毫秒级。
- GUI 首开在绑定身份并重建全部页签的路径下约 1 秒内；滚动/翻页只触发 20 行查询。
- 1k/5k 的 GUI 首开未单独启动窗口；对应 Repository 查询已实际测量。

## 4. 边界

- 未使用 JFR/async-profiler；耗时来自 `System.nanoTime`，内存来自 `MemoryMXBean`。
- 未测持续滚动 10 分钟、GC 次数或 UI 帧率；`GC 次数` 标记 `NOT_MEASURED`。
- 未在真实用户账本上执行。
