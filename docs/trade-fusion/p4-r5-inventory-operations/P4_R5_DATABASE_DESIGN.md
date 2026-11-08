# P4_R5_DATABASE_DESIGN

## V15 追加表

```text
biz_inventory_progress
  document_line_id PK
  shipped/received/issued/returned/scrapped_scaled
  in_transit_cost_minor
  version / created_at / updated_at
  CHECK shipped >= received, issued >= returned

biz_inventory_move
  parent_document_id / parent_line_id
  move_type SHIP/RECEIVE/ISSUE/RETURN/SCRAP
  quantity_scaled / cost_minor
  child_document_id / child_line_id
  source_quality_id / business_event_id
  UNIQUE(child_document_id, child_line_id)

biz_stocktake_snapshot
  document_id / sku_id / warehouse_id
  book_quantity_scaled / physical_quantity_scaled / difference_scaled
  book_cost_minor / snapshot_at
  UNIQUE(document_id, sku_id, warehouse_id)

biz_quality_scrap
  quality_id / document_id / quantity_scaled / status
  partial unique ACTIVE quality_id
```

`biz_document` 追加：

```text
inventory_department / inventory_project / inventory_purpose
```

## 系统仓

V15 插入 `SYS-TRANSIT`“调拨在途仓”，`is_default=0`。调出先进入在途仓，调入再从在途仓转出；在途数量 = 在途仓余额，不进入可售可用量。

## 设计取舍

- 不修改 V14 的 `biz_document.status` CHECK；部分完成由进度派生。
- 不重建成本表；部分移动使用子单据，避免 `biz_cost_entry` 单据行唯一约束冲突。
- 不建立批次主数据；成本层来源仍可追溯。
- 迁移只追加表和可空列，可在 V14→V15 重放；V15 结构测试通过。
