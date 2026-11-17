# V5.1 数据集与智能库存审计

- 审计日期：2026-11-17
- 结论：25 数据集定义/隔离适配完整，报表语义与权限通过；智能库存安全边界成立（临时参数、不自动下单）。
- **范围**：仅在隔离候选（dev）中可用；最终 ZIP 不包含用户入口（见现代工作台审计）。

## 1. 25 数据集清单（定义数 = 适配实现数 = 25）

| 组 | 数据集 | 正式来源 | 权限要点 |
|---|---|---|---|
| 订单 2 | sales-orders, purchase-orders | 正式订单 Repository（可见仓库） | SALES/PURCHASE BROWSE + 仓库可见 |
| 库存 8 | inventory-balance, inventory-valuation, inventory-ledger, inventory-flow, inventory-turnover, inventory-anomaly, inventory-capital, abc | 正式库存台账/成本池/流水 | INVENTORY BROWSE + 仓库；balance/valuation/capital/abc 需 COST |
| 资金 5 | funds-accounts, funds-flows, funds-settlements, funds-writeoff, funds-unallocated | 正式资金流水/收付/核销 | FUND BROWSE |
| 往来 4 | party-ar, party-ap, party-aging, party-summary | 正式应收/应付 | RECEIVABLE_PAYABLE BROWSE |
| 决策 6 | safety-stock, replenishment, forecast, forecast-error, transfer, inventory-risk | 正式库存/订单/成本事实派生 | INVENTORY BROWSE；replenishment 需 COST；risk 按 COST 可见性降级 |

## 2. 语义与质量

| 检查 | 结果 |
|---|---|
| 字段语义/聚合显式 | `FieldMeta` 显式 `Aggregation.SUM/NONE`；单价/比率/账龄/天数不可加总 |
| 筛选 | 25 集合一搜索/组合条件；修复过 inventory-ledger/funds-flows 搜索缺口 |
| 分页 | 200/201/500/1005 边界；无重复、无遗漏、末页正确 |
| 排序 | 多字段优先级、方向、空值顺序；稳定排序；非法/重复字段拒绝 |
| 汇总 | 汇总仅基于全量读取；不先取 200 再汇总 |
| 导出 | 表头+全量行；CSV 公式中和/RFC4180；导出需 EXPORT |
| 空状态 | 空数据集有明确空结果；不伪造行 |
| 错误状态 | 未实现/无权限/成本/仓库拒绝映射明确 |
| 大数据 | 1005 行 21 页；导出 1006 行；排序逐行一致 |
| 权限 | 模块/成本/导出/仓库；聚合前过滤（ABC 分母不含隐藏仓） |
| 方案持久化 | 多字段排序方案保存/恢复/旧方案迁移；非法字段拒绝 |

证据：`FormalIsolatedReportAdapterTest` 14、`FormalIsolatedDatasetQualityTest` 7、
`ReportBoundaryAcceptanceTest` 1、`ReportMultiSortTest` 15、`PermissionMatrixAcceptanceTest` 3，
本轮全 reactor 339/0/0/0。

## 3. 智能库存安全审计

| 检查 | 结果 | 证据 |
|---|---|---|
| 参数来源 | 结构化临时参数 `NON_PRODUCTION_PROVISIONAL_PARAMETERS`（PROVISIONAL-1） | `DecisionParameters.provisionalDefaults` |
| 参数版本/来源/生效日 | 记录在建议与追溯中 | `ParameterGovernance.Pack` |
| 正式参数升级 | 仅 `approve(approver,basis)` 显式产生 `APPROVED_POLICY_PARAMETERS` | `ParameterGovernance.approve` |
| 数据不足 | 安全库存/补货返回 INSUFFICIENT_DATA，固定回退不伪装训练 | A–H、场景 G |
| 预测/回测 | MA/WMA/SES/季节 naive；时间序回测；WAPE 零分母 NaN；冷启动不虚构 | 引擎 48 |
| 补货建议 | 可用=在库−预留；在途只计一次；MOQ/包装/预算/容量截断 | 引擎/场景 A–D |
| 调拨建议 | 富余/缺口/不变量；不超源仓可用 | 场景 F、TransferEngine |
| 风险预警 | 真实异常/季节模式/数据错误/数据不足分类 | AnomalyEngine |
| 自动下单 | **否**：计算只读；采纳只创建采购**草稿**；无自动提交/审核/入库 | `DecisionCenterService.adoptPurchaseDraft`；新增测试 `computeNeverCreatesOrdersAndAdoptRemainsDraft` |
| 未授权写入 | 无；采纳需显式决策 ID + 确认，幂等/过期/重复拒绝 | A–H、GUI 测试 |

## 4. Q9：智能库存参数政策建议（供用户决策）

**建议选择：继续临时参数，不升级为正式经营政策；先完成小规模试点数据积累后再评审。**

建议的正式化门槛（届时由用户批准）：

1. 至少 90 天真实（或经批准的试点）业务历史；
2. 每个 SKU 至少有 28 个样本日、其中 ≥10 天非零需求；
3. 数据质量：覆盖 ≥80%、成本池完整、库存流水与余额一致；
4. 回测：WAPE 优于固定回退基线，且误差区间覆盖率 ≥80%；
5. 参数来源/版本/批准人/依据齐全，有生效日与复核日；
6. 先只读建议运行 ≥4 周，人工核对无系统性偏差后才允许进入采购决策流程；
7. 任何自动采购/调拨仍禁止；采纳只生成草稿。

不批准 Q9 的后果：智能库存仍只作为临时分析工具，不能用于真实采购决策；不影响经典 ZIP 使用。
批准 Q9 不等于批准 C（载荷接入）或 D（真实账本）。

**不得**由工程自动把临时参数升级为 APPROVED；当前状态保持未升级。
