# P4_INVENTORY_UI_REPORT

## 实现

- 库存 Tab 展示 `TradeStockRepository.balances()` 全部余额
- 列：商品、仓库、数量
- 工作台显示库存数量合计

## 未实现

- 库存流水
- 分仓筛选/详情
- 盘点、盘盈、盘亏
- 调拨
- 报损、领料
- 库存预警
- 成本查询/来源追踪/估值

## 服务层

`TradeStocktakeService`、`TradeStockTransferService`、`TradeCostService` 已存在；  
P4 未接 UI。

```text
余额只读：PASS
库存操作 GUI：NOT_IMPLEMENTED
P4-5 门禁：BLOCKED
```
