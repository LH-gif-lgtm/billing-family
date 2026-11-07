# P4_R3_AR_INTEGRATION_REPORT

## 1. 应收中心完善

原 P4-R2 应收列表固定 `LIMIT 500`。本轮改为数据库分页：

- 首页（通过重置/查询）。
- 上一页。
- 下一页。
- 当前页码/总页数。
- 总记录数。
- 每页 20。
- 客户。
- 销售订单号。
- 出库单。
- 日期。
- 状态。
- 未收金额区间（min/max）。

## 2. 数据访问

`TradeSettlementRepository.searchReceivables` / `countReceivables`：

- 订单号通过 `biz_document.order_id → biz_order.order_no`。
- 客户、状态、日期、未收金额区间全部参数绑定。
- `LIMIT ? OFFSET ?`。
- 不加载全部应收后内存分页。

`TradeSettlementService.searchReceivables/countReceivables` 要求
`RECEIVABLE_PAYABLE:BROWSE`。

## 3. 原有语义保持

- 应收原额不因页面展示而被覆盖。
- 已收/已退/已抵销/余额仍由业务表维护。
- 收款备注仍在审计摘要。
- 销售出库过账生成应收的时点不变。
- 收款/核销 Service 不改。

## 4. 验证

- `ReceiptAllocationTest`：应收/收款/核销事务与并发通过。
- `SalesFulfillmentLifecycleTest`：三次销售出库生成三张应收。
- `SettlementPerformanceTest`：5000 张应收分页偏移 4980 查询 5ms。
- 销售 GUI E2E：三张应收、两张收款、四次核销、应收结清。

截图（P4-R2 销售目录）：

- `p4-r2-sales/screenshots/s12-ar.png`
- `p4-r2-sales/screenshots/s18-receipts-closed.png`
- `p4-r2-sales/screenshots/s19-ar-closed.png`
- `p4-r2-sales/screenshots/s19b-ar-detail.png`
- `p4-r2-sales/screenshots/s19c-payment-detail.png`

## 5. 限制

- 应收列表每页 20；未做“末页”按钮，但下一页/页码/总数具备。
- 账龄未计算，只显示到期日。
- 未做未收金额区间的 GUI 自动化输入；Service 已支持。
- 收款列表仍固定 500，未改为数据库分页。

## 6. 结论

```text
应收数据库分页：PASS
订单/客户/日期/状态/金额区间：PASS
销售收款/核销回归：PASS
应收原额语义：PASS
```
