# P4-R5 独立库存复算

## 1. 原则

复算器不调用被验证的 `TradeStockRepository.balance`、`ledgerNet` 或成本池算法来自证。它从独立事实查询开始：结存 vs 流水净额、成本池 vs 有效成本分录、FIFO 层 vs 成本池、进度 vs 移动、质量 vs ACTIVE 报损累计、在途余额 vs 未调入进度、流水 vs 成本分录覆盖。

## 2. 检查项

| code | 含义 |
|---|---|
| `BALANCE_LEDGER_NET` | 每个 SKU×仓结存必须等于流水净额 |
| `ORPHAN_LEDGER` | 有流水无结存行 |
| `COST_POOL_QUANTITY` | 成本池数量 = 结存数量 |
| `COST_POOL_ENTRY_NET` | 成本池金额 = READY 成本分录净额 |
| `COST_POOL_MISSING` | 有库存无成本池 |
| `COST_LAYER_*` | FIFO 打开层数量/金额 = 成本池；MAVG 不比对层 |
| `PROGRESS_*` | SHIP/RECEIVE/ISSUE/RETURN/SCRAP 进度 = 移动合计 |
| `MOVE_WITHOUT_PROGRESS` | 移动必须有行进度 |
| `QUALITY_SCRAP_LIMIT` | 质量累计 ACTIVE 报损 <= 质量数量 |
| `QUALITY_SCRAP_DOCUMENT` | 质量报损记录数量 = 单据总数量 |
| `TRANSIT_BALANCE` | 在途仓余额 = 未调入进度 |
| `LEDGER_COST_ENTRY` | 每条库存流水必须有 READY 成本分录 |

## 3. 结果分类

- `PASS`：检查通过。
- `DIFFERENCE`：应有值与实际值不一致，或存在孤儿/缺失事实。
- `UNVERIFIED`：缺少权限或历史依据，不能证明。
- `BLOCKED`：复算查询失败（异常向上报告，不静默通过）。

整体状态：存在 `DIFFERENCE` 为 `DIFFERENCE`；否则 `PASS`，并保留 `UNVERIFIED` 检查项。

## 4. 权限与只读

运行要求 `COST` 权限；否则拒绝，不读取成本事实。只读连接；不自动调整、不修平差异、不生成凭证。GUI “独立复算”对话框展示结果。

## 5. 负例证据

`InventoryLedgerTest.independentRecomputePassesAndDetectsTamperedFacts`：

1. 正常数据整体 `PASS`。
2. 直接把结存 +1，复算报 `BALANCE_LEDGER_NET DIFFERENCE`。
3. 直接把成本池金额 +100，复算报 `COST_POOL_ENTRY_NET DIFFERENCE`。
4. 恢复后再跑。
5. 无 `COST` 权限的只读身份被拒绝。

## 6. 证据

- `TradeInventoryReconcileRepository.java`
- `TradeInventoryReconcileService.java`
- `InventoryLedgerTest`
- `evidence/gui-ledger/r5-ledger-reconcile.png`
