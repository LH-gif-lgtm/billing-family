# P5-R11 基线与差异审计

基线：HEAD `3f259e1`，分支 `feature/trade-fusion-p4-r1-closure`，Schema V17，MOVING_AVERAGE / FIFO 不变，Gate 0 BLOCKED。正式模块本轮零改动；R11 新增独立模块 `p5-modern/billing-ui-kit` 与 `p5-modern/billing-integration`。

## 能力矩阵（核对字段、状态机、权限、口径，而非页面名）

| 能力 | 正式工程 | 隔离原型 | 可复用 | R11 补齐 |
|---|---|---|---|---|
| 驾驶舱 | 家庭账本总览 | 商贸 KPI/待办/风险 | 原型布局与组件 | 集成壳只读驾驶舱 |
| 采购 | 订单/审核/收货/应付完整 | 演示全流程 | 状态机与字段 | `OrderReadPort` + 合成适配器 |
| 销售 | 订单/出库/应收完整 | 演示全流程 | 同上 | 同上 |
| 库存 | 余额/流水/调拨/盘点/仓库 ACL | 演示库存/调拨 | ACL 语义 | `InventoryReadPort` + 单仓隔离 |
| 资金 | 账户/流水/核销 | 演示资金 | 核销语义 | `SettlementReadPort` |
| 退货 | 退货/退款/冲正 | 演示 | 状态机 | 未纳入 R11 闭环 |
| 报表 | 凭证页已验收，无正式报表引擎 | 25 数据集设计器 | 引擎/口径/UI | `ReportCatalog` 25 定义 + 8 可执行 |
| 智能库存 | 无正式服务 | R10 六系统 | 算法/输入 | `DecisionInput` 契约 + 简化验证口径 |

## 结论

R11 交付“契约 + 合成适配器 + 演示壳”的集成基础，不切换正式 UI、不接正式数据；正式接入差异与顺序见 `P5_R11_FINAL_ACCEPTANCE.md` 与剩余路线图。
