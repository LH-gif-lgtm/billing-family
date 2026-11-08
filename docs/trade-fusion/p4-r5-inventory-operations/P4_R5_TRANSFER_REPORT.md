# P4_R5_TRANSFER_REPORT

## 1. 实现

- 母调拨单：`TRANSFER`，来源仓/目标仓、SKU 明细、草稿/提交/审核。
- 调出：来源仓 → `SYS-TRANSIT` 在途仓，正式子调拨单，成本按来源成本。
- 调入：在途仓 → 目标仓，正式子调拨单，成本按在途成本。
- 进度：`shipped/received`，在途 = shipped - received；全部调入后母单 POSTED。
- 冲正：先反向调入子单，再反向调出子单，最后母单 VOID。

## 2. 测试

`InventoryOperationsTest.transferPartialAndReversal`：

```text
采购 20 @5
调拨 5：调出 2 + 3，在途 5 → 调入 2 → 在途 3 → 调入 3 → 在途 0
来源仓 15，目标仓 5，总库存 20
来源成本 7500，目标成本 2500，总成本 10000
母单 POSTED
冲正后来源仓 20、目标仓 0、在途 0；成本回 10000；母单 VOIDED
```

GUI E2E `transferPartialThroughRealWindows`：真实窗口 A 创建/提交、B 审核/分两次调出/调入，18.56 s，8 张截图。

## 3. 结果

```text
Service 调拨：PASS
真实 GUI 调拨：PASS
在途守恒：PASS
成本守恒：PASS
冲正：PASS（Service）
```

## 4. 边界

- 调拨 UI 当前一行 SKU；Service 支持多行。
- 调拨冲正未做 GUI E2E。
- 在途仓会出现在库存列表中，但明确标记为系统仓。
