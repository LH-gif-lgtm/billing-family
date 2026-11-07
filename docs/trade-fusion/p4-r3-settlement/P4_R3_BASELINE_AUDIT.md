# P4_R3_BASELINE_AUDIT

- 日期：2026-11-07
- 分支：`feature/trade-fusion-p4-r1-closure`
- 起始 HEAD：`b6197d07d6573ae8c45cb4a404f80da0022ad65c`
- Schema：V13 / 82 表（未升级）
- Java：21
- JavaFX：21.0.12
- SQLite：3.53.4.0

## 1. 起始状态

```text
?? billing-acceptance/
?? docs/merge-analysis/
?? docs/project-cleanup/
```

用户原有未跟踪目录未触碰。

## 2. 已有能力

### 应付/付款 Service

- `TradePayableRepository`：
  - 应付读取、汇总、打开应付。
  - 付款/供应商付款单。
  - 付款核销分配。
  - 付款冲正恢复。
- `TradePayableService`：
  - `recordDisbursement`
  - `allocate`
  - `openPayables`
  - `disbursement`
- `TradeReversalService.reverseDisbursement`：
  - 冲回全部分配；
  - 恢复应付已付/余额；
  - 反向资金流水；
  - 原付款置 VOID。
- `TradeOffsetService`：应收应付人工抵销，不产生资金流水。

### 应收/收款 Service

- `TradeSettlementRepository`：
  - 应收读取、打开应收、收款、核销分配、冲回。
  - 资金流水。
- `TradeSettlementService`：
  - `recordReceipt`
  - `allocate`
  - `openReceivables`
  - `payment`
- 应收在销售出库过账时生成；每张出库单一张应收。

### 资金

- `biz_fund_account`：CASH/BANK/WECHAT/ALIPAY/OTHER。
- 收款：`biz_fund_ledger`。
- 付款：`biz_disbursement_fund_ledger`。
- 转账：`biz_fund_transfer_ledger`。
- 退款：`biz_refund_fund_ledger`。
- 冲正：`biz_fund_reversal_ledger`。
- `TradeFundLedgerRepository.netForAccount` 计算单账户净额。

## 3. 已有 GUI

- 采购订单/审核/入库。
- 销售订单/审核/出库。
- 应收列表（固定 LIMIT 500）。
- 收款/核销。
- 资金账户。
- 应付只读表（固定 200）。

## 4. 本轮缺口

| 能力 | 起始状态 |
|---|---|
| 应付中心筛选/分页 | 不存在（固定 listAll 200） |
| 供应商付款 GUI | 不存在 |
| 付款核销 GUI | 不存在 |
| 预付款/未分配付款页面 | 不存在 |
| 应收 DB 分页 | 不存在（固定 500） |
| 收款 DB 分页 | 仅固定 500 |
| 统一资金流水 | 不存在 |
| 往来中心 | 不存在 |
| 对账中心 | 不存在 |
| 资金账户编辑/停用 | 不存在 |
| 付款备注结构化列 | 不存在；本轮用审计摘要 |
| 收款方式独立列 | 不存在；用资金账户类型 |

## 5. 业务契约确认

```text
采购入库过账 -> 生成应付
销售出库过账 -> 生成应收
付款登记 -> 资金 OUT，不直接改应付
付款核销 -> 减少付款未分配 + 减少应付余额
收款登记 -> 资金 IN，不直接改应收
收款核销 -> 减少收款未分配 + 减少应收余额
付款/收款冲正 -> 反向流水 + 恢复往来余额 + VOID
```

未修改该契约。

## 6. 保护资产

起始 SHA-256 与 P4-R2 结束一致：

```text
release-personal Billing.exe 0bb30c47…f91
release-personal billing.jar 124fb674…c8c
dist Billing.exe             91278cf4…053
dist billing.jar             a10e6148…f3b
dist data/billing.db         dffde84c…be3
data/billing.db              c00d9065…d5ae
```

旧原件清单 112 个。

## 7. 结论

```text
基线读取：PASS
Schema 稳定性：V13 未改
后台 Service：已具备应付/付款/应收/收款/冲正
主要缺口：产品化 GUI、分页、统一流水、往来/对账
```
