# P4_R5_BASELINE_AUDIT

- 日期：2026-11-08
- 分支：`feature/trade-fusion-p4-r1-closure`
- 起始 HEAD：`398a5c6eb722dfdf3b00dc2c34627be5a157de59`
- 工作区：仅 3 个用户未跟踪目录
- Schema：V14 / 87 表
- 历史回归：1178 / 0 / 0 / 9；7 个 GUI 方法单独通过
- 独立 Mimosa：0；Hook `scanner_enobufs` = `NOT_VERIFIED`

## 1. 现有库存模型

- `biz_stock_balance`：SKU×仓库当前结存，CHECK 禁止负数。
- `biz_stock_ledger`：每次库存变化的 IN/OUT 流水，含单据/行/仓库/事件。
- `biz_cost_pool`：SKU×仓库成本池；不同仓库独立。
- `biz_cost_layer`：FIFO 层，按来源单据/行/仓库/层类型唯一。
- `biz_cost_entry`：成本分录，按单据行×方向×算法版本唯一。
- `biz_stocktake_line`：盘点差异行，只有差异行，没有完整快照。
- `biz_document`：草稿/提交/审核/过账/作废，含来源单据、目标仓库、备注。

## 2. 现有作业能力

| 作业 | 现状 |
|---|---|
| 调拨 | `TradeStockTransferService`：创建即提交/审核/过账，来源 OUT + 目标 IN 同事务 |
| 盘点 | `TradeStocktakeService`：创建差异草稿，过账时校验账面数量未变 |
| 报损 | `DAMAGE` 单据可过账 OUT，无独立 GUI |
| 领料 | `MATERIAL_ISSUE` / `MATERIAL_RETURN` 单据类型存在，无部分发料/退料进度 |
| 质量处置 | R4 质量记录/转仓，质量仓参与库存；报损未与质量记录关联 |
| 库存查询 | 库存余额最近 50 条流水；无分页/搜索/库存卡片/状态口径 |

## 3. 关键结论

1. 库存余额是服务维护的当前权威表，但可由 `biz_stock_ledger` 复算；没有数据库触发器强制同步。
2. `applyDelta` 与 `insertLedger` 都在 Service 事务内成对调用；仍有 Repository public 方法可被绕过，但正式路径集中在 Service。
3. 调拨成本使用现有成本引擎，调拨本身不产生收入/应付。
4. 无批次追踪、无预留/可用量、无在途库存表。
5. 盘点只保存差异行，无法保存零差异快照；盘点期间发生流水只能靠过账时拒绝，不是冻结。
6. 质量处置仓是普通仓库，库存余额/成本池按仓库独立；质量状态在 `biz_return_quality`。

## 4. 保护资产

```text
release-personal/Billing/Billing.exe
0bb30c472bf8db9820c1c17515f22c9da354f07d76228af210a322505efeaf91

release-personal/Billing/app/billing.jar
124fb674a050c69525355017e42b51820b33f164a7af784eb7d4b7527ee2cb8c

dist/Billing/Billing.exe
91278cf485faa282b419a3a6664b1fd1a237b4578129c6870ec88ea6ae27c053

dist/Billing/app/billing.jar
a10e614836ff4271b35b1d8e220648135338aec61e7fd7024330bdc51edc8f3b

dist/Billing/data/billing.db
dffde84c9e756813eefaee1e156354e813ce77c9c32655db247363e97bf54be3

data/billing.db
c00d90654b99fe554d7622395f654b1ba0b983fbe5c076a0478e7bf63ea9d5ae
```

旧原件 112/112；根日志 31 个；未触碰 `billing-acceptance/`、`docs/merge-analysis/`、`docs/project-cleanup/`、`dist/Billing.pre-final-20261101/`、`release-personal/`、`%LOCALAPPDATA%\\Billing`。

## 5. P0 结论

```text
工程接管：PASS
Schema V14：PASS
库存现状审计：PASS
需要 V15：是（进度/移动/盘点快照/质量报损关联）
旧闭环破坏风险：中，必须只追加，不重写采购/销售/退货
```
