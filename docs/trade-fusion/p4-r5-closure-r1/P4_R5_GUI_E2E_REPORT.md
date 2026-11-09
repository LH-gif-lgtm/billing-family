# P4-R5 GUI E2E 报告

## 1. 执行方式

```bash
BILLING_P4_R2_GUI_DIR="<evidence dir>" mvn -B -Dtest=TradeGuiE2ETest test
```

真实 JavaFX Stage、真实控件、真实 SQLite、真实 Service；每个方法独立临时库。本轮 15/15 方法通过，耗时 428.3s。

## 2. 七组 R5

| 组 | 方法 | 关键断言 | 截图 |
|---|---|---|---|
| E2E-01 多仓调拨 | `transferPartialThroughRealWindows` | 调出 2+3、调入 2+3；来源 15、目标 5、在途 0；成本 7500/2500 | `gui-transfer/` |
| E2E-02 盘点 | `stocktakeThroughRealWindows` | 实盘 18；提交/独立审核/过账；库存 18；快照水位 | `gui-stocktake/` |
| E2E-03 普通报损 | `scrapAndReversalThroughRealWindows` | 报损 2；库存 18；冲正恢复 20；原单 VOIDED；移动保留 | `gui-scrap/` |
| E2E-04 质量部分报损 | `qualityPartialScrapThroughRealWindows` | 3+2+5；剩余 0；三张 POSTED；破损仓 0 | `gui-quality-scrap/` |
| E2E-05 领料 | `materialIssueThroughRealWindows` | 发料 2+2；库存 16；完成 | `gui-material/` |
| E2E-06 退料 | `materialReturnThroughRealWindows` | 发料 2+1+1、退料 1；库存 17；退料成本>0 | `gui-material/` |
| E2E-07 综合查询 | `inventoryLedgerThroughRealWindows` | 2 仓台账、卡片、流水、原始单据、独立复算 PASS、关键词/清空 | `gui-ledger/` |

## 3. 既有八组回归

采购、销售、付款、退货退款、合并退款/质量、退货分页、资金 10k 性能、调拨全部通过；截图在 `evidence/gui-all/`。

## 4. 断言原则

不只截图：每个方法断言数据库库存、成本、单据状态、移动/进度、权限或审计。双身份提交/审核分离，自审被拒。失败路径（超量、越权、冲正未确认）不产生写入。截图仅作人工复核证据。

## 5. 证据

- `evidence/r3-final-after/gui-all.log`
- `evidence/gui-transfer/`
- `evidence/gui-stocktake/`
- `evidence/gui-scrap/`
- `evidence/gui-quality-scrap/`
- `evidence/gui-material/`
- `evidence/gui-ledger/`
- `evidence/gui-visual/`
