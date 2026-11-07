# P4_R3_FUND_CENTER_REPORT

## 1. 资金账户

`往来资金 → 资金账户`：

- 编码、名称、类型、币种。
- 资金净额（`TradeFundLedgerRepository.netForAccount`）。
- 状态。
- 新增资金账户。

余额来自资金流水合计，UI 不直接修改余额。

## 2. 统一资金流水

`往来资金 → 资金流水`：

- 账户筛选。
- 类型筛选：
  - 客户收款。
  - 供应商付款。
  - 内部转账。
  - 退款。
  - 资金冲正。
- 日期筛选。
- 分页（本页 20，上一页/下一页）。
- 显示时间、账户、类型、方向、金额、来源单号、往来单位。
- 期初余额明确显示 `OPENING_BALANCE_UNCONFIRMED`。

## 3. 数据来源

`TradeFundLedgerRepository.listEntries` 使用 SQL CTE `UNION ALL`：

```text
biz_fund_ledger               -> CUSTOMER_RECEIPT
biz_disbursement_fund_ledger  -> SUPPLIER_PAYMENT
biz_fund_transfer_ledger      -> INTERNAL_TRANSFER
biz_refund_fund_ledger        -> REFUND
biz_fund_reversal_ledger      -> REVERSAL
```

每类保留原始方向/金额/来源单号/业务事件；不合并成简单收入/支出净额。

## 4. 验证

GUI 付款 E2E：

- 三笔供应商付款 800/500/100。
- 资金流水筛选“供应商付款”，显示三笔 OUT。
- 资金账户净额 -1300（预付款 100 另计）。
- 对账页 `accountNet` 与统一流水净额一致。

性能测试：

- 1000 笔收款流水，分页 offset 980 查询 2ms。

截图：

- `r3-06-fund-flow.png`
- `r3-06b-fund-accounts.png`
- `r3-08-reconciliation.png`

## 5. 限制

- 没有内部转账/退款 GUI 入口；只展示已有流水。
- 没有“现金费用”流水类型；历史 FC 现金费用未导入，也不冒充供应商付款。
- 资金流水没有总记录数，只显示当前页与上一页/下一页。
- 资金账户编辑/停用 UI 未实现。
- 期初余额未确认，不默认为 0 后宣称真实余额。

## 6. 结论

```text
资金账户净额：PASS
统一资金流水：PASS
类型区分：PASS
来源追溯：PASS
资金分页：PASS（Service 性能 + GUI 小样本）
期初余额：OPENING_BALANCE_UNCONFIRMED
```
