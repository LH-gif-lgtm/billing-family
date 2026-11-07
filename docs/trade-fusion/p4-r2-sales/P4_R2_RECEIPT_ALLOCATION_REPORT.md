# P4_R2_RECEIPT_ALLOCATION_REPORT

## 1. 收款

`往来资金 → 收款/核销`：

- 客户筛选。
- 日期筛选。
- 收款列表：收款单号、客户、资金账户、收款方式、日期、金额、已分配、未分配、状态。
- 新增收款。
- 收款详情。
- 核销。

新增收款：

- 客户。
- 资金账户（账户类型作为收款方式：CASH/BANK/WECHAT/ALIPAY/OTHER）。
- 金额。
- 日期。
- 备注。

服务入口：

```text
TradeSettlementService.recordReceipt(
  operatorId, partyId, fundAccountId, amount, paymentDate, note, idempotencyKey)
```

事务内完成：

- 写 `biz_payment`。
- 写收款资金流水（IN）。
- 写业务事件 + 审计（含备注）。
- 资金账户净额随流水变化。

## 2. 核销

核销对话框：

- 当前收款金额、已分配、未分配。
- 选择该客户未核销应收。
- 输入本次核销金额。

服务规则：

- 核销金额 > 0。
- 不超过收款未分配余额。
- 不超过应收余额。
- 收款与应收必须同一客户。
- 写 `biz_settlement_allocation`。
- 增加收款已分配额。
- 减少应收余额。
- 写业务事件 + 审计。
- 幂等键防重复。

一笔收款可多次核销多张应收；一张应收可接收多次收款。

## 3. 本次结果

应收：

```text
AR1 90.00
AR2 160.00
AR3 90.00
```

收款 1：200.00

- AR1 核销 90.00 → CLOSED。
- AR2 核销 110.00 → 剩 50.00。

收款 2：140.00

- AR2 核销 50.00 → CLOSED。
- AR3 核销 90.00 → CLOSED。

结果：

```text
应收余额：0.00
未分配收款：0.00
资金账户净额：340.00
收款单：2 张，均 ALLOCATED
```

截图：

- `s13-receipt-1.png`
- `s14-allocation-1.png`
- `s15-allocation-2.png`
- `s16-allocation-3.png`
- `s17-allocation-4.png`
- `s18-receipts-closed.png`
- `s19b-ar-detail.png`
- `s19c-payment-detail.png`

## 4. 异常验证

`ReceiptAllocationTest`：2/2 通过。

覆盖：

- 两次收款。
- 多应收核销。
- 部分核销。
- 超额核销拒绝。
- 零/负数核销拒绝。
- 跨客户核销拒绝。
- 并发核销同一应收只有一个成功。
- 资金净额/应收余额/收款分配额一致。
- 收款备注写入审计。

## 5. 限制

- 收款方式没有独立列；使用资金账户类型。
- 收款备注保存在审计 change_summary，不是 `biz_payment` 独立列。
- 没有退款/冲正 UI。
- 未实现“一次收款在一个事务中分配多张应收”的批量命令；当前是多次单张核销，仍在同一业务语义内。
- 核销列表最多 500 行。

## 6. 结论

```text
收款登记：PASS
收款详情：PASS
部分核销：PASS
多应收核销：PASS
多次收款：PASS
超额/跨客户/负数：PASS（拒绝）
并发核销：PASS
资金/应收/收款一致：PASS
```
