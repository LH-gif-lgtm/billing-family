# P4_R5_DATABASE_INVARIANTS

## 1. 数量不变量

```text
库存余额(sku,wh) = SUM(stock_ledger IN) - SUM(stock_ledger OUT)
```

- 所有库存写入必须同时更新结存和写流水。
- 结存不能为负。
- 调拨来源 OUT、目标 IN 分别按仓库核算；企业总量守恒。
- 在途 = 已调出 - 已调入，必须 >= 0；调入不得超过在途。
- 盘点差异 = 实盘 - 账面；盘盈/盘亏只过账一次。
- 报损累计 <= 有效库存；质量来源报损每质量记录唯一。
- 领料累计发料 <= 批准数量；累计退料 <= 累计发料。
- 退料不得超过原领料剩余可退。

## 2. 成本不变量

```text
cost_pool.quantity = stock_balance.quantity        （同 SKU×仓库）
cost_pool.amount  >= 0
cost_layer.remaining_quantity >= 0
cost_layer.remaining_amount   >= 0
```

- 调拨成本 = 来源成本；目标成本金额 = 来源调出金额，不产生利润。
- 盘盈使用当前成本策略；盘亏按成本引擎结转。
- 报损按当前成本结转，不生成采购费用。
- 领料按当前成本出库；退料按原发料成本回库。
- 不在本轮重算历史成本。

## 3. 单据/进度不变量

```text
progress.shipped >= progress.received >= 0
progress.issued  >= progress.returned >= 0
```

- 部分移动必须有 `biz_inventory_move` 和子单据。
- 同一子单据行只能有一条 move。
- 母单 POSTED 只能在全部进度完成后发生。
- 母单 VOIDED 只能通过反向子单据后发生，不删除历史。

## 4. 质量报损

- `biz_quality_scrap.quality_id` 唯一，防止同一质量记录重复报损。
- 报损数量 = 质量记录数量（本轮整行报损；部分报损留待后续）。
- 质量记录状态不被报损覆盖；报损关系单独可追溯。

## 5. 对账输出

独立测试/脚本只显示差异，不自动修平：

- 结存 vs 流水净额。
- 成本池数量 vs 结存。
- 成本层剩余数量/金额非负。
- 调拨守恒。
- 盘点/报损/领料进度上限。
- 库存金额 vs 成本池金额。

## 6. V15 新增约束

- `biz_inventory_progress.document_line_id` 主键。
- `biz_inventory_move(child_document_id, child_line_id)` 唯一。
- `biz_stocktake_snapshot(document_id, sku_id, warehouse_id)` 唯一。
- `biz_quality_scrap.quality_id` 唯一、`document_id` 唯一。
- 所有数量/金额 CHECK 非负；进度 CHECK shipped>=received、issued>=returned。
