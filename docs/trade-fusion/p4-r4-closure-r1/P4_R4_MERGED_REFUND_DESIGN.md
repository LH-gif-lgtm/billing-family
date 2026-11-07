# P4_R4_MERGED_REFUND_DESIGN

## 1. 现有模型审计

| 表 | 现状 | 限制 |
|---|---|---|
| `biz_refund` | 一条退货一条退款义务，`return_document_id UNIQUE` | 不能表达一笔资金对应多条义务 |
| `biz_refund_fund_ledger` | 每条实际退款流水绑定一个 `refund_id` | 一次资金流只能落在一个义务上 |
| `biz_fund_reversal` | 按 `REFUND + refund_id` 唯一 | 只能冲正单义务退款 |
| `biz_refund.refunded_minor` | 义务累计已退 | 没有分配明细，无法反向恢复部分来源 |

结论：不能在现有 `biz_refund` 上直接加“多对多”，否则会破坏“退货义务唯一来源”语义。需要新增退款单头、分配表和冲正表；旧 `biz_refund` 保持为退货义务。

## 2. 目标模型（V14）

### 2.1 `biz_refund_payment` 退款单/实际资金事实

```text
id
refund_no UNIQUE
refund_type CUSTOMER/SUPPLIER
refund_direction OUT/IN
party_id
fund_account_id
refund_date
total_amount_minor
allocated_minor
unallocated_minor
status POSTED/VOID
operator_id
business_event_id
remark
created_at / updated_at
CHECK allocated + unallocated = total
```

一笔退款单 = 一次实际资金流；供应商为 IN，客户为 OUT。

### 2.2 `biz_refund_payment_allocation` 分配

```text
id
refund_payment_id
refund_obligation_id -> biz_refund.id
amount_minor
reversed_minor DEFAULT 0
created_at
UNIQUE(refund_payment_id, refund_obligation_id)
CHECK reversed_minor <= amount_minor
```

同一退款单只能分配给同一 party、同一 refund_type 的多条义务。

### 2.3 `biz_refund_payment_reversal` 退款单冲正

```text
id
reversal_no UNIQUE
refund_payment_id UNIQUE
amount_minor
reason
operator_id
business_event_id
created_at
```

只允许整笔退款单冲正；冲正后退款单 `status=VOID`，分配 `reversed_minor=amount_minor`，义务 `refunded_minor` 恢复。

### 2.4 资金流水扩展

`biz_refund_fund_ledger` 增加：

```text
refund_payment_id          -> biz_refund_payment.id
refund_payment_reversal_id -> biz_refund_payment_reversal.id
```

- 退款单执行：一行正向资金流水，`refund_payment_id` 非空；`refund_id` 取第一条分配的义务（兼容旧查询）。
- 退款冲正：一行反向资金流水，`refund_payment_reversal_id` 非空，方向与原方向相反。
- 旧单义务退款：`refund_payment_id/reversal_id` 为空，原路径不变。

## 3. 迁移与兼容

- V14 只追加表和可空列，不重建现有表。
- 旧 `biz_refund`、旧退款流水、旧冲正记录原样保留。
- 新退款单只由新 API 创建；旧义务仍可通过旧单笔退款路径处理。
- 新退款单冲正使用新 API；旧义务如已参与新退款单，禁止走旧单笔冲正，提示使用退款单冲正。
- 旧数据库升级时无需回填退款单；历史退款继续以“义务已退金额 + 旧流水”展示。
- V14 不改变 V13 的应收/应付、库存、成本表。

## 4. 业务规则

1. 一笔退款单只允许同一 `refund_type`、同一 `party_id`。
2. 不允许客户退款与供应商退款混合。
3. 不允许跨客户/跨供应商。
4. 每条义务分配金额 > 0，且 <= 剩余可退。
5. 同一退款单不能重复分配同一义务。
6. 分配合计必须等于退款单总额；本轮 `unallocated_minor=0`，不开放无来源预付款。
7. 支持部分退款：同一义务可被多张退款单逐步结清。
8. 退款单、分配、义务累计、资金流水、审计同一事务。
9. 退款单冲正只整笔冲正；冲正后分配全部标记 reversed，义务恢复。
10. 幂等键绑定退款类型、往来单位、账户、日期、分配明细。

## 5. 事务边界

```text
Idempotency.execute
  └─ TxManager.inTransaction
       ├─ 校验 party/type/义务/剩余金额
       ├─ insert refund_payment
       ├─ insert allocations
       ├─ 逐条 applyRefund(obligation)
       ├─ insert refund_fund_ledger (正向)
       ├─ operation_event + audit
       └─ commit
```

退款单冲正同理：校验期间、写 reversal、写反向流水、标记分配、恢复义务、更新退款单 VOID、审计，全部一个事务。

## 6. 唯一约束与幂等

- `refund_no` 唯一。
- `(refund_payment_id, refund_obligation_id)` 唯一。
- `refund_payment_reversal.refund_payment_id` 唯一。
- 退款执行幂等键包含退款类型、party、账户、日期、分配义务/金额。
- 冲正幂等键包含退款单和原因。

## 7. UI

退款中心增加“退款单”视图：

- 退款单号、类型、往来单位、日期、总额、已分配、未分配、状态。
- 详情显示分配到的退货单和金额。
- “合并退款”从退款义务多选生成退款单。
- “冲正退款单”整笔冲正。

旧“退款义务”视图保留，用于查看未结义务和执行旧单笔退款。

## 8. 结论

```text
需要 V14：是
新增表：3（退款单、分配、退款单冲正）
修改表：1（退款资金流水加两个可空外键列）
旧数据迁移：不回填，旧路径兼容
事务边界：单事务
```
