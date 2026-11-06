# P3C-P2 黄金样本汇总

- 日期：2026-11-06
- 来源：25.mdb（只读副本）+ 既有 reference CSV
- 结论：**PARTIAL**。采购/销售/资金/库存/成本五条主链有真实数字；应收应付/期初/退货/费用类型未闭合。

## 1. 总表

| 领域 | 指标 | 值 | 证据 | 状态 |
|---|---|---:|---|---|
| 采购 | 已审单 | 541 | `p_purchase` state=1 | VERIFIED |
| 采购 | 商品行 | 702 | `p_purchasepart` | VERIFIED |
| 采购 | 数量 | 18,339.0000 | SUM(aquantity) | VERIFIED |
| 采购 | 行金额 | 330,478.70 | SUM(sumamount) | VERIFIED |
| 采购 | 退货 | 0 | billkind=2 无行 | NOT_APPLICABLE（25） |
| 销售 | 已审单 | 707 | `s_sale` state=1 | VERIFIED |
| 销售 | 非审单 | 1 | state=0 | VERIFIED |
| 销售 | 已审商品行 | 940 | `s_salepart` join state=1 | VERIFIED |
| 销售 | 已审数量 | 18,221.0000 | SUM(aquantity) | VERIFIED |
| 销售 | 已审行金额 | 498,177.50 | SUM(sumamount) | VERIFIED |
| 销售 | 收款 | 470,492.50 | `a_charge`/`bill_money` | VERIFIED |
| 销售 | 本期销售-收款差 | 27,685.00 | 计算 | 未闭合（期初/余额未知） |
| 资金 | 收入 | 469 笔 / 470,492.50 | `bill_money` ioflag=1 | VERIFIED |
| 资金 | 支出 | 104 笔 / 18,865.50 | `bill_money` ioflag=-1 | VERIFIED |
| 资金 | 净流入 | 451,627.00 | 收入-支出 | VERIFIED |
| 资金 | 期初/期末 | UNKNOWN | 账户0 vs 旧报表冲突 | BLOCKED |
| 库存 | 流水净数量 | 118.0000 | bill_goods 入-出 | VERIFIED |
| 库存 | 流水净金额 | 1,182.08 | bill_goods 入-出 | VERIFIED |
| 库存 | 商品/仓库 | 44 / 1 | B_goods/B_WareHouse | VERIFIED |
| 成本 | 商品成本方法 | 44 MAVG / 0 FIFO | B_goods.costtypeid | VERIFIED（当前配置） |
| 成本 | 销售成本 | 329,296.62 | bill_goods ioflag=-1 | VERIFIED |
| 成本 | 毛利 | 168,880.88 | 498,177.50-329,296.62 | VERIFIED |
| 成本 | 104 成本单据 | 104 | cost-summary | PARTIAL（关系待映射） |
| 旧凭证 | 真实复式凭证 | 0 | 无凭证表/文档 | VERIFIED NONE |

## 2. 核心恒等式

```text
采购入库 330,478.70
= 销售成本 329,296.62
+ 期末库存 1,182.08
差额 0.00
```

```text
已审销售 498,177.50
- 已审收款 470,492.50
= 本期差额 27,685.00（不是期末应收）
```

```text
收入 470,492.50 - 支出 18,865.50 = 净流入 451,627.00
```

## 3. 数据质量结论

- 采购、销售、库存/成本主链在 25 账套内闭合；
- 旧报告把销售成本 329,296.62 误当销售额，造成 141,195.88 的错误差额；
- 客户/供应商余额、期初资金、期初库存、退货、税额、折扣、费用类型仍不足；
- 旧系统无真实复式凭证，不能伪造 A 类历史凭证。

## 4. 黄金样本使用边界

- 可用于验证 Billing 成本/库存/销售/采购算法的**测试样本**；
- 不能直接作为正式迁移数据；
- 迁移必须使用 C 类转换记录，并保留来源、基准日、确认人和差异登记。
