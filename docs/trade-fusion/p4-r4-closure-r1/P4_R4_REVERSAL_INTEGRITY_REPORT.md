# P4_R4_REVERSAL_INTEGRITY_REPORT

## 1. 退货冲正

- 采购退货冲正：退款未执行时恢复库存、原应付和已付；取消未执行退款义务。
- 销售退货冲正：退款未执行且质量未变化时恢复库存、原成本、应收和已收。
- 期间关闭禁止冲正；重复冲正被状态/幂等拒绝。
- 已质检/转仓/质量取消的销售退货：禁止直接冲正，GUI 冲正按钮禁用。
- 已执行退款的退货：禁止直接冲正，GUI 冲正按钮禁用。

## 2. 退款冲正

- 旧单笔退款冲正：`reverseRefund` 保留，已参与合并退款的义务禁止走旧路径。
- 合并退款单冲正：`reverseRefundPayment` 整笔冲正。
  - 写 `biz_refund_payment_reversal`。
  - 写反向 `biz_refund_fund_ledger`，方向与原退款相反。
  - 每条分配 `reversed_minor += amount`。
  - 每条义务 `refunded_minor -= amount`，恢复 PENDING/PARTIAL。
  - 退款单置 `VOID`。
  - 不删除原退款单、原分配、原资金流水。
- 退款单冲正按退款单唯一，重复冲正拒绝。

## 3. 质检转仓

- 质检转仓是正式 `TRANSFER` 单据；通用“撤销”入口检测到 `transfer_document_id` 后拒绝。
- 质量状态已变化时退货冲正被服务层拒绝，GUI 入口同步禁用。
- 不开放质量转仓直接冲正入口，避免质量状态与库存脱节。

## 4. 测试

- `postedPurchaseReturnCanBeReversed`
- `postedSaleReturnCanBeReversed`
- `saleReturnReversalRequiresRefundReversal`
- `reverseRefundPayment` 场景：两义务分配全部恢复
- `QualityWorkflowTest`：质检后退货冲正拒绝、质检转仓撤销拒绝
- 并发退款：同一义务只有一个成功
- 幂等退款：同键只生成一张退款单

## 5. 结论

```text
退货冲正：PASS
退款单冲正：PASS
质量转仓保护：PASS
不安全入口禁用：PASS
```
