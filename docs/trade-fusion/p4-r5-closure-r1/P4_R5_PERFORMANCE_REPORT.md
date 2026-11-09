# P4-R5 库存性能报告

## 1. 环境

- CPU：AMD Ryzen 9 8945HX，16 核 / 32 逻辑线程
- 内存：32 GB
- 屏幕逻辑尺寸：1707×1067（系统缩放约 125%）
- 数据库：隔离临时 SQLite，WAL，单机
- JVM：Java 21
- 数据：1k/5k/10k SKU × 3 个实体仓（账面 + 成本池），另含 100 条流水与 1 张盘点

## 2. 结果

| SKU | 总览首屏 | 中间页 | 末页 | Service 首屏 | 关键词 | 分类 | 仓库 | 组合 | 卡片 | 流水 | 调拨查询 | 盘点创建 | JavaFX 首开+滚动 |
|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| 1,000 | 34ms | 25ms | 19ms | 23ms | 23ms | 20ms | 19ms | 19ms | 22ms | 5ms | 1ms | 165ms | 480ms |
| 5,000 | 58ms | 58ms | 57ms | 59ms | 60ms | 57ms | 56ms | 56ms | 60ms | 3ms | 0ms | 2ms | 107ms |
| 10,000 | 107ms | 112ms | 104ms | 105ms | 114ms | 109ms | 112ms | 106ms | 105ms | 3ms | 0ms | 2ms | 112ms |

- 首轮 1k 的盘点 165ms 含 JIT/首次写入路径；5k/10k 为 2ms。
- JavaFX 指标为真实 Stage 创建、表填充、`applyCss/layout`、滚动到末行并再次布局的耗时；不是截图耗时。
- 峰值内存：10k 场景堆使用增量约 +90MB（`heapDeltaBytes=90500496`）；1k/5k 因 GC 出现负增量。
- 所有阈值断言通过：总览/Service/组合查询 <3s，JavaFX <8s。

## 3. 复现

```bash
mvn -B -Dtest=InventoryPerformanceTest   -Dperf.groups=perf -Dperf.excluded.groups= test
```

## 4. 限制

- 单机基线，不代表低端机、网络盘、杀毒软件并发扫描等环境。
- 总览在 Service 层对 V17 读模型做授权/筛选分页；10k 数据仍为百毫秒级。若未来 SKU 数量级显著增大，应把筛选下推到 SQL 视图查询。
- 性能阈值是回归门禁，不是产品 SLA。

## 5. 证据

- `evidence/r3-final-after/performance.log`
- `src/test/java/com/billing/trade/InventoryPerformanceTest.java`
