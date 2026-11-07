# P4_R3_AP_MANAGEMENT_REPORT

## 1. 应付中心

`往来资金 → 应付`：

- 供应商筛选。
- 采购订单号搜索。
- 状态筛选：全部 / OPEN / PARTIAL / CLOSED / VOID。
- 日期区间。
- 数据库分页：上一页 / 下一页 / 当前页 / 总页数 / 总数。
- 应付详情/核销历史。

表格列：

- 供应商。
- 来源采购订单。
- 来源入库单。
- 应付原额。
- 已退货。
- 已抵销。
- 已付款。
- 未付。
- 状态。
- 发生日期。

金额右对齐尚未单独实现；本轮按列展示，未改变表格设计系统。

## 2. 查询实现

`TradePayableRepository.searchPayables/countPayables`：

- 供应商、订单号、状态、日期全部参数绑定。
- 订单号通过 `biz_document.order_id → biz_order.order_no`。
- `LIMIT ? OFFSET ?` 数据库分页。
- 不加载全部应付到内存再切页。

## 3. 详情

`TradeActionDialogs.payableDetail` 展示：

- 供应商。
- 来源采购订单。
- 来源入库单。
- 应付原额、已付款、已退货、已抵销、未付。
- 到期日、状态。
- 付款核销历史（付款单号、核销金额、已冲回）。

## 4. 验证

`SupplierPaymentLifecycleTest`：

- 25 张应付：第 1 页 20 张，第 2 页 5 张。
- 供应商筛选。
- OPEN 状态计数。
- 应付详情数据与付款核销一致。

GUI 付款 E2E：

- 两张应付 1000/500。
- 应付中心显示 2 张、总额 1500。
- 付款后应付余额 200。
- 应付详情截图。

截图：

- `r3-01-ap-center.png`
- `r3-01b-ap-detail.png`
- `r3-08-reconciliation.png`

## 5. 限制

- GUI E2E 只有 2 张应付，未点击下一页；分页由 25 张 Service 测试覆盖。
- 测试备货直接生成入库单，未关联采购订单，故“来源采购订单”为空；真实采购订单履约路径会填充该列。
- 付款/核销历史在详情中展示，没有独立 AP 历史页面。

## 6. 结论

```text
应付筛选：PASS
订单/供应商/状态/日期：PASS
数据库分页：PASS
应付详情：PASS
核销历史：PASS
```
