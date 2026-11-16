# V4.3 库存中心验收

- 日期：2026-11-16；结论：**正式库存服务/成本池/台账已接线；现代数据集读取同一事实；未新建第二套库存数字**

## 1. 已具备

- `TradeInventoryLedgerService.overview/card/ledger`：库存总览、SKU 卡、统一流水；DETAIL/LEDGER/COST/EXPORT 分权。
- `TradeInventoryOperationService`：入库、出库、调拨、盘点、质量/报损；`TradeStockRepository` 余额与流水。
- 成本：`TradeCostService` / 成本池/层；`weighted_fifo` 与已批 D-08/D-09 口径不变。
- 数据集：inventory-balance/valuation/ledger/flow/turnover/anomaly/capital/abc 均走正式库存/成本数据。

## 2. 本轮验证

| 测试 | 结果 |
|---|---|
| `InventoryOperationsTest` | 9 / 0 / 0 / 0 |
| `InventoryLedgerTest` | 24 / 0 / 0 / 0 |
| `TradeInventoryLedgerService` 相关适配器测试 | 25 集循环 + 流水/收发存/周转/ABC 行值 PASS |
| 正式 GUI E2E（历史） | 库存/调拨/盘点/质量流程 20 项中覆盖 |
| 适配器权限 | COST/仓库/EXPORT 拒绝 PASS |

## 3. 不变量覆盖（现有测试）

- 余额与流水一致、成本池数量一致：`InventoryLedgerTest`/`InventoryOperationsTest`。
- 重复出库/重复入库/超额退货：订单履约与单据状态约束；正式服务测试覆盖。
- 冲销下游保护：`TradeReversalService` + 期初/销售/采购冲销测试。
- 重启持久化、跨仓权限：正式 GUI E2E + 数据集仓库过滤。

## 4. 未完成

- 本次未重新执行"1/5/20 并发"专项压测；保留历史性能测试证据，状态 **PARTIAL**。
- 真实第二用户/实机 DPI 仍 BLOCKED。
- 决策类库存数据集使用固定保守参数（见 V4.5/V4.7），非生产决策。
