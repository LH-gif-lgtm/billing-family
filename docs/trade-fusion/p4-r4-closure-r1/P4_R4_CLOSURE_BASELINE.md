# P4_R4_CLOSURE_BASELINE

- 日期：2026-11-07
- 分支：`feature/trade-fusion-p4-r1-closure`
- 起始 HEAD：`fb4e10628bccc04553ecc45a03dba392f713c790`
- 工作区：仅 3 个历史未跟踪目录；无已跟踪修改
- Schema：V13 / 82 表
- 迁移文件：V1–V13，共 13 个
- P4-R4 历史状态：PARTIAL（18 份报告）

## 1. 当前实现审计

### 1.1 退货

- `TradeReturnService`：来源单据/来源行校验、累计可退数量、草稿、提交、异人审核、过账、冲正。
- 采购退货：库存 OUT、应付调整、多付形成 `SUPPLIER/IN` 退款义务。
- 销售退货：库存 IN、原销售成本冲回、应收调整、多收形成 `CUSTOMER/OUT` 退款义务。
- 销售退货质量处置当前只有文档级枚举（`SELLABLE/PENDING_INSPECTION/DAMAGED/UNSALABLE`）和处置仓选择，没有持久化质检状态与质检流转。
- 当前 `biz_document` 没有质量字段；质量状态只靠“来源仓 vs 退货仓”推断。

### 1.2 退款

- `biz_refund` 实际是“退货退款义务”，`return_document_id UNIQUE`。
- `biz_refund_fund_ledger` 是实际退款资金流水，一行对应一个义务。
- `TradeRefundService.refund(refundId, ...)` 只能对单条义务执行退款；没有退款单头、没有分配表。
- `TradeReversalService.reverseRefund(refundId, ...)` 只能冲正单条义务的已退金额。
- 因此“多张退货 → 一笔退款 → 多条分配”在现有模型下无法无损表达。

### 1.3 资金与冲正

- `TradeFundLedgerRepository` 统一汇总收款、付款、退款、转账、资金冲正。
- 退款冲正写 `biz_fund_reversal` / `biz_fund_reversal_ledger`，恢复 `biz_refund.refunded_minor`。
- 退货冲正已覆盖采购/销售，但销售退货冲正当前只校验退款是否执行；尚未校验质量处置是否已转仓。

### 1.4 GUI

- 退货/退款列表已有 DB `LIMIT/OFFSET`、上一页、下一页、总数。
- 缺少每页数量、指定页、清空筛选的真实 GUI 验收。
- 退款页只列义务，没有退款单/分配视图。
- 质量处置没有 GUI。
- 1280×720、1440×900 在 150% 下表格不可见/文字截断。

### 1.5 测试

上次同一 HEAD 的全量结果：

```text
Tests run: 1164, Failures: 0, Errors: 0, Skipped: 6
```

6 个跳过为 4 个 GUI E2E + 2 个既有备份迁移测试。本轮将重新执行并记录。

## 2. 受保护资产基线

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

根日志：

```text
logs/application.log e54593d86163caa98e53b75b57a97a48ab03311f8d067810718ea2183fe2258e
logs/error.log       c874ce05b242b4f3cd51c011cba7529a4bdca85d9cd3c151891aa5a6b15c8a66
logs 文件数          31
```

旧系统原件清单：

```text
docs/trade-fusion/p3-closure-r2/R2_SQL_EVIDENCE/legacy-originals-r2.sha256
112/112 OK
```

历史交付证据：`docs/trade-fusion/**` 与现有 Git 历史作为只读基线；本轮只新增 `docs/trade-fusion/p4-r4-closure-r1/`，不改旧阶段报告与截图。

未触碰：

- `billing-acceptance/`
- `docs/merge-analysis/`
- `docs/project-cleanup/`
- `dist/Billing.pre-final-20261101/`
- `release-personal/`
- `%LOCALAPPDATA%\\Billing`
- 根 `backup/`、`config/`

## 3. P0 结论

```text
工程接管：PASS
基线读取：PASS
Schema V13 确认：PASS
旧资产/旧原件/根日志：未变化
需新增 V14：是（合并退款 + 质量流转）
禁止事项：未执行
```
