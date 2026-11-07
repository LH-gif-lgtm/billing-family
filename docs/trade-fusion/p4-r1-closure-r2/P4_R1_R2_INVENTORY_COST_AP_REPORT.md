# P4_R1_R2_INVENTORY_COST_AP_REPORT

## 1. 库存页

`库存 → 库存` 展示：

- SKU、商品、仓库。
- 当前库存。
- 累计入库。
- 库存流水（最近 50 条）：单据号、日期、方向、数量、来源采购单。

选择余额行后加载该 SKU×仓库流水。

## 2. 成本页

`库存 → 成本` 展示：

- SKU、仓库、成本方法。
- 成本池数量、成本金额、单位成本。
- 最近 80 条成本分录：入库单、方向、数量、金额、单位成本、算法、状态。

单位成本由既有 `CostMath`/成本池计算，UI 不自行实现 MAVG/FIFO。
成本方法在界面显示为“移动平均 / 先进先出”。

## 3. 应付页

`库存 → 应付` 展示：

- 供应商。
- 来源入库单。
- 应付金额、已付款、已退回、已核销、未付款。
- 状态。

应付生成时点已在 UI 明确：

> 采购入库单过账成功时，按入库单金额生成应付；订单创建/审核本身不生成应付。

这与 `TradeDocumentService.post` 的实现一致。

## 4. 三次收货后的真实值

| 项 | 值 |
|---|---|
| SKU-A 库存 | 10 |
| SKU-B 库存 | 20 |
| 库存流水 | 6 条 |
| 成本池 A | 数量 10，金额 50.00 |
| 成本池 B | 数量 20，金额 140.00 |
| 成本分录 | 6 条 |
| 应付 | 3 张入库单，合计 190.00 |
| 订单状态 | COMPLETED |

## 5. 对账

`TradePurchaseFulfillmentLifecycleTest` 直接通过 Repository 复算：

- `stock.balance == stock.ledgerNet`。
- 成本池数量/金额等于入库行。
- 应付合计等于订单总额。
- 应付张数等于入库单数。
- 成本分录数等于入库行数。
- 订单履约关联数等于入库行数。
- 订单状态 COMPLETED。

GUI E2E 在真实窗口读取同一数据库并展示上述值。

## 6. 代码位置

- `TradeStockRepository.totalInbound/ledger`
- `TradeCostRepository.recentEntries`
- `TradePayableRepository.listAll`
- `TradeCostService.poolList/recentEntries`
- `TradeWorkbenchController.stockTab/costTab/payableTab`

## 7. 限制

- 独立复算通过 JUnit Repository 查询完成，不是单独的命令行脚本。
- 未实现付款、核销、退款 GUI（本轮范围外）。
- “错误仓库”不可触发：收货仓库固定为订单仓库。
- 未验证多币种；当前全部 CNY。

## 8. 结论

```text
库存余额/累计入库/流水：PASS
成本池/成本分录/单位成本：PASS
应付金额/来源入库单/状态：PASS
收货后 GUI 对账：PASS
独立复算：PASS（JUnit Repository 直查）
```
