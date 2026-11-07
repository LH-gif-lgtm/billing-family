# P4_R1_RECEIVING_UI_REPORT

## 已实现

- 采购 Tab 选择订单
- “入库”对话框
- 显示每行剩余数量
- 每行输入本次收货数量
- 调用 `TradeOrderFulfillmentService.receive`
- 服务层负责单据/库存/成本/应付/事件事务

## 未实现

- 独立入库页面
- 收货历史列表
- 超量/重复/并发 GUI 自动化测试
- 撤销收货

```text
入库对话框：PASS
部分收货：服务支持
GUI E2E：NOT_VERIFIED
```
