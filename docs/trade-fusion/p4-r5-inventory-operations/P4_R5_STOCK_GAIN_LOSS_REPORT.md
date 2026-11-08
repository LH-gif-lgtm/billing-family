# P4_R5_STOCK_GAIN_LOSS_REPORT

## 1. 实现

盘盈/盘亏不是独立单据类型，而是 STOCKTAKE 过账的差异结果：

- `difference > 0`：库存 IN，成本按当前成本入库，层类型 `STOCKTAKE_IN`。
- `difference < 0`：库存 OUT，成本按当前成本结转。
- 差异行保留原因、SKU、仓库、账面/实盘/差异数量。

## 2. 测试

`TradeCostEngineTest.stocktakeShortageAndDamageUseCurrentCost` 已验证盘亏数量/成本；`InventoryOperationsTest` 验证盘盈 1 后库存 19。两者均通过。

## 3. 边界

- 盘盈成本使用当前成本，不使用采购价或历史批次价格。
- 不生成供应商应付/采购费用。
- 盘点撤销未开放；需反向盘点/新盘点处理。
