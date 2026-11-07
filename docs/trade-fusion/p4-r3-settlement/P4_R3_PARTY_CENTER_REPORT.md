# P4_R3_PARTY_CENTER_REPORT

## 1. 往来中心

`往来资金 → 往来中心`：

- 选择客户/供应商。
- 显示编码、名称、角色、电话、状态。
- 显示应收未收、应付未付汇总。
- 最近业务单据（采购 + 销售，各最多 10 张）。
- 未收应收。
- 未付应付。
- 最近收款（最多 5 张）。
- 最近付款（最多 5 张）。

同一往来单位可以同时具备 CUSTOMER/SUPPLIER 角色，页面按角色字段展示，不擅自合并主体。

## 2. 数据来源

- `TradeMasterDataRepository.partyRoles`
- `TradeOrderRepository.search`
- `TradeSettlementService.openReceivables`
- `TradePayableService.openPayables`
- `TradeSettlementService.payments`
- `TradePayableService.disbursements`

全部读取真实业务表，不计算虚构余额。

## 3. 验证

GUI 付款 E2E：

- 往来单位 SUP01。
- 角色 SUPPLIER。
- 应收未收 0。
- 应付未付 200。
- 最近付款/应付表存在。
- 截图 `r3-07-party-center.png`。

销售回归：

- CUST01 同时 SUPPLIER/CUSTOMER 角色时按实际角色显示。
- 客户最近销售订单在客户详情中可见。

## 4. 限制

- 只显示最近 10 条单据/5 条收付款，没有在往来中心内部分页。
- 没有往来单位对账单导出。
- 没有按日期区间过滤往来明细。
- 同一主体客户/供应商角色不合并余额，分别展示应收/应付。

## 5. 结论

```text
客户/供应商视角：PASS
角色区分：PASS
历史单据：PASS
应收/应付：PASS
收款/付款：PASS
主体不混淆：PASS
```
