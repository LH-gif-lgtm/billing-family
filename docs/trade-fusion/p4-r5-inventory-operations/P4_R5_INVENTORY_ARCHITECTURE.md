# P4_R5_INVENTORY_ARCHITECTURE

## 1. 设计原则

- 不重写 `TradeDocumentService` 的采购/销售/退货过账。
- 以 `biz_document` 作为统一库存作业头；不另建一套与单据并行的头表。
- 部分执行、在途、发料/退料进度放入 V15 进度表。
- 每次实际库存移动生成正式子单据（`OTHER_ISSUE` / `OTHER_RECEIPT`）和库存/成本分录，保证可追溯。
- 盘点快照单独建模，不把“快照”和“差异”混为一行。
- 质量报损用关联表，不复制 R4 质量状态。

## 2. 作业类型

```text
TRANSFER                调拨
STOCKTAKE              盘点
STOCK_GAIN/STOCK_LOSS   盘点差异（由 STOCKTAKE 过账产生）
SCRAP                   报损（DAMAGE）
MATERIAL_REQUISITION    领料（MATERIAL_ISSUE）
MATERIAL_RETURN         退料（MATERIAL_ISSUE + MATERIAL_RETURN）
```

## 3. 单据状态

继续使用 `biz_document` 的 DRAFT/SUBMITTED/APPROVED/POSTED/VOIDED。
部分执行状态由进度派生，不修改 V14 的 status CHECK：

```text
DRAFT -> SUBMITTED -> APPROVED
APPROVED + 无进度        = 待执行
APPROVED + 部分进度      = 部分完成
APPROVED + 全部进度      = 完成（母单标记 POSTED）
POSTED -> VOIDED          = 冲正（反向子单据）
```

## 4. 调拨

```text
母调拨单（DRAFT/SUBMITTED/APPROVED，来源仓/目标仓，总明细）
  ├─ 调出：子 OTHER_ISSUE（来源仓 OUT，成本 OUT）
  ├─ 在途：进度表 shipped - received，成本金额随进度
  ├─ 调入：子 OTHER_RECEIPT（目标仓 IN，成本按调出成本）
  └─ 全部调入：母单 POSTED
```

- 来源仓减少 + 在途 + 目标仓增加 = 守恒。
- 在途不进入 `biz_stock_balance`，不可销售/不可领料；企业总持有 = 两仓余额 + 在途。
- 调拨不生成应收/应付/收入。
- 冲正：先反向全部调入子单，再反向调出子单，最后母单 VOID。

## 5. 盘点

- `biz_stocktake_snapshot` 保存所有盘点范围 SKU×仓库的账面数量/成本/快照时间。
- `biz_stocktake_line` 继续保存差异行和原因。
- 过账前校验每个快照的账面数量 = 当前库存；任何期间流水导致变化则拒绝，要求复盘。
- 复盘 = 新盘点任务/新快照，不覆盖旧快照。
- 盘盈/盘亏由现有 STOCKTAKE 过账生成库存流水和成本分录。

## 6. 报损

- 母单 `DAMAGE`，多明细，审核后过账 OUT。
- 质量来源：`biz_quality_scrap` 关联 `biz_return_quality` 与报损单，防止重复报损。
- 报损成本由成本引擎按当前成本结转；不生成应付/采购费用。

## 7. 领料/退料

```text
领料母单 MATERIAL_ISSUE（部门/项目/用途）
  ├─ 发料：子 OTHER_ISSUE（来源仓 OUT）
  └─ 退料：子 OTHER_RECEIPT（原仓 IN，成本按原发料成本）
```

- 进度表 `issued_scaled` / `returned_scaled` 控累计。
- 退料必须关联原领料行；累计退料 <= 累计发料。
- 不生成应收/销售；成本归集只保留部门/项目/用途。

## 8. 权限

沿用 `TradeModule.INVENTORY` 的 BROWSE/EDIT/AUDIT/EXECUTE/VOID：
- 查看：BROWSE
- 创建/提交：EDIT
- 审核：AUDIT
- 发料/调入/过账：EXECUTE
- 冲正：VOID

审核人不能等于制单人/提交人，Service 强制，不依赖按钮隐藏。

## 9. 查询

- 库存总览：余额、成本池金额、按状态仓汇总。
- 库存明细：SKU/仓库/分类/数量/金额筛选，数据库分页。
- 库存卡片：SKU×仓库的期初、各业务类型入出、当前结存。
- 流水穿透：`biz_stock_ledger.document_id` → 原始单据。
- 批次/来源：成本层来源可追溯，但本轮不建批次主数据；不伪造历史批次。

## 10. 数据库增量（V15）

- `biz_inventory_progress`：单据行执行进度。
- `biz_inventory_move`：每次部分移动与子单据/成本/质量来源关联。
- `biz_stocktake_snapshot`：完整盘点快照。
- `biz_quality_scrap`：质量记录→报损单唯一关联。
- `biz_document` 追加部门/项目/用途列。

结论：追加式 V15，不改采购/销售/退货表结构，不重算历史成本。
