# P4_SALES_UI_REPORT

## 实现

- 销售 Tab 展示最近 200 张 `SALES` 订单
- 列：单号、日期、客户、金额、状态
- 数据来自 `TradeOrderRepository.listRecent(200)`

## 未实现

- 新建销售订单
- 销售订单编辑/详情
- 提交、审核
- 销售出库/部分出库
- 销售退货、撤销
- 应收形成、收款核销
- 操作历史

## 服务层

`TradeOrderService`、`TradeOrderFulfillmentService.ship`、`TradeSettlementService` 已存在；  
P4 未接 UI 写操作。

```text
订单列表：PASS
销售闭环 GUI：NOT_IMPLEMENTED
P4-4 门禁：BLOCKED
```
