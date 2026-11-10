# P5-R8 原型性能基准报告

## 方法

`PrototypePerformanceTest`（离线，无需 JavaFX）：构造合成数据体积状态，测量仓库同构数据管道与真实仓库场景重建的耗时。阈值上限 5 秒防抖动，实测值输出到 stdout 作为证据。全部内存操作，隔离边界（无 SQL、网络、文件 IO）不变。

数据体积：

| 对象 | 数量 |
|---|---|
| 订单（采购+销售） | 2,000 |
| 库存行（双仓） | 400 |
| 未结往来 | 600 |
| 资金流水 | 800 |
| 退货单 | 300 |
| 调拨单 | 200 |

## 实测（2026-11-11，本机 Windows 11 / Java 21）

```text
PERF volume-build             16 ms
PERF orders-center-filter      3 ms
PERF stock-warehouse-filter    0 ms
PERF warehouse-restricted-filter 0 ms
PERF openitems-receivable-scan 2 ms
PERF returns-pending-scan      0 ms
PERF transfers-in-transit      0 ms
PERF scenario-reorder-rebuild  1 ms
PERF scenario-normal-rebuild   0 ms
```

所有操作在数千行规模下均为毫秒级，为 UI 侧留出充分余量；未出现接近阈值的情况。

## 口径说明

- 仓库不提供外部注入状态 store 的通道（封装保持），数据管道按仓库同构的流式过滤测量；仓库级操作（`switchScenario`）走真实 `SyntheticBusinessRepository`，含权限与会话检查。
- 这是合成数据上的原型基准，不代表正式 SQLite 环境的查询性能，不与正式模块性能测试混算。
- 正式模块性能基线沿用 R7 收口结果，本轮未改动正式源码。

## 结论

原型在 2,000+ 订单、数千行关联数据的规模下查询与重建均为毫秒级，满足演示与功能验收需要；后续如需更大体积（万级）再引入分页。
