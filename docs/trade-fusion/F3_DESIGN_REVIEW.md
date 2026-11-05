# P2-R-FINAL F3 DESIGN REVIEW — 多会计事件与 P3 准入

- 日期：2026-11-05
- 基线：F2 检查点 `4b0e737` / schema v7 / 66 表
- 范围：F3 逐行会计事件、撤销事件关联、过账事务一致性、P3 准入测试
- 结论：**F3 代码门禁通过**；P3 会计科目/成本/凭证/总账本身未开始。

## 1. 目标与非目标

F3 只解决“把业务事实可靠地拆成 P3 可消费的事件”，不实现 P3：

| 做 | 不做 |
| --- | --- |
| 每个已过账单据行一条 `biz_accounting_event` | 会计科目、借贷方向、凭证 |
| 事件绑定父业务事件、单据/行、来源单据/行 | 移动加权/FIFO 成本计算 |
| 撤销时逐行生成反向事件并指回原事件 | 总账、试算平衡、期间结转 |
| 过账、库存、AR/AP、事件同一事务 | 报表、税务、多币种折算 |
| 成本/制证状态保持 PENDING | 自动制证、事件重放引擎 |

## 2. 事件契约

`biz_accounting_event`（V6 已建）字段：

- `parent_event_id`：本次 `document.post` / `document.void` 业务事件；
- `document_id` / `document_line_id`：单据与行；
- `event_type`：`<子类名>.line`，撤销为 `<子类名>.reversal`；
- `payload_version=1`；
- `quantity_scaled` / `amount_minor`：行快照，非负；
- `source_document_id` / `source_line_id`：退货等来源；
- `cost_status='PENDING'`、`journal_status='PENDING'`；
- `reversal_of_event_id`：撤销事件指向原事件的本地行 ID；
- `payload`：版本化 JSON（单号、类型、行号、SKU、数量、金额、来源、撤销原因）；
- 唯一键：`(document_id, document_line_id, event_type, payload_version)`。

## 3. 过账事务

`TradeDocumentService.post` 顺序：

1. 状态/期间/仓库/单据行校验；
2. 写库存、AR/AP、退款义务等业务后果；
3. `markPosted` + 状态历史；
4. `TradeAccountingEventService.recordPosted` 逐行写事件；
5. 审计记录。

第 4 步任何一行失败（唯一键、外键、数据异常）都会让整个 `inTransaction` 回滚：
单据回到 APPROVED，库存/AR/AP/成本队列/事件全部不落库。幂等键的 PENDING 记录也随事务
回滚，修复后可用同一键重试。

## 4. 撤销事务

`TradeDocumentService.voidPosted` 在反向库存/应付等业务后果之后调用
`recordReversal`：

- 逐行查找原 `.line` 事件；任何一行缺失即抛 BusinessException，整笔撤销回滚；
- 撤销事件写 `<子类>.reversal`，`reversal_of_event_id` 指向原事件；
- 原事件、原库存/资金/AR/AP 历史不删除；
- 退货/采购退货撤销仍受 F2 的退款依赖规则约束。

边界：F3 上线前已存在但没有事件契约的单据，撤销会被拒绝（不会伪造原事件）；
尚无生产商贸数据，后续如需要应做专门 backfill/迁移。

## 5. 测试策略

| 测试 | 证明 |
| --- | --- |
| `postingCreatesOneEventPerLine` | 两行 → 两事件；父事件、类型、金额、数量、PENDING |
| `returnEventsCarrySourceDocumentAndLine` | 退货事件带来源单据/行 |
| `replayDoesNotDuplicateEvents` | 同键重放不重复；异键被状态机拒绝 |
| `voidCreatesLinkedReversalEvents` | 撤销逐行生成反向事件并指回原事件 |
| `eventFailureRollsBackWholePosting` | 预置重复事件 → 过账失败；库存/AR/事件全部回滚；删除冲突后同键重试成功 |
| `voidRejectsMissingOriginalEvent` | 原事件缺失 → 撤销拒绝，单据保持 POSTED |
| `p3QueuesRemainPending` | 成本/制证队列保持 PENDING，不提前生成凭证 |

## 6. P3 准入结论

- 事件契约、行粒度、来源关联、撤销关联、事务回滚均已可验证；
- P3 可以在不修改业务单据代码的前提下消费事件，补科目/成本/凭证；
- 当前不能宣称复式会计、成本或总账完成；
- UI、自动制证、事件失败重放、历史单据 backfill 仍未实现。

## 7. 关键不变量

1. 一个已过账单据行，同一 `event_type + payload_version` 只有一条事件；
2. 事件金额/数量等于过账时行快照；
3. 撤销事件必须能指向原事件，否则撤销失败；
4. 过账、库存、往来、事件同事务；
5. 事件只写 PENDING，不伪造 READY/凭证；
6. 任何失败不删除历史，不做“补一条成功事件”掩盖。
