# P4_R4_RECONCILIATION_REPORT

## 1. 独立复算

`ReturnRefundReconciliationTest` 使用真实 Service + Repository 数据，独立计算：

- 采购净数量 = 原采购数量 - 已过账采购退货数量。
- 销售净数量 = 原销售数量 - 已过账销售退货数量。
- 应付：`gross - paid - returned - offset = balance`。
- 应收：`gross - received - returned - offset = balance`。
- 库存余额 = 各仓库实际余额；成本池数量 = 库存数量。
- 质量记录数量合计 = 销售退货数量。
- 资金净额 = 收款 - 付款 + 退款 + 转账 + 资金冲正。

## 2. 场景结果

```text
采购 20，采购退货 2+3 → 净 15
销售 10，销售退货 2+3 → 净 5
AP：gross 10000，paid 7500，returned 2500 → balance 0
AR：gross 10000，received 5000，returned 5000 → balance 0
主仓 8，破损仓 2，合计 10
主仓成本 4000，破损仓成本 1000；成本池数量 = 库存数量
质量记录 2 条，数量合计 50000 scaled = 退货 5
退款：供应商 10+10；客户 20+20
资金净额 = -2000
```

## 3. 修复

- 修正 R3 对账页公式：原先把 `returned_minor` 从已扣减的净原额中再次扣除，导致退货后出现假差异。
- 现在按 `gross = 净原额 + 已退 + 已抵销` 重建原始总额，再计算差异；页面同时显示原始总额/净原额。
- 未自动修平任何差异。

## 4. 结论

```text
采购/销售净数量：PASS
库存/成本数量：PASS
AR/AP 公式：PASS
质量数量：PASS
退款分配：PASS
资金净额：PASS
```
