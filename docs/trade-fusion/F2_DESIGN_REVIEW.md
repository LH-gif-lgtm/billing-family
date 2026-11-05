# P2-R-FINAL F2 DESIGN REVIEW — 往来与资金闭环

- 日期：2026-11-05
- 基线：`1382cdb` / schema v6 / 61 表
- 实现版本：schema v7 / 66 表
- 范围：F2-A 预收预付、F2-B 供应商退款、F2-C 收付款与退款冲正、F2-D 人工抵销、F2-E 内部转账
- 结论：**F2 代码门禁通过**（正例/负例/幂等/权限/关账/故障回滚/完整回归）；F3 多事件服务、P3 及 UI 未开始，不得据此宣称 P2-R-FINAL 或整个融合工程完成。

## 1. 设计审查结论

| 项 | 原状 | F2 处理 |
| --- | --- | --- |
| 预收/预付 | 收付款只有未分配余额 | 保留收付款本金，不重复确认收入/费用；销售/采购形成 AR/AP 后人工分配 |
| 供应商退款 | 退款只有客户 OUT 方向 | `refund_direction/refund_type` 增加 IN/SUPPLIER；已付款采购退货只退多付部分 |
| 原额留痕 | 退货直接减 `original_amount_minor`，原额被无痕覆盖 | V7 重建 AR/AP：`gross_amount_minor` 不可变，`returned_minor`/`offset_minor` 单独累计 |
| 已分配冲正 | 无反向分配模型 | 分配行追加 `reversed_minor`；冲正先冲回 AR/AP 已收/已付，再反向资金流水，原单只置 VOID |
| 人工抵销 | 无凭据表 | `biz_offset` + 双侧余额调整，不写任何资金流水；同主体、余额、期间、重复校验 |
| 内部转账 | 无转账模型 | `biz_fund_transfer` + OUT/IN 两条流水；同币种、同事务、金额守恒、不计损益 |
| 退款冲正 | 无 | `biz_fund_reversal` 支持 REFUND；反向流水、退款义务恢复，原退款流水保留 |

## 2. V7 兼容迁移

新增 5 表：

- `biz_offset`：应收/应付抵销凭据（party/AR/AP/amount/status/event，AR+AP 唯一）。
- `biz_fund_transfer`：内部转账头（转出/转入账户必须不同）。
- `biz_fund_transfer_ledger`：每笔转账 OUT/IN 两条流水（transfer+direction 唯一）。
- `biz_fund_reversal`：PAYMENT/DISBURSEMENT/REFUND 冲正凭据（source_type+source_id 唯一）。
- `biz_fund_reversal_ledger`：每笔冲正一条反向资金流水。

追加列：

- `biz_receivable/biz_payable.gross_amount_minor`：原始金额，写入后不再变更。
- `biz_receivable/biz_payable.returned_minor/offset_minor`：退货/抵销累计，校验
  `original + returned + offset = gross`。
- `biz_settlement_allocation/biz_payable_allocation.reversed_minor`：已冲回分配额，
  校验 `0 <= reversed <= amount`。
- `biz_refund.refund_direction/refund_type`、`biz_refund_fund_ledger.direction`。

### 2.1 AR/AP 表重建与迁移安全

V7 必须把 `original_amount_minor > 0` 的旧 CHECK 改为允许全额退货后的 0，因此对
`biz_receivable`/`biz_payable` 做一次受控重建：

1. 新建 `*_v7` 表，复制旧值；`gross = 旧 original + 已过账退货单金额`，
   `returned = 已过账退货单金额`，从而还原 V6 时代已发生的退货；
2. 删除旧表并重命名新表，重建原索引；
3. 迁移事务前关闭 SQLite 外键检查，事务内执行脚本后立即 `PRAGMA foreign_key_check`
   全库校验；任何悬空引用使该版本整体回滚，随后恢复外键检查。

边界：V6 之前已发生但未留下已过账退货单的净额调整无法凭空还原；本迁移只依据
`biz_document` 中 `POSTED` 的 SALE_RETURN / PURCHASE_RETURN 重建，结果有测试覆盖。

## 3. F2-A 预收预付

- 预收 = `biz_payment` 未分配余额；预付 = `biz_disbursement` 未分配余额；
- 先收后销、先付后采，形成 AR/AP 后人工分配；
- 预收/预付本身不生成收入/费用；
- 支持部分分配，剩余额度可继续分配；超额、重复核销拒绝；
- **未实现自动分配策略**（按订单/最早到期自动匹配），需要业务规则后再做。

## 4. F2-B 供应商退款

- 已付款采购退货：按退货金额冲减应付原额，已付额下调到新原额；
- 多付部分生成 `biz_refund(refund_direction=IN, refund_type=SUPPLIER)`；
- 实际退款写 `biz_refund_fund_ledger` IN，不记经营收入；
- 未付款退货继续只冲减应付；
- 退款未执行时撤销退货，会取消 PENDING 退款义务并同步恢复应付已付额；
- 退款已执行时撤销退货被拒绝，必须先走退款冲正。

## 5. F2-C 收付款与退款冲正

### 5.1 收款/付款冲正

- 支持未分配、部分分配、全额分配；
- 分配行不删除，只累加 `reversed_minor`；
- 冲回后恢复 AR `received_minor`/AP `paid_minor` 与余额、状态；
- 写 `biz_fund_reversal` + `biz_fund_reversal_ledger`，方向与原资金流相反；
- 原 payment/disbursement 只置 VOID，原资金流水与核销历史保留；
- 原收付款日期所在期间 CLOSED/不存在时拒绝；
- 同键重放返回原结果，不同键重复冲正拒绝；
- 分配数据不一致时整笔事务回滚，修复后可用同一幂等键重试（已测试）。

### 5.2 退款冲正

- 仅对已实际退款（`refunded_minor > 0`）的退款义务生效；
- 反向资金流水（客户退款 OUT→IN，供应商退款 IN→OUT）；
- 恢复 `refunded_minor`/退款状态，原退款资金流水保留；
- 退款冲正后，依赖的采购退货可按 5.1 的依赖规则撤销。

## 6. F2-D 人工应收应付抵销

- 同一 party 同时有 AR/AP；
- 金额 <= 双侧余额，执行时校验当前业务期间 OPEN；
- 只调整 AR/AP 的 `original/offset/balance`，**不写资金流水**；
- 记录 `biz_offset` + 业务事件/审计；
- 同 AR/AP 只能抵销一次；同键幂等，异键重复拒绝；
- 权限在 Service 层；跨主体、超余额、零金额拒绝。

## 7. F2-E 商贸内部转账

- 转出/转入账户不同；正金额；业务期间 OPEN；
- `biz_fund_transfer` 头 + 两条 ledger（OUT/IN），同一 transfer id、同事务；
- 金额守恒、不计收入/费用；
- 同键幂等；权限不足拒绝；失败整笔回滚。

## 8. 不变量与测试映射

| 不变量 | 测试 |
| --- | --- |
| 预收/预付不重复确认收入/费用 | `TradeF2Test.prepaymentAllocatesToFutureSale/FuturePurchase` |
| 供应商退款不增加收入 | `TradeF2Test.supplierRefundForPaidPurchaseReturn` |
| 退货不覆盖原始 AR/AP | `saleReturnPreservesGrossReceivable`、`TradePayableRefundTest`、`TradeF2MigrationTest` |
| 抵销不产生资金流水 | `offsetReducesBothSidesWithoutFundLedger` |
| 冲正不删除原流水/分配 | `partiallyAllocated...`、`fullyAllocated...`、`allocatedDisbursement...` |
| 部分/全额分配、依赖、关账 | 上述 + `executedSupplierRefundBlocksReturnVoid`、`reversalRejectsClosedPeriod` |
| 幂等/权限 | `offsetIdempotency...`、`internalTransferValidation...`、`reversalIdempotent...` |
| 故障回滚与重试 | `reversalFailureRollsBackAllAllocations` |
| 退款冲正后依赖解耦 | `supplierRefundReversalUnblocksReturnVoid` |
| 内部转账守恒 | `internalTransferConservesAmount` |

## 9. 明确未完成

- F3 `biz_accounting_event` 多事件生成/过账事务设计；
- P3 会计科目、凭证、总账、成本；
- F2 的 UI、自动分配策略、部分退款冲正（当前整笔冲正已执行退款额）；
- 多币种内部转账、手续费、跨主体内部资金调拨；
- 旧系统迁移、报表、发行替换。
