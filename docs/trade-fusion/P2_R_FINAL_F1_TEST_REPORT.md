# P2-R-FINAL F1 TEST REPORT — 盘点、调拨与领料

- 日期：2026-11-04
- 起点：`5881999`（schema v6 / 61 表 / 1066 tests）
- 结果：**F1 通过**；F2/F3 未实施，P2-R 整体未验收

## 1. 最终全量

```text
mvn -B clean verify
Tests run: 1069, Failures: 0, Errors: 0, Skipped: 2
BUILD SUCCESS
Total time: 03:58 min
```

- Schema：v6 / 61 表（F1 未新增表）；
- `target/billing.jar` SHA-256：`7c059389c4a8568e2ab0766574b76c56d476f1f8161ef422552c227b6a0fd847`；
- 新增测试：`TradeOrderTransferTest` 扩展到 7 项（含盘点/调拨撤销/领料）。

## 2. F1 已实现

### 盘点/盘盈盘亏

- `TradeStocktakeService` 创建盘点草稿；
- 保存账面快照、实盘数量、差异、原因；
- 盘亏/盘盈分别生成 OUT/IN 库存流水；
- 过账前检查当前库存是否仍等于账面快照；快照过期拒绝；
- 差异写待成本事件；
- 测试覆盖盘亏（10→7）与盘盈（9→12）。

### 调拨与撤销

- 来源仓库 OUT + 目标仓库 IN，同一单据、同一事务；
- 数量守恒；
- 超量/同仓调拨拒绝；
- 调拨撤销反向两条流水，来源/目标恢复；
- 测试覆盖调拨 4 件与撤销。

### 领料/其他库存业务

- `MATERIAL_ISSUE` 正式出库；
- 领料撤销回补库存；
- `OTHER_RECEIPT`/`OTHER_ISSUE`/`DAMAGE` 通过统一单据过账；
- 报损为 OUT；报溢可由盘点正差异表达。

### 测试结果

| 测试 | 结果 |
| --- | --- |
| `TradeOrderTransferTest` | 7/7 PASS |
| `TradeBusinessFlowTest` | 10/10 PASS |
| `TradePayableRefundTest` | 4/4 PASS |
| `TradeSchemaV3Test` | 8/8 PASS |
| 既有 Billing/P2 回归 | 1062 项，0 failures/errors |

## 3. F2/F3 未实施

F2（预收预付、供应商退款、收付款冲正、人工应收应付抵销、商贸内部转账）与 F3（多事件服务/P3 准入）**本轮未编码**，因此：

- 不报告 F2/F3 通过；
- 不报告 P2-R 整体通过；
- 不把 `biz_accounting_event` 表当作多事件服务已完成。

## 4. 2 项 skipped

仍为 Windows 符号链接测试：

- `t12ExternalSymbolicLinkWithMatchingShaIsRejected`
- `t12InternalSymbolicLinkWithMatchingShaIsRejected`

原因：当前 Windows 权限/文件系统无法创建符号链接；不能视为通过。

## 5. 保护/安全

- Mimosa 扫描：scanId `scan-2026-11-04T14-08-34.760Z-53ce85880364`，seal
  `sha256:cf822e0b1fa46dd97225f2af576dd15de25e6607e4fef4cdbf64409bd419596d`，findings 0；
- `data/billing.db` `c00d9065…a9d5ae`、`dist/Billing/data/billing.db` `dffde84c…4be3`、
  release jar `124fb674…2cb8c` 均未变；
- 根 `logs/` 31 文件，全量前后哈希未变化；
- 旧资产原件 112/112 SHA-256 一致。
