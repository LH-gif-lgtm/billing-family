# P4_PURCHASE_UI_REPORT

## 实现

- 采购 Tab 展示最近 200 张 `PURCHASE` 订单
- 列：单号、日期、供应商、金额、状态
- 数据来自 `TradeOrderRepository.listRecent(200)`

## 未实现

- 新建采购订单
- 采购订单编辑/详情
- 提交、审核
- 采购入库/部分入库
- 采购退货、作废/冲销
- 应付形成
- 操作历史

## 服务层

`TradeOrderService.create/approve`、`TradeOrderFulfillmentService.receive` 已存在并有测试；  
P4 未接入 UI 写操作，因为需要商贸操作员权限与会话绑定。

```text
订单列表：PASS
采购闭环 GUI：NOT_IMPLEMENTED
P4-3 门禁：BLOCKED
```
