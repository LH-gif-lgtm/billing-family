# P4_R4_BASELINE_AUDIT

- 日期：2026-11-07
- 分支：`feature/trade-fusion-p4-r1-closure`
- 起始 HEAD：`06993376b711c28bdbd7d45d95caca49b36fc5cc`
- 起始状态：P4-R3 已提交，工作区只有用户未跟踪目录
- Schema：V13 / 82 表；本阶段未新增 V14
- P4-R3 基线：1155 个测试，0 失败，0 错误，5 跳过

## 1. 保护和边界

以下资产在本阶段开始时记录 SHA-256，结束时复核：

- `release-personal/Billing/Billing.exe`
- `release-personal/Billing/app/billing.jar`
- `dist/Billing/Billing.exe`
- `dist/Billing/app/billing.jar`
- `dist/Billing/data/billing.db`
- `data/billing.db`

旧原件清单 112 个；根 `logs/` 31 个。均只读审计，未运行旧程序、未迁移真实账本、未修复旧 MDB。

## 2. 现有能力

- 采购入库过账生成应付；销售出库过账生成应收。
- 付款登记与核销、收款登记与核销、资金流水、往来中心、对账页已在 P4-R3 落地。
- `TradeDocumentService` 已支持 `PURCHASE_RETURN` / `SALE_RETURN` 单据类型和库存/成本/往来过账骨架。
- `TradeRefundService` 已有退款义务基础模型，但缺少查询、原因、日期和 GUI。
- 库存模型没有质量状态字段。

## 3. 本阶段设计约束

1. 不新增 Schema V14；退货与退款复用 V13 表。
2. 退货必须关联已过账来源单据和来源行，累计可退数量受控。
3. 销售退货质量处置不伪造字段：待检/破损/不可售进入独立处置仓，库存与成本仍走正式台账。
4. 退款是独立资金事实，不由退货直接写资金；退款冲正只反向事实，不删除记录。
5. GUI 不传可信 `operatorId`，身份只从 `SecuritySession` 取。
6. 所有测试使用临时 SQLite 库，不连接真实账本。

## 4. 结论

```text
基线读取：PASS
Schema 稳定性：V13 未改
保护资产：6/6 未变
旧原件：112/112
本阶段主要缺口：退货/退款 GUI、质量处置、退款查询与冲正
```
