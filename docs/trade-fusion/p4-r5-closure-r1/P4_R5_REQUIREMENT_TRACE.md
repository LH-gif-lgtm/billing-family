# P4-R5 需求追踪矩阵

| 任务书要求 | 实现 | 测试/证据 |
|---|---|---|
| 统一库存总览 | V17 `v_inventory_overview` + 台账页 | `InventoryLedgerTest`；`gui-ledger/r5-ledger-overview.png` |
| SKU/商品/仓库/分类/状态/数量/金额筛选 | 台账筛选栏 + Filter | `InventoryLedgerTest.overviewFiltersAndPaginatesAndShowsZeroRows` |
| 数据库分页 20/50/100 | 总览/流水 SQL LIMIT/OFFSET | 台账页分页控件；性能 10k 296ms |
| SKU 库存卡片 | 卡片对话框 + 仓分布/单据/质量/在途 | `gui-ledger/r5-ledger-card.png` |
| 库存流水穿透 | 流水对话框 + 原始单据 | `gui-ledger/r5-ledger-flow.png` / `document.png` |
| 独立数量复算 | `TradeInventoryReconcileService` | 篡改负例；`r5-ledger-reconcile.png` |
| 独立成本复算 | 成本池/分录/层/权限 | 同上 |
| 质量报损部分数量 | 累计 ACTIVE + 待过账；3+2+5 | `QualityWorkflowTest`；`gui-quality-scrap/` |
| 报损冲正 GUI | 二次确认、影响、历史、权限 | `gui-scrap/r5-scrap-reverse-confirm.png` |
| 调拨冲正 GUI | 逆序反向移动、母单 VOIDED | `P4_R5_REVERSAL_GUI.md`；调拨回归 |
| 细粒度权限 | 动作/仓/成本/导出/拒绝审计；默认不授仓 | `P4_R5_PERMISSION_MATRIX.md` |
| 七组 GUI E2E | 7 个方法 | `P4_R5_GUI_E2E_REPORT.md` |
| 1k/5k/10k 性能 | Repository/Service/JavaFX | `P4_R5_PERFORMANCE_REPORT.md` |
| 5×2×3 视觉 | 30 图 | `P4_R5_VISUAL_ACCEPTANCE.md` |
| 全量回归 | 1261/0/0/17 | `full-regression.txt` |
| 采购/销售/结算/退货退款回归 | 8 个既有 GUI | `gui-all.txt` |
| 独立安全审计 | Mimosa 0 findings | `mimosa-report.md` |
| 保护资产未变化 | 6/6、112/112、31 | `P4_R5_ASSET_AUDIT.md` |
| 文档和提交链 | 17 份文档 + 提交 | `P4_R5_COMMIT_CHAIN.md` |

## 残余限制

- Hook `NOT_VERIFIED`。
- OS DPI 未切换，仅逻辑缩放。
- 无预留模型；可用口径明确为账面。
- 升级/新绑定默认无仓范围，需管理员显式授权。
