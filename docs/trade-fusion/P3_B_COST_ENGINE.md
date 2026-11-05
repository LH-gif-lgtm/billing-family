# P3-B 库存成本引擎报告

- 日期：2026-11-05
- 起点：P3-A 检查点 `0b0fa46`
- Schema：V9 / 73 表
- 结论：**P3-B 代码门禁通过**；成本口径为 `TEST_POLICY`，正式历史成本/税务/期初仍为 `BLOCKED`。

## 1. 门禁结果

```text
mvn -B clean verify
Tests run: 1110, Failures: 0, Errors: 0, Skipped: 2
BUILD SUCCESS
```

成本定向：`TradeCostEngineTest` 10/10。

## 2. 新增表

| 表 | 作用 |
| --- | --- |
| `biz_cost_config` | SKU 成本算法与版本（默认 MAVG） |
| `biz_cost_pool` | SKU+仓库成本池（数量/金额/算法/版本） |
| `biz_cost_layer` | FIFO 成本层（原始/剩余数量与金额、来源、类型、状态） |
| `biz_cost_entry` | 每行成本分录（方向、数量、金额、单价、算法/版本、来源层、事件） |
| `biz_cost_entry_layer` | FIFO 出库耗层明细 |
| `biz_cost_adjustment` | 成本调整（金额、原因、期间、操作员、事件） |

关键唯一键：

- 成本层：`(source_document_id, source_line_id, warehouse_id, layer_type)`；
- 成本分录：`(document_line_id, direction, algorithm_version)`；
- 成本池：`(sku_id, warehouse_id)`。

## 3. 算法口径（TEST_POLICY v1）

- 成本池：SKU + 仓库；
- MAVG：金额/数量整数运算，HALF_UP 到分；出库额 = 池金额 × 出库数量 / 池数量；
- FIFO：按成本层 id 顺序耗层，最后一层取剩余全额，余差归入本次出库；
- 采购入库：行金额；不拆税；
- 采购退货：来源采购层成本，扣减来源层与成本池；
- 销售出库：MAVG 当前均价 / FIFO 顺序耗层；
- 销售退货：来源销售出库成本，MAVG 加回池 / FIFO 新建退货层；
- 调拨：源仓出库成本 = 目标仓入库成本；源/目标池一减一增；
- 盘盈/其他入库：当前池均价；无池时最近成本层；仍无则阻断；
- 盘亏/报损/领料：当前成本出库；
- 成本调整：只改金额，不改数量；正/负调整，期间 OPEN；
- 撤销：成本分录标 `REVERSED`，池/层反做；不删除历史。

## 4. 事务与一致性

- 成本计算在 `TradeDocumentService.post` 内、与库存/AR/AP/事件同一事务；
- 成本不足、FIFO 层不足、池金额不足、成本层被消耗时，整笔过账回滚；
- `biz_cost_pending` 由 PENDING 置 READY；
- `biz_accounting_event.cost_status` 由 PENDING 置 READY；
- 成本分录固化 `algorithm/algorithm_version`，不覆盖历史；
- `TradeCostReconciliationService` 对账：库存数量=成本池数量；FIFO 池数量/金额=成本层合计。

## 5. 覆盖场景

| 场景 | 断言 |
| --- | --- |
| 连续采购 + 销售 | 池 12000→9000 分，出库成本 3000 分 |
| FIFO 两层出库 | 10×5 + 5×7 = 8500 分，剩余层 5 个/3500 分 |
| 销售退货 | 来源销售成本 1000 分回库，池数量/金额恢复 |
| 采购退货 | 来源采购层成本 1500 分，来源层 ID 记录 |
| 调拨 | 源/目标分录各 2000 分，总池 5000 分守恒 |
| 盘点盘亏 + 报损 | 盘亏 1000 分、报损 500 分，池同步 |
| 成本调整 | 5000→5200→5100 分；幂等/零/超额/关账/权限拒绝 |
| 成本不足 | 手工库存无成本池 → 过账失败，库存/应收/事件回滚 |
| 算法切换 | 有库存成本时拒绝 |
| FIFO 销售退货 | 新建来源成本层，后续按层消耗 |
| 单据撤销 | 成本分录 REVERSED，池/层恢复，不删除历史 |

## 6. 明确边界

1. 成本池按仓库是 `TEST_POLICY`，客户未确认；跨仓统一成本未实现。
2. FIFO 来源层已被销售消耗后再采购退货，会明确拒绝；未做负数层/自动替代层。
3. FIFO 入库层在撤销前已被销售消耗时，撤销会拒绝；不伪造恢复。
4. 成本调整对 FIFO 有库存时调整最早开放层；零库存调整只影响池金额，不影响未来层成本。
5. 不含税拆分、进口成本、运费分摊、多币种、移动加权与 FIFO 自动重算。
6. 期初库存成本/历史数据迁移仍 `BLOCKED`；未对真实经营数据执行结转。
7. 尚无会计凭证；成本分录不是总账。

## 7. 保护资产

P3-B 全量 1110 tests 后复核：根账本、dist、release-personal、旧原件 112/112、根 31 日志
均未变化；未 push。详见 `PROTECTED_ASSETS.md`。
