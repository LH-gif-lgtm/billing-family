# P4_R4_REVERSAL_REPORT

## 1. 原则

- 不删除原单据、原退款、原资金流水。
- 只写反向库存/成本/往来/资金事实，保留业务事件与审计。
- 业务期间关闭时禁止冲正。
- 已发生资金流水的退款必须先冲正退款，再冲正退货。

## 2. 采购退货冲正

`TradeDocumentService.voidPosted`：

1. 校验单据 POSTED、期间开放。
2. 若退款义务已退款，拒绝。
3. `costs.reverseDocument` 反向成本。
4. 库存反向 IN（退货过账是 OUT）。
5. 取消未执行的退款义务。
6. 恢复原应付原额、已付、退货累计。
7. 单据 VOIDED，写状态历史和审计。

## 3. 销售退货冲正

1. 校验 POSTED、期间开放。
2. 若客户退款已执行，拒绝。
3. `costs.reverseDocument` 反向销售退货入库成本。
4. 库存反向 OUT（从退货仓/处置仓扣回）。
5. 取消未执行的客户退款义务。
6. `restoreReceivableForReturn` 恢复应收原额、已收、退货累计。
7. 单据 VOIDED，写历史和审计。

## 4. 退款冲正

`TradeReversalService.reverseRefund`：

- 只允许 POSTED/PARTIAL 退款。
- 写 `biz_fund_reversal_ledger` 反向资金流水。
- `reverseRefundAmount` 减少 `refunded_minor`，恢复 PENDING/PARTIAL。
- 不删除 `biz_refund` 或原退款流水。
- 审计记录原因。

## 5. GUI

- 采购退货“冲正”按钮。
- 销售退货“冲正”按钮；GUI E2E 已实际点击并显示“已作废”。
- 退款“冲正退款”按钮；GUI E2E 已实际点击。
- 原因必填；空原因由服务拒绝。

## 6. 测试

- `postedPurchaseReturnCanBeReversed`：库存/应付恢复。
- `postedSaleReturnCanBeReversed`：库存/成本/应收恢复。
- `saleReturnReversalRequiresRefundReversal`：资金事实优先。
- `purchaseReturnAndSupplierRefund`：退款冲正后义务 PENDING。
- GUI E2E：销售退货冲正截图、退款冲正截图。

## 7. 边界

- 未开放销售退货“部分冲正”；只能整单冲正。
- 退款冲正按整笔退款金额冲正，不支持部分冲正一笔退款。
- 期初余额仍 `OPENING_BALANCE_UNCONFIRMED`。
