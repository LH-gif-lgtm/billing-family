# P2-V4 DESIGN — 统一单据、状态机与正式过账

- 日期：2026-11-04
- 基线：`fee6505` / schema v3 / 34 表
- 范围：V4 单据核心；V5/V6 的采购销售库存与应收收款在同一批代码中逐步接入
- 状态：设计冻结，开始编码

## 1. 现有基础

- V3：单一经营主体、仓库、单位/换算、商品/SKU/条码、往来单位、商贸资金账户；
- `platform_idempotency` + `IdempotencyService`（事务化、重启可识别、并发只执行一次）；
- `biz_business_event` + `biz_audit_event` + `TradeAuditService`；
- 主数据 Repository 不做事务提交，Service 负责 `TxManager`。

## 2. V4 表（16 张）

| 表 | 用途 |
| --- | --- |
| `biz_operator` | 商贸操作员；可关联家庭 identity，但不建跨域外键 |
| `biz_operator_permission` | 操作员 × 模块 × 操作授权 |
| `biz_period` | 业务期间 OPEN/CLOSED；过账只允许 OPEN 期间 |
| `biz_document_number_sequence` | 按单据类型 + 年月分配编号 |
| `biz_document` | 单据头、状态、金额/数量、来源单、事件、操作员、版本 |
| `biz_document_line` | 单据行 + 交易时单位/换算/价格/描述快照 |
| `biz_document_status_history` | 状态迁移历史（不可覆盖） |
| `biz_document_link` | 来源/退货/结算关联 |
| `biz_stock_ledger` | 权威库存流水 |
| `biz_stock_balance` | SKU×仓库结存；禁止负库存 |
| `biz_cost_pending` | 待成本核算行；不得用零成本冒充 |
| `biz_journal_pending` | 待自动制证事件；P3 前不生成正式凭证 |
| `biz_receivable` | 销售形成的应收及余额 |
| `biz_payment` | 收款单/资金流入 |
| `biz_settlement_allocation` | 收款→应收核销分配 |
| `biz_fund_ledger` | 商贸资金流水（与家庭资金隔离） |

## 3. 状态机

统一单据生命周期：

```text
DRAFT -> SUBMITTED -> APPROVED -> POSTED -> VOIDED
```

- `DRAFT`：草稿，不产生库存/往来/资金后果；
- `SUBMITTED`：已提交，等待审核；
- `APPROVED`：审核通过，尚未过账；
- `POSTED`：已过账，库存/应收/资金已生效；
- `VOIDED`：已撤销，必须有反向库存/应收处理与原因。

“保存”“审核”“过账”“收款”“履约完成”分开记录；不把收款状态塞进单据状态。
V4 只实现 DRAFT/SUBMITTED/APPROVED/POSTED/VOIDED 主链；收款由 `biz_payment` 独立状态表达。

## 4. 正式过账

`TradeDocumentService`：

- `createDraft(operatorId, command, idempotencyKey)`
- `submit/approve`
- `post(documentId, operatorId, idempotencyKey)`
- `voidPosted(documentId, operatorId, reason, idempotencyKey)`

过账事务：

1. 校验操作员/权限/状态/期间/明细/来源单；
2. 校验库存（销售出库/采购退货）；
3. 写库存流水 + 更新结存；
4. 采购：写待成本/待制证；销售：写应收 + 待成本/待制证；
5. 更新单据状态/版本/过账人/时间；
6. 写状态历史、业务事件、审计；
7. 通过 `IdempotencyService` 保存结果；失败整体回滚。

重复请求/提交后响应丢失：相同幂等键返回原 `document:<id>`，不重复变动库存/应收。

## 5. 权限

- 操作员由 `biz_operator` 表示；`identity_id` 可为空（测试身份），生产 UI 后续绑定家庭身份；
- 权限按 `TradeModule` × `TradeOperation` 存储；
- Service 层每次创建/提交/审核/过账/撤销/收款/核销都调用 `TradeAuthorizationService.require`；
- 未授权抛 `TradeAccessDeniedException`；
- 不以“永久管理员”绕过；测试必须显式创建操作员并授权。

## 6. 成本/制证接口

- 采购/销售过账只写 `biz_cost_pending`，状态 `PENDING`；不虚构移动加权/FIFO 成本；
- 写 `biz_journal_pending`，状态 `PENDING`；P3 前不生成正式凭证；
- 销售毛利/成本在 P3 前不可宣称完成；
- 已收款销售退货若涉及退款，V5 只实现未收款/未核销退货；已收款退货退款登记为 OPEN_ISSUE，不静默改余额。

## 7. V5 采购/销售/库存

- 采购收货：库存 IN、结存增加、待成本/待制证；
- 销售出库：库存 OUT、结存减少、应收形成、待成本/待制证；
- 负库存：数据库 CHECK + Service 双重拒绝；
- 退货：必须有来源单和 `RETURN_OF` link；按来源行累计已退数量，超额拒绝；
- 草稿不写库存；过账重复不重复写。

## 8. V6 应收/收款/核销

- 销售过账生成唯一应收（document_id UNIQUE）；
- 收款单独立编号/状态；资金流水写 `biz_fund_ledger`；
- 核销分配写 `biz_settlement_allocation`，支持：
  - 一收款多应收；
  - 多收款一应收（不同 payment 行）；
  - 部分核销；
  - 未分配收款；
- 约束：核销额 <= 收款未分配额；<= 应收余额；同 payment+receivable 不重复；超额拒绝；
- 收款不等于再次确认销售收入；资金流水与 AR 更新同事务。

## 9. 数据不变量

- 有效业务事件不得重复过账；
- `biz_stock_balance` = 流水净额（重算可核对）；
- 库存结存不得为负；
- 草稿不产生库存/AR/资金；
- 已过账记录不得无痕修改；
- 退货必须有来源关系；
- 核销不超余额；
- 操作员权限在 Service 层强制；
- 审计/业务事件可追溯。

## 10. 验收

- V3→V4 迁移，V2→V4 连续迁移；
- 状态机正反例；
- 权限正反例；
- 采购/销售过账、负库存、幂等、重启；
- 退货/撤销；
- 收款部分/多对多核销、超额/重复拒绝；
- 备份/忙锁/隔离；
- 全量 `mvn -B clean verify`；
- 受保护资产/日志复核；
- 不宣称 P3 成本/会计/报表完成。
