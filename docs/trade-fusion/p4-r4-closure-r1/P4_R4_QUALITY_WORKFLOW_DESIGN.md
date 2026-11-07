# P4_R4_QUALITY_WORKFLOW_DESIGN

## 1. 现状

- 销售退货只有文档级 `QualityDisposition`：可售/待检/破损/不可售。
- 非可售退货进入独立处置仓，但没有持久化质检状态、质检人、质检时间、结果和转仓历史。
- 质量状态只能靠仓库推断，无法对“待检商品”做列表、重复质检防护和冲正安全判断。

## 2. 目标

在 V14 中增加持久化质量记录，不伪造质量字段到库存表，不绕过库存台账和成本引擎。

### 2.1 `biz_document.quality_disposition`

退货单头新增可空列：

```text
SELLABLE / PENDING_INSPECTION / DAMAGED / UNSALEABLE
```

采购退货为 NULL；销售退货由 `TradeReturnService` 写入。

### 2.2 `biz_return_quality`

每条销售退货行一条质量记录：

```text
id
return_document_id
return_line_id UNIQUE
source_document_id
source_line_id
sku_id
quantity_scaled
initial_status
status
initial_warehouse_id
current_warehouse_id
source_warehouse_id
inspected_by
inspected_at
inspection_note
transfer_document_id
version
created_at / updated_at
```

状态：

```text
PENDING_INSPECTION
SALEABLE
DAMAGED
UNSALEABLE
CANCELLED
```

`INSPECTED` 不单独存储：终态 + `inspected_at` + 质检事件已表达“已检”；避免引入无法驱动库存的中间空状态。

### 2.3 `biz_return_quality_event`

```text
id
quality_id
from_status
to_status
quantity_scaled
from_warehouse_id
to_warehouse_id
transfer_document_id
operator_id
reason
business_event_id
created_at
```

## 3. 过账时

销售退货过账同一事务内：

1. 库存按退货单仓库入库（可售=来源仓；待检/破损/不可售=处置仓）。
2. 成本按原销售成本入库。
3. 为每条退货行创建质量记录：
   - 可售 → SALEABLE
   - 待检 → PENDING_INSPECTION
   - 破损 → DAMAGED
   - 不可售 → UNSALEABLE
   - 旧数据无 disposition → SALEABLE
4. 创建质量事件（from=NULL，to=initial）。

同一退货行不能重复创建质量记录（`return_line_id UNIQUE`）。

## 4. 质检流转

仅 `PENDING_INSPECTION` 可质检：

```text
PENDING_INSPECTION
  ├─ SALEABLE   → 转回原来源仓
  ├─ DAMAGED    → 转到指定破损仓
  └─ UNSALEABLE → 转到指定不可售仓
```

- 质检通过/破损/不可售都创建正式 `TRANSFER` 调拨单（来源=当前处置仓，目标=目标仓）。
- 调拨单走 `TradeStockTransferService`：库存 OUT + IN、成本转移、库存流水、成本分录。
- 质检服务只更新质量状态/仓库/质检人/时间/备注，不直接改库存余额。
- 目标仓必须有效，且与当前仓不同。
- 可售目标固定为原来源仓，防止把待检库存随意转入其他可售仓。
- 质检事件写业务事件、操作人、原因和时间。

## 5. 并发与幂等

- 质量记录带 `version`；更新 SQL 使用 `WHERE id=? AND version=? AND status='PENDING_INSPECTION'`。
- 重复质检/并发质检只有一个成功。
- 幂等键包含质量记录、结果、目标仓、备注。
- 调拨单由 `TradeStockTransferService` 自身幂等键生成。
- 外层 `TxManager.inTransaction` 包住调拨和质量状态更新；调拨失败则质量状态不落库。

## 6. 退货冲正

- 退货冲正前检查质量记录：
  - 已质检/已转仓/当前仓 != 初始仓 → 拒绝。
  - 未质检且未转仓 → 允许，库存按退货单仓库反向。
- 退货冲正成功后质量记录标记 CANCELLED，并写质量事件；不删除历史。
- 质量调拨单不允许通过通用单据撤销入口直接撤销；必须走质量流程，避免质量状态与库存脱节。

## 7. 一致性

```text
SUM(未取消质量记录数量) = 对应退货行已过账数量
PENDING + SALEABLE + DAMAGED + UNSALEABLE 库存
  = 质量记录当前仓库实际持有数量
```

质检前后总数量守恒；同一退货数量不能同时存在于两个仓库。

## 8. UI

退货中心新增“质量处置”页：

- 待检/全部筛选、分页。
- 退货单、商品、数量、当前仓、状态、质检人/时间。
- 质检通过、标记破损、标记不可售、详情。
- 操作对话框选择目标仓、填写原因。

## 9. 结论

```text
需要 V14：是
新增表：2（质量记录、质量事件）
修改表：1（单据头加 quality_disposition）
库存/成本：全部通过正式调拨单
```
