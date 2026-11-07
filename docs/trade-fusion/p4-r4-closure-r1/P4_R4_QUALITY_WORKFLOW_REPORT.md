# P4_R4_QUALITY_WORKFLOW_REPORT

## 1. 实现

- V14 新增 `biz_return_quality`、`biz_return_quality_event`，`biz_document` 新增 `quality_disposition`。
- 销售退货过账同一事务内为每条退货行创建质量记录：
  - 可售 → `SALEABLE`
  - 待检 → `PENDING_INSPECTION`
  - 破损 → `DAMAGED`
  - 不可售 → `UNSALEABLE`
- 质量记录保留退货单/行、来源单/行、SKU、数量、初始/当前仓、来源仓、质检人/时间/备注、转仓单据。
- 质检通过/破损/不可售：通过正式 `TRANSFER` 调拨单移动库存和成本，再更新质量状态和事件。

## 2. 状态流转

```text
PENDING_INSPECTION -> SALEABLE   （回原来源仓）
PENDING_INSPECTION -> DAMAGED    （指定破损仓）
PENDING_INSPECTION -> UNSALEABLE （指定不可售仓）
退货冲正 -> CANCELLED
```

未单独存储 `INSPECTED`：终态 + `inspected_at` + 质量事件已表达“已检”，避免引入不驱动库存的空状态。

## 3. 一致性

- 同一退货行 `return_line_id UNIQUE`，重复过账/重复质检被拒绝。
- `version` 乐观条件保证并发质检只有一个成功。
- 库存变化全部走 `TradeStockTransferService`，成本走成本引擎。
- 退货质量记录数量合计 = 退货行数量。
- 已质检/已转仓/已取消的退货不能直接冲正；质检转仓不能走通用撤销入口。

## 4. 测试

`QualityWorkflowTest` 3 个测试：

1. 待检 4 → 质检通过回主仓；库存 100000/40000 → 140000/0，成本 5000/2000 → 7000/0；重复质检拒绝；退货冲正拒绝；质检转仓直接撤销拒绝。
2. 待检 4 → 破损仓；未质检退货冲正，质量记录 CANCELLED。
3. 并发质检同一记录只有一个成功，库存只移动一次。

## 5. GUI

- `退货退款 → 质量处置`：客户/状态/日期筛选、分页、待检/可售/破损/不可售状态。
- 质检通过/标记破损/标记不可售；批量按钮只对待检记录启用。
- 详情显示质量事件、仓库、质检人/时间/备注、转仓单号。

## 6. 边界

- 不开发报损/领料（任务书第十六节排除）；破损/不可售状态落在独立处置仓。
- 质量转仓不支持反向撤销；退货冲正前必须先完成/阻断质量处置。
- 不持久化 `INSPECTED` 中间态，采用终态 + 质检时间 + 事件的等价设计。
