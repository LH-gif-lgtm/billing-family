# P4_R3_RECONCILIATION_REPORT

## 1. 对账页

`往来资金 → 对账`：

- `TEST_POLICY_V1 / TEST`。
- `OPENING_BALANCE_UNCONFIRMED`。

应收：

- 原额。
- 已收。
- 已退。
- 已抵销。
- 未收余额。
- 未分配收款。

应付：

- 原额。
- 已付。
- 已退。
- 已抵销。
- 未付余额。
- 未分配付款。

资金：

- 资金净额。
- 资金账户净额合计。
- 统一流水净额。
- 差异。

差异计算：

```text
应收差异 = 应收余额 - (原额 - 已收 - 已退 - 已抵销)
应付差异 = 应付余额 - (原额 - 已付 - 已退 - 已抵销)
资金差异 = 账户净额合计 - 统一资金流水净额
```

差异只显示，不自动修平、不生成调整凭证。

## 2. 数据来源

- `TradeSettlementRepository.receivableTotals`
- `TradePayableRepository.payableTotals`
- `sumOpenReceivableBalance`
- `sumOpenPayableBalance`
- `sumUnallocatedReceipts`
- `sumUnallocatedDisbursements`
- `TradeFundLedgerRepository.netAll/netForAccount`

## 3. 验证

GUI 付款 E2E：

- 应付原额 1500。
- 已付 1300。
- 未付 200。
- 未分配付款 100。
- 资金净额 -1300。
- 应收 0。
- 差异为 0。

截图 `r3-08-reconciliation.png`。

## 4. 限制

- 期初余额未确认，因此不输出“期初 + 本期 = 期末”的完整资金等式。
- 没有跨期/账龄/汇率对账。
- 没有差异自动修复或调整凭证。
- 没有把 23/25 历史账套纳入本页。

## 5. 结论

```text
应收对账：PASS
应付对账：PASS
资金对账：PASS
差异只读：PASS
期初：OPENING_BALANCE_UNCONFIRMED
```
