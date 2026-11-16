# V4.5 25 数据集产品级验收矩阵

- 日期：2026-11-16；适配器：`p5-modern/billing-formal-isolated`（dev-only）
- 说明：逐数据集登记；**不得把统一 Gateway 测试当作 25 项全部通过**。
- 状态：VERIFIED / PARTIAL / NOT_VERIFIED / N/A

## 1. 本轮新增验证

| 验证 | 结果 |
|---|---|
| 25 集逐一执行 + 列契约 | 13 项适配器测试全过（含 25 循环） |
| 25 集导出表头/行数 = 完整授权结果 | `everyDatasetExportsAlignedHeaderAndAllAuthorizedRows` PASS |
| 非空数据集搜索过滤 | `searchFilterIsAppliedForEveryNonEmptyDataset` PASS（修复 inventory-ledger/funds-flows 搜索缺口） |
| 206 行大数据集 | 销售订单 206 行：读取/50 行分页/导出 207 行/现代报表 5 页 PASS |
| GUI 逐集渲染 | 真实 Stage 25 集 `DatasetBrowserStageTest` PASS |
| 权限 | 模块/COST/EXPORT 拒绝测试 PASS（通用边界） |

## 2. 逐数据集矩阵

| # | 数据集 | GUI | 授权 | 筛选 | 分页 | 聚合 | 导出 | 大数据 | 隔离 E2E |
|---|---|---|---|---|---|---|---|---|---|
| 1 | sales-orders | VERIFIED | VERIFIED | VERIFIED | VERIFIED | VERIFIED | VERIFIED | **VERIFIED（206 行）** | VERIFIED |
| 2 | purchase-orders | VERIFIED | VERIFIED | VERIFIED | N/A（单页） | VERIFIED | VERIFIED | NOT_VERIFIED | VERIFIED |
| 3 | inventory-balance | VERIFIED | VERIFIED（COST） | VERIFIED | N/A | VERIFIED | VERIFIED | NOT_VERIFIED | VERIFIED |
| 4 | inventory-flow | VERIFIED | VERIFIED | VERIFIED | N/A | VERIFIED | VERIFIED | NOT_VERIFIED | VERIFIED |
| 5 | inventory-ledger | VERIFIED | VERIFIED | VERIFIED | N/A | VERIFIED | VERIFIED | NOT_VERIFIED | VERIFIED |
| 6 | inventory-valuation | VERIFIED | VERIFIED（COST） | VERIFIED | N/A | VERIFIED | VERIFIED | NOT_VERIFIED | VERIFIED |
| 7 | inventory-turnover | VERIFIED | VERIFIED | VERIFIED | N/A | VERIFIED（比率 NONE） | VERIFIED | NOT_VERIFIED | VERIFIED |
| 8 | inventory-anomaly | VERIFIED | VERIFIED | N/A（夹具空） | N/A | N/A | VERIFIED | NOT_VERIFIED | VERIFIED |
| 9 | funds-accounts | VERIFIED | VERIFIED | VERIFIED | N/A | VERIFIED | VERIFIED | NOT_VERIFIED | VERIFIED |
| 10 | funds-flows | VERIFIED | VERIFIED | VERIFIED | N/A | VERIFIED | VERIFIED | NOT_VERIFIED | VERIFIED |
| 11 | funds-settlements | VERIFIED | VERIFIED | N/A（夹具空） | N/A | VERIFIED | VERIFIED | NOT_VERIFIED | VERIFIED |
| 12 | funds-writeoff | VERIFIED | VERIFIED | N/A（夹具空） | N/A | VERIFIED | VERIFIED | NOT_VERIFIED | VERIFIED |
| 13 | funds-unallocated | VERIFIED | VERIFIED | N/A（夹具空） | N/A | VERIFIED | VERIFIED | NOT_VERIFIED | VERIFIED |
| 14 | party-ar | VERIFIED | VERIFIED | VERIFIED | N/A | VERIFIED | VERIFIED | NOT_VERIFIED | VERIFIED |
| 15 | party-ap | VERIFIED | VERIFIED | VERIFIED | N/A | VERIFIED | VERIFIED | NOT_VERIFIED | VERIFIED |
| 16 | party-aging | VERIFIED | VERIFIED | VERIFIED | N/A | VERIFIED | VERIFIED | NOT_VERIFIED | VERIFIED |
| 17 | party-summary | VERIFIED | VERIFIED | VERIFIED | N/A | VERIFIED（金额/数量） | VERIFIED（值级） | NOT_VERIFIED | VERIFIED |
| 18 | safety-stock | VERIFIED | VERIFIED | VERIFIED | N/A | VERIFIED（固定 20/不足标记） | VERIFIED | NOT_VERIFIED | VERIFIED |
| 19 | replenishment | VERIFIED | VERIFIED（COST） | VERIFIED | N/A | VERIFIED（保守参数） | VERIFIED | NOT_VERIFIED | VERIFIED |
| 20 | forecast | VERIFIED | VERIFIED | VERIFIED | N/A | VERIFIED（无历史=0） | VERIFIED | NOT_VERIFIED | VERIFIED |
| 21 | forecast-error | VERIFIED | VERIFIED | N/A（无有效回测） | N/A | N/A | VERIFIED | NOT_VERIFIED | VERIFIED |
| 22 | transfer | VERIFIED | VERIFIED | N/A（单仓空） | N/A | N/A | VERIFIED | NOT_VERIFIED | VERIFIED |
| 23 | inventory-risk | VERIFIED | VERIFIED | VERIFIED | N/A | VERIFIED | VERIFIED | NOT_VERIFIED | VERIFIED |
| 24 | inventory-capital | VERIFIED | VERIFIED（COST） | VERIFIED | N/A | VERIFIED | VERIFIED | NOT_VERIFIED | VERIFIED |
| 25 | abc | VERIFIED | VERIFIED（COST） | VERIFIED | N/A | VERIFIED（A/B/C 规则） | VERIFIED | NOT_VERIFIED | VERIFIED |

## 3. 未完成/残余

1. 大数据量（>200/1000）仅对销售订单做了 206 行；其余 24 集仍为单向夹具，`LARGE_DATA_VERIFIED` 未完成；
2. 筛选验证是"取源行首个文本值"的冒烟级；条件组合、日期范围、数值区间未逐集覆盖；
3. 导出仅验证表头与行数；除 party-summary 外未逐集比对金额/中文/特殊字符；
4. 6 个决策集仍为 `NON_PRODUCTION_PROVISIONAL_PARAMETERS`，不得作为生产采购/预测；
5. GUI 验证为 dev 浏览器渲染，不等于正式产品入口验收。

## 4. 证据

- `evidence/v4-formal-adapter/`：适配器测试、Stage 测试、全量 p5 日志；
- 相关源文件：`FormalIsolatedReportAdapterTest`（13 项）、`DatasetBrowserStageTest`、`UnifiedIsolatedStageTest`。
