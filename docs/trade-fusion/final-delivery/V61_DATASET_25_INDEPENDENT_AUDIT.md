# V6.1 25 数据集独立审计

- 日期：2026-11-17
- 测试对象：正式适配器 `FormalIsolatedReportAdapter`（已编入正式 JAR）与 `ReportWorkspace`
- 本轮新增：`fullPipelineAppliesToAllTwentyFiveDatasets`（25/25 全管线）
- 结果：`FormalIsolatedDatasetQualityTest` **8/0/0/0**；`FormalIsolatedReportAdapterTest` 14/0；
  `PermissionMatrixAcceptanceTest` 3/0；`ReportBoundaryAcceptanceTest` 1/0。
- 说明：每个数据集均执行“全量读取→搜索→条件过滤→多字段排序→分页→汇总→导出”管线；
  200+ 行压力仅对订单数据集适用（见备注）。

## 1. 逐集登记

| # | 数据集 | 数据来源（正式） | 全管线 | 200+ 行 | 权限 | 状态 | 备注 |
|---|---|---|---|---|---|---|---|
| 1 | sales-orders | 正式订单 Repository（可见仓） | PASS | PASS（201/1005） | SALES BROWSE + 仓库 | VERIFIED | 200+ 专项 |
| 2 | purchase-orders | 正式订单 Repository（可见仓） | PASS | PASS（1005） | PURCHASE BROWSE + 仓库 | VERIFIED | 1005 行 21 页 |
| 3 | inventory-balance | 正式库存台账/成本池 | PASS | N/A（按 SKU×仓） | INVENTORY + COST + 仓库 | VERIFIED | 成本字段 |
| 4 | inventory-valuation | 正式成本池 | PASS | N/A | INVENTORY + COST | VERIFIED | — |
| 5 | inventory-ledger | 正式库存流水 | PASS | N/A（按流水） | INVENTORY + 仓库 | VERIFIED | — |
| 6 | inventory-flow | 正式库存流水汇总 | PASS | N/A | INVENTORY + 仓库 | VERIFIED | — |
| 7 | inventory-turnover | 库存/流水派生 | PASS | N/A（维度） | INVENTORY + 仓库 | VERIFIED | 比率不可加总 |
| 8 | inventory-anomaly | 质检/破损/可用量 | PASS | N/A（异常行） | INVENTORY + 仓库 | VERIFIED | 六集专项 |
| 9 | inventory-capital | 成本池×在库 | PASS | N/A | INVENTORY + COST | VERIFIED | 资金占用 |
| 10 | abc | 成本池 ABC | PASS | N/A（SKU 维度） | INVENTORY + COST | VERIFIED | 聚合前过滤已验 |
| 11 | funds-accounts | 正式资金流水/账户 | PASS | N/A（账户维度） | FUND BROWSE | VERIFIED | — |
| 12 | funds-flows | 正式资金流水 | PASS | N/A（按流水） | FUND BROWSE | VERIFIED | — |
| 13 | funds-settlements | 正式收付款 | PASS | N/A（按单据） | FUND BROWSE | VERIFIED | 六集专项 |
| 14 | funds-writeoff | 正式核销 | PASS | N/A | FUND BROWSE | VERIFIED | 独立核销进度 |
| 15 | funds-unallocated | 正式未分配收付 | PASS | N/A | FUND BROWSE | VERIFIED | 六集专项 |
| 16 | party-ar | 正式应收 | PASS | N/A（按单据） | RECEIVABLE_PAYABLE BROWSE | VERIFIED | — |
| 17 | party-ap | 正式应付 | PASS | N/A | RECEIVABLE_PAYABLE BROWSE | VERIFIED | — |
| 18 | party-aging | 正式应收/应付账龄 | PASS | N/A | RECEIVABLE_PAYABLE BROWSE | VERIFIED | D-11=B 口径 |
| 19 | party-summary | 正式应收/应付汇总 | PASS | N/A（往来单位维度） | RECEIVABLE_PAYABLE BROWSE | VERIFIED | 聚合 |
| 20 | safety-stock | 正式库存/需求事实 | PASS | N/A（SKU×仓） | INVENTORY BROWSE | VERIFIED | 临时参数标注 |
| 21 | replenishment | 正式库存/订单/成本 | PASS | N/A | INVENTORY + COST | VERIFIED | 不自动下单 |
| 22 | forecast | 正式销售历史 | PASS | N/A | INVENTORY BROWSE | VERIFIED | 冷启动如实 |
| 23 | forecast-error | 正式历史回测 | PASS | N/A | INVENTORY BROWSE | VERIFIED | 六集专项 |
| 24 | transfer | 正式多仓库存 | PASS | N/A | INVENTORY BROWSE | VERIFIED | 不变量校验 |
| 25 | inventory-risk | 正式库存/成本 | PASS | N/A | INVENTORY BROWSE (+COST 可见性) | VERIFIED | 按成本可见性降级 |

**统计：VERIFIED 25 / PARTIAL 0 / BLOCKED 0 / NOT_VERIFIED 0**（限本审计范围）。

## 2. 共享验收项

| 检查 | 结果 | 证据 |
|---|---|---|
| 数据来源为正式服务/仓储 | PASS | 适配器 switch + 服务调用；无 SyntheticWorld 回退 |
| 无固定金额/夹具冒充 | PASS | 业务夹具经正式 Service 写入；预期独立计算 |
| 搜索 | PASS（25 集） | `searchFilterIsAppliedForEveryNonEmptyDataset` |
| 条件过滤/排序/分页/汇总 | PASS（25 集） | 本轮 `fullPipelineAppliesToAllTwentyFiveDatasets` |
| CSV 导出 | PASS（25 集） | `everyDatasetExportsAlignedHeaderAndAllAuthorizedRows` + 全管线 |
| 空数据 | PASS（定义/空集适配） | 空集适配返回 0，不伪造行；V4.5 逐集 |
| 错误/权限拒绝 | PASS | 模块/COST/EXPORT/仓库；`PermissionMatrixAcceptanceTest` |
| 聚合前过滤 | PASS | ABC 分母仅可见仓；权限测试 |
| 撤权即时生效 | PASS | DatasetBrowser onShow 重新查询并清空；决策中心已修复（V6.1） |
| 会话失效 | PASS | 适配器 `requireSession`（D49-01 修复） |
| 200+ 行 | PASS（订单）；N/A（维度/聚合集） | 201/1005 分页导出 |

## 3. 限制

- 200+ 行压力不适用于账户/往来单位/SKU 维度数据集；不能为了“每集 200 行”制造重复维度。
- 10000 行正式 ZIP 内压测未单独执行；1005 行为当前最大实证。
- 数据集页面需先在「商贸经营」绑定商贸操作员；未绑定显示明确提示，不显示假数据。
