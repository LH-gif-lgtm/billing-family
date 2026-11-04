# P2-R DESIGN REVIEW — 反向业务、应付付款与 P3 事件契约

- 日期：2026-11-04
- 基线：`4cc2d25` / schema v4 / 50 表
- 目标：补齐 P2 核心的应付、付款、退款和反向业务；为 P3 成本/会计定义稳定事件契约
- 结论：本轮实现 **R1 退款/反向 + R2 应付/付款 + P3 事件契约**；订单履约与库存特殊单据作为后续子批，不在本轮伪装完成

## 1. 现有结构审查

| 项 | 现状 | 问题 |
| --- | --- | --- |
| `biz_document` | DRAFT→SUBMITTED→APPROVED→POSTED→VOIDED；采购/销售/退货可过账 | 订单、调拨、盘点等尚未独立过账；`VOIDED` 不是反向流水 |
| `biz_document_link` | SOURCE/RETURN_OF/SETTLEMENT | 可支持来源/退货；尚无退款/冲销 link 类型 |
| `biz_stock_ledger`/`balance` | 流水 + SKU×仓库结存，负库存拦截 | 调拨/盘点/报损等尚无可复用目标仓库/差异模型 |
| `biz_receivable` | 销售应收；`received<=original`；余额=原额-已收 | 未记录退货调整/退款；已收款退货无法安全表达 |
| `biz_payment` | 收款；资金 IN；核销分配 | 无付款/退款方向；不能直接复用为供应商付款 |
| `biz_settlement_allocation` | 收款→应收 | 只能 AR，不能 AP；无退款分配 |
| `biz_fund_ledger` | 收款资金 IN；payment_id 非空 | 付款/退款需要独立来源 |
| `biz_cost_pending`/`journal_pending` | 过账写 PENDING | 缺少统一事件契约字段/版本/来源明细/冲销关联 |
| 幂等/事务 | 已有 `IdempotencyService`/`TxManager` | 可复用于应付/付款/退款；需保持同一事务边界 |

## 2. 本轮数据结构（V5）

新增：

- `biz_payable`：采购应付（document_id UNIQUE、原额/已付/余额/状态）。
- `biz_disbursement`：供应商付款（独立编号、资金账户、未分配额/状态）。
- `biz_payable_allocation`：付款→应付分配，UNIQUE(disbursement,payable)。
- `biz_refund`：销售退货产生的退款义务/退款执行（amount/refunded/status/fund/event）。
- `biz_refund_fund_ledger`：退款资金 OUT 流水，独立于收款流水。
- `biz_disbursement_fund_ledger`：供应商付款资金 OUT 流水。
- `biz_business_event` 追加：`payload_version`、`source_document_id`、`source_line_id`、`cost_status`、`journal_status`、`reversal_of_event_id`、`event_payload`。

兼容迁移：V4 → V5 追加表/列，不改已有家庭表，不重建数据库；V2/V3/V4→V5 连续迁移测试。

## 3. 应收/退货/退款语义

销售退货过账时：

```text
newOriginal = max(original - returnAmount, 0)
newReceived = min(received, newOriginal)
overpaid    = received - newReceived
```

- 更新应收原额/已收/余额；
- `overpaid > 0` 时创建 `biz_refund` PENDING（退款义务），**不在退货时自动记资金 OUT**；
- 退款执行由 `TradeRefundService` 单独写入 `biz_refund_fund_ledger`；
- 部分退款更新 `refunded_minor/status`；
- 重复退款/超额退款拒绝；
- 退款失败整体回滚；
- 退货不重复冲减收入：退货事件与退款事件分离。

## 4. 应付/付款语义

- 采购过账且存在往来单位时创建唯一 `biz_payable`；
- 付款独立 `biz_disbursement`，资金 OUT；
- 付款→应付分配支持部分/多对一/一对多；
- 分配上限：付款未分配额、应付余额；
- 重复分配 UNIQUE；超额拒绝；
- 采购退货（未付款）冲减应付；已付款退货走退款/冲销待定，不静默改余额；
- 预付款=未分配 `biz_disbursement`；预收款=未分配 `biz_payment`，不自动确认收入。

## 5. P3 事件契约

每个影响库存/资金/往来的事件记录：

- event_id / payload_version；
- source_document_id / source_line_id；
- cost_status / journal_status（PENDING/READY/FAILED）；
- reversal_of_event_id（冲销链）；
- event_payload（版本化 JSON 摘要）。

不在本轮生成正式成本或会计凭证；P3 必须消费该契约，未完成成本/制证不得视为完成。

## 6. 明确未在本轮完成

- 采购订单/销售订单与入库/出库拆分；
- 部分收货/发货、订单关闭；
- 调拨、盘点、报损报溢、其他收发货、领料、调价；
- 已付款采购退货退款、人工应收应付抵销；
- 预收/预付自动分配到未来单据（当前保留未分配余额，由后续服务分配）；
- FIFO/移动加权成本、正式总账/报表。

这些列为后续 P2-R 子批，不以接口或空表冒充完成。

## 7. 不变量

- 反向业务必须有来源/原因/权限/审计；
- 退款/付款不得删除原流水；
- 应收/应付/分配不超额；
- 退款与退货分离；收款/付款与核销分配分别记账；
- 未分配预收/预付可核对；
- 已过账原记录保留；
- 所有关键写入事务 + 幂等；
- 未完成成本/制证只保留 PENDING。
