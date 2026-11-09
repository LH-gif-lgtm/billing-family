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
| 1,000 | 22ms | 18ms | 20ms | 39ms | 33ms | 30ms | 13ms | 11ms | 7ms | 5ms | 1ms | 195ms | 441ms |
| 5,000 | 74ms | 80ms | 88ms | 138ms | 121ms | 134ms | 49ms | 38ms | 4ms | 3ms | 0ms | 39ms | 122ms |
| 10,000 | 138ms | 157ms | 164ms | 296ms | 230ms | 220ms | 100ms | 73ms | 6ms | 4ms | 0ms | 38ms | 132ms |

- 总览查询把筛选和 `LIMIT/OFFSET` 下推到 V17 读模型；Service 按可见仓逐仓取页后合并，3 个仓时 10k 首屏 296ms，仍远低于 3s 门禁。
- 首轮 1k 的盘点 195ms 含 JIT/首次写入路径；5k/10k 为 38-39ms。
- JavaFX 指标为真实 Stage 创建、表填充、`applyCss/layout`、滚动到末行并再次布局的耗时；不是截图耗时。
- 峰值内存：1k 场景堆增量约 +0.5MB；5k/10k 因 GC 为 0 增量。该数字不是完整峰值，见 `performance.txt`。
- 所有阈值断言通过：总览/Service/组合查询 <3s，JavaFX <8s。

## 3. 复现

```bash
mvn -B -Dtest=InventoryPerformanceTest   -Dperf.groups=perf -Dperf.excluded.groups= test
```

## 4. 限制

- 单机基线，不代表低端机、网络盘、杀毒软件并发扫描等环境。
- 总览已 SQL 下推筛选/分页；按可见仓逐仓查询后合并，仓数量很多时查询次数线性增加。
- 性能阈值是回归门禁，不是产品 SLA。

## 5. 证据

- `evidence/r3-final-after/performance.txt`
- `src/test/java/com/billing/trade/InventoryPerformanceTest.java`
