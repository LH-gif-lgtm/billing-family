# P4-R5 报损/调拨冲正 GUI

## 1. 入口

- 报损页：选中已过账报损 → “冲正”。
- 调拨页：选中已审核/已完成调拨 → “冲正”。
- 质量报损与普通报损共用报损冲正入口。

## 2. 二次确认

对话框展示单据号、日期、状态；影响数量与成本；审计历史（时间、动作、结果、原因）；冲正原因输入；必选复选框“我确认冲正……”。未勾选或原因为空时不执行；取消不产生任何写入。

## 3. 业务效果

报损 `voidScrap` → `TradeDocumentService.voidPosted`：反向库存 IN、反向成本、原单据 `VOIDED`、质量报损关联置 VOID 并释放质量累计额度；原库存流水/成本分录保留。

调拨 `reverseTransfer`：按移动逆序先反向 RECEIVE（目标→在途）、再反向 SHIP（在途→来源）；母单 `VOIDED`；在途/目标/来源成本按原来源层恢复；无移动的 APPROVED 调拨只取消单据，不改库存/成本；只读身份或无 `TRANSFER_REVERSE`/`SCRAP_REVERSE` 被拒绝。

## 4. 原子性

整个冲正在一个外层事务内；任一步失败全部回滚。调拨先 REVERSE 子单再置母单状态；报损保留原事实，成本恢复失败则单据保持原状态。

## 5. 证据

- `TradeActionDialogs.reverseScrap`
- `TradeActionDialogs.reverseTransfer`
- `TradeInventoryOperationService.reverseTransfer/voidScrap`
- `InventoryOperationsTest`
- `InventoryTransitCostTest`
- `evidence/gui-scrap/r5-scrap-reverse-confirm.png`
- `evidence/gui-scrap/r5-scrap-reversed.png`
