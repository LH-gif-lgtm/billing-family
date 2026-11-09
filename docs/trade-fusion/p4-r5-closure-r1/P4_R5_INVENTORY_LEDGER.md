# P4-R5 统一库存台账

## 1. 数据口径

| 列 | 口径 |
|---|---|
| 账面库存 | `biz_stock_balance.quantity_scaled`，按 SKU×仓 |
| 可用库存 | 账面 - 预留；当前没有预留单据模型，预留明确为 0 |
| 在途 | `SYS-TRANSIT` 系统仓的账面数量 |
| 待检/破损/不可售 | 质量记录剩余数量 = 质量数量 - 已 ACTIVE 报损数量；按当前质量仓归集 |
| 成本数量/金额 | `biz_cost_pool`；单位成本由池金额/池数量计算 |
| 状态 | `NORMAL` / `ZERO` / `COST_MISSING` / `COST_MISMATCH` |

不同 SKU 的计量单位不同，页面不把合计数量解释为统一可售单位数；成本列按仓独立授权。

## 2. 数据模型

V17 追加两个只读视图：

- `v_inventory_overview`：SKU × 非在途仓的账面、在途、质量保留、成本池、分类、条码、状态。
- `v_inventory_ledger`：库存流水 + 单据头 + 成本分录 + 母单 + 操作员。

视图不写业务表；V17 只追加视图和权限种子，不重建 V15/V16 表。

## 3. 查询与分页

筛选：关键词（SKU 编码、商品编码、商品名称、默认条码）、仓库、分类、状态、数量区间、金额区间、是否含零库存。

状态：全部、有库存、零库存、缺成本、成本不符、异常（缺成本/成本不符）、有在途。

分页：页面固定 20/50/100，带总数、上一页/下一页、页码跳转、清空筛选。流水使用 SQL `LIMIT ? OFFSET ?` 并带 `COUNT(*) OVER()` 总数；总览筛选和 `LIMIT/OFFSET` 下推到 V17 只读视图，Service 按授权仓逐仓取页后合并，10k SKU × 3 仓实测首屏 296ms。

## 4. SKU 卡片与穿透

SKU 卡片：SKU/商品/规格/分类/条码/单位/状态；各仓账面、可用、在途、待检、破损、不可售、金额、状态；最近 50 张关联业务单据（母单/子单分别显示，不做重复汇总）；质量记录及已报损数量；在途调拨进度与在途成本；选择仓库直接打开该仓库存流水。

流水穿透：日期、单据号、类型、状态、方向、数量、单位成本、金额、来源母单、操作员；支持单据号、类型、方向、日期范围筛选；双击或“查看原始单据”显示单据头、明细行、成本分录；原单据不复制、不改写。

## 5. 权限

- 总览/卡片：`DETAIL`，只返回当前身份有仓范围的仓库。
- 流水：`LEDGER` + 仓范围。
- 成本列：`COST`；无权限时金额/单位成本清零并显示为空。
- 导出：`EXPORT`；导出文件只含授权仓与已授权成本列。
- 无当前会话或越权仓库直接拒绝并写拒绝审计。

## 6. 证据

- `TradeInventoryLedgerRepository.java`
- `TradeInventoryLedgerService.java`
- `TradeWorkbenchController.stockTab`
- `InventoryLedgerTest`
- `evidence/gui-ledger/r5-ledger-overview.png`
- `evidence/gui-ledger/r5-ledger-card.png`
- `evidence/gui-ledger/r5-ledger-flow.png`
- `evidence/gui-ledger/r5-ledger-document.png`
