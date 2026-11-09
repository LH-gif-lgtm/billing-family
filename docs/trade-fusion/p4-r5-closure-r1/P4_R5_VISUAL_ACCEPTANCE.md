# P4-R5 视觉验收

## 1. 矩阵

- 分辨率：1280×720、1366×768、1440×900、1600×900、1920×1080
- 主题：light、dark
- 缩放：100%、125%、150%（JavaFX 逻辑字号缩放）
- 页面：库存台账总览（真实 Stage，含筛选/分页/表格）
- 数量：30 张，位于 `evidence/gui-visual/`

文件命名：

```text
r5-visual-<宽>x<高>-<light|dark>-dpi<100|125|150>.png
```

## 2. 其他页面截图

| 页面 | 证据 |
|---|---|
| 库存卡片 | `gui-ledger/r5-ledger-card.png` |
| 库存流水 | `gui-ledger/r5-ledger-flow.png` |
| 原始单据 | `gui-ledger/r5-ledger-document.png` |
| 盘点 | `gui-stocktake/` |
| 报损/冲正 | `gui-scrap/` |
| 质量部分报损 | `gui-quality-scrap/` |
| 领料/退料 | `gui-material/` |
| 调拨 | `gui-transfer/` |

## 3. 检查点

- 表头/列不重叠，金额/数量右对齐可读。
- 深色主题文字与背景对比可读；按钮/筛选不溢出。
- 1280×720 下筛选区换行但可操作；1920×1080 下表格有足够空间。
- 字号放大到 150% 时主要操作按钮仍可见；表格横向滚动可用。
- 截图不覆盖 R1–R4 历史目录。

## 4. 限制

3 个“DPI”档位是 JavaFX 逻辑字号缩放模拟，不是操作系统 DPI 切换；宿主系统缩放约 125%。本报告证明布局在 100/125/150 逻辑字号下可用，不声称已改变 OS 物理 DPI。

## 5. 证据

- `evidence/r3-final-after/visual-matrix.csv`
- `evidence/gui-visual/`（30 张）
- `evidence/r3-final-after/gui-visual.log`
