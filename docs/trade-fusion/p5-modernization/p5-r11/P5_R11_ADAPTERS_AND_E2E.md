# P5-R11 合成适配器与四条闭环

## 适配器（全部共用 `SyntheticWorld` 单一状态）

| 适配器 | 数据 | 权限 |
|---|---|---|
| PurchaseAdapter / SalesAdapter | 订单表/详情，仓库过滤 | PROCUREMENT / SALES + 仓库 |
| InventoryAdapter | 余额、流水、SKU 卡、调拨建议 | INVENTORY + 仓库 + COST（金额） |
| SettlementAdapter | 账户、流水、应收应付 | SETTLEMENT |
| ReportAdapter | 25 定义、8 可执行、CSV 导出文本 | REPORTS + COST/EXPORT |
| DecisionAdapter | 决策输入、风险、补货、预测、调拨 | DECISIONS + 仓库 + COST |

## 闭环验收（`BusinessFlowTest` 5 项全过）

| 闭环 | 序列 | 断言 |
|---|---|---|
| 采购 | 审核→收货 8→付款 500 | 库存 +8、应付 +金额、余额 −500、流水引用 |
| 销售 | 审核→出库 5→收款 500 | 库存 −5、应收 +金额、余额 +500 |
| 库存 | A→B 调拨 5→到货 3 | 来源 −5、在途 5→2、目标 +3、总量守恒、同仓/超量拒绝 |
| 智能库存 | 16 条输入→风险/补货/预测 | 建议非负、包装倍数、容量上限、不创建订单、单仓无调拨 |
| 共用状态 | 四闭环连续执行 | 订单/库存/往来/资金/决策输入同步变化 |

`ShowcaseStageTest` 一键执行四条闭环并断言结果日志（`integration/dashboard.png`）。
