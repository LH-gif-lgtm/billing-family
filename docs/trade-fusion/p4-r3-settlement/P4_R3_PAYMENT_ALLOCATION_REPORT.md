# P4_R3_PAYMENT_ALLOCATION_REPORT

## 1. 付款核销

`TradeActionDialogs.allocatePayable`：

- 选择付款单。
- 列出同一供应商未核销应付。
- 输入本次核销金额。
- 显示付款金额、已分配、未分配。
- 调用 `TradePayableService.allocate`。

服务规则：

- 核销金额 > 0。
- 不超过付款未分配余额。
- 不超过应付余额。
- 付款与应付必须同一供应商。
- 幂等键。
- 同一事务：
  - 写 `biz_payable_allocation`；
  - 更新付款已分配；
  - 更新应付已付/余额/状态；
  - 写业务事件；
  - 写审计。

## 2. 业务样例

两张应付：

```text
AP1 1000.00
AP2 500.00
```

付款 1：800.00

- AP1 核销 800.00 → AP1 剩 200.00。

付款 2：500.00

- AP1 核销 200.00 → AP1 CLOSED。
- AP2 核销 300.00 → AP2 剩 200.00。

结果：

```text
AP1 = 0
AP2 = 200
未分配付款 = 0
资金净额 = -1300
```

预付款：

```text
付款 100.00，未分配 100.00
核销 AP2 100.00 → AP2 剩 100.00
冲正该付款 → AP2 恢复 200.00，资金净额 -1300，付款 VOID
```

## 3. 异常

`SupplierPaymentLifecycleTest` 覆盖：

- 超额核销。
- 零核销。
- 负数核销。
- 跨供应商核销。
- 并发核销同一应付：两个 300 付款只有一个成功。
- 冲正后应付恢复。
- 付款幂等。
- 停用供应商/账户。

## 4. GUI 证据

- `r3-03-allocate-1.png`
- `r3-04-allocate-2.png`
- `r3-05-allocate-3.png`
- `r3-01b-ap-detail.png`
- `r3-05b-payment-detail.png`

## 5. 限制

- 一次核销只对一张应付；多应付通过多次核销完成。
- 预付款冲正未开放 GUI；Service 测试覆盖。
- 付款备注不进入核销记录，只在付款审计摘要。

## 6. 结论

```text
部分付款：PASS
多应付分配：PASS
预付款/未分配：PASS
超额/跨供应商：PASS（拒绝）
并发核销：PASS
冲正边界：PASS（Service）
```
