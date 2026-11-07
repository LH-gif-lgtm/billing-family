# P4_R4_AR_AP_REPORT

## 1. 应付（采购退货）

`applyReturn` 逻辑：

```text
newOriginal = oldOriginal - returnAmount
newReturned = oldReturned + returnAmount
newPaid     = min(oldPaid, newOriginal)
overpaid    = oldPaid - newPaid
```

- `overpaid > 0` 时创建 `SUPPLIER/IN` 退款义务。
- 应付余额 = 原额 - 已付 - 已退 - 抵销。
- 冲正 `restorePayableForReturn` 恢复原额、已付、退货累计。

测试：

```text
原应付 50.00，已付 50.00，退货 15.00
→ 原额 35.00，已付 35.00，退款义务 15.00
```

## 2. 应收（销售退货）

```text
newOriginal = oldOriginal - returnAmount
newReturned = oldReturned + returnAmount
newReceived = min(oldReceived, newOriginal)
overpaid    = oldReceived - newReceived
```

- `overpaid > 0` 时创建 `CUSTOMER/OUT` 退款义务。
- 应收余额 = 原额 - 已收 - 已退 - 抵销。
- 冲正 `restoreReceivableForReturn` 恢复原额、已收、退货累计。

测试：

```text
原应收 100.00，已收 100.00，退货 30.00
→ 原额 70.00，已收 70.00，退款义务 30.00
冲正后退货 → 原额 100.00，已收 100.00，已退 0
```

## 3. GUI E2E 数字

```text
采购 100.00，付款 100.00，采购退货 15.00
→ AP 原额 85.00，已付 85.00，供应商退款义务 15.00
销售 100.00，收款 100.00，销售退货 30.00
→ AR 原额 70.00，已收 70.00，客户退款义务 30.00
退款冲正 + 销售退货冲正后
→ AR 原额 100.00，已收 100.00，已退 0
```

## 4. 边界

- 期初余额未确认：`OPENING_BALANCE_UNCONFIRMED`。
- 不支持应付/应收与退款义务自动抵销。
- 不支持多张退货合并成一条退款义务。
