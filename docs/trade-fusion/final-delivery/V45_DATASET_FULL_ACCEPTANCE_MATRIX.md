# V4.5 25 数据集产品级验收矩阵

- 日期：2026-11-16（V4.6 修订：2026-11-17）；适配器：`p5-modern/billing-formal-isolated`（dev-only）
- 说明：逐数据集登记；**不得把统一 Gateway 测试当作 25 项全部通过**。
- 状态：VERIFIED / PARTIAL / NOT_VERIFIED / N/A
- V4.6 修订：六个夹具为空的数据集已通过真实业务流程补齐并逐项验证（见 V46 报告）。

## 1. 本轮新增验证

| 验证 | 结果 |
|---|---|
| 25 集逐一执行 + 列契约 | 13 项适配器测试全过（含 25 循环） |
| 25 集导出表头/行数 = 完整授权结果 | `everyDatasetExportsAlignedHeaderAndAllAuthorizedRows` PASS |
| 非空数据集搜索过滤 | `searchFilterIsAppliedForEveryNonEmptyDataset` PASS（修复 inventory-ledger/funds-flows 搜索缺口） |
| 206 行大数据集 | 销售订单 206 行：读取/50 行分页/导出 207 行/现代报表 5 页 PASS |
| GUI 逐集渲染 | 真实 Stage 25 集 `DatasetBrowserStageTest` PASS |
| 权限 | 模块/COST/EXPORT 拒绝测试 PASS（通用边界） |
| **V4.6：六空集业务夹具 + 逐集完整管线** | `FormalIsolatedDatasetQualityTest` 7 项 PASS（搜索/组合条件/多字段排序/分页/汇总/导出逐行比对） |
| **V4.6：1005 行采购订单** | `purchaseOrdersBeyondThousandRowsPaginateSortAndExportFully` PASS（21 页、跨页无重复无遗漏、导出 1006 行） |

## 2. 逐数据集矩阵

| # | 数据集 | GUI | 授权 | 筛选 | 分页 | 聚合 | 导出 | 大数据 | 隔离 E2E |
|---|---|---|---|---|---|---|---|---|---|
| 1 | sales-orders | VERIFIED | VERIFIED | VERIFIED | VERIFIED | VERIFIED | VERIFIED | **VERIFIED（206 行）** | VERIFIED |
| 2 | purchase-orders | VERIFIED | VERIFIED | VERIFIED | **VERIFIED（1005 行/21 页）** | VERIFIED | VERIFIED（值级排序逐行比对） | **VERIFIED（1005 行）** | VERIFIED |
| 3 | inventory-balance | VERIFIED | VERIFIED（COST） | VERIFIED | N/A | VERIFIED | VERIFIED | PARTIAL（契约共享） | VERIFIED |
| 4 | inventory-flow | VERIFIED | VERIFIED | VERIFIED | N/A | VERIFIED | VERIFIED | PARTIAL（契约共享） | VERIFIED |
| 5 | inventory-ledger | VERIFIED | VERIFIED | VERIFIED | N/A（行数少单页） | VERIFIED | VERIFIED | PARTIAL（契约共享） | VERIFIED |
| 6 | inventory-valuation | VERIFIED | VERIFIED（COST） | VERIFIED | N/A | VERIFIED | VERIFIED | PARTIAL（契约共享） | VERIFIED |
| 7 | inventory-turnover | VERIFIED | VERIFIED | VERIFIED | N/A | VERIFIED（比率 NONE） | VERIFIED | PARTIAL（契约共享） | VERIFIED |
| 8 | inventory-anomaly | VERIFIED | VERIFIED | **VERIFIED（V4.6 夹具）** | N/A | **VERIFIED（V4.6）** | VERIFIED（管线逐行） | PARTIAL（契约共享） | VERIFIED |
| 9 | funds-accounts | VERIFIED | VERIFIED | VERIFIED | N/A | VERIFIED | VERIFIED | PARTIAL（契约共享） | VERIFIED |
| 10 | funds-flows | VERIFIED | VERIFIED | VERIFIED | N/A | VERIFIED | VERIFIED | PARTIAL（契约共享） | VERIFIED |
| 11 | funds-settlements | VERIFIED | VERIFIED | **VERIFIED（V4.6 夹具）** | N/A | VERIFIED | **VERIFIED（值级=正式仓储）** | PARTIAL（契约共享） | VERIFIED |
| 12 | funds-writeoff | VERIFIED | VERIFIED | **VERIFIED（V4.6 夹具）** | N/A | VERIFIED | **VERIFIED（75%/20% 独立计算）** | PARTIAL（契约共享） | VERIFIED |
| 13 | funds-unallocated | VERIFIED | VERIFIED | **VERIFIED（V4.6 夹具）** | N/A | VERIFIED | **VERIFIED（100.00/5.00 值级）** | PARTIAL（契约共享） | VERIFIED |
| 14 | party-ar | VERIFIED | VERIFIED | VERIFIED | N/A | VERIFIED | VERIFIED | PARTIAL（契约共享） | VERIFIED |
| 15 | party-ap | VERIFIED | VERIFIED | VERIFIED | N/A | VERIFIED | VERIFIED | PARTIAL（契约共享） | VERIFIED |
| 16 | party-aging | VERIFIED | VERIFIED | VERIFIED | N/A | VERIFIED | VERIFIED | PARTIAL（契约共享） | VERIFIED |
| 17 | party-summary | VERIFIED | VERIFIED | VERIFIED | N/A | VERIFIED（金额/数量） | VERIFIED（值级） | PARTIAL（契约共享） | VERIFIED |
| 18 | safety-stock | VERIFIED | VERIFIED | VERIFIED | N/A | VERIFIED（固定 20/不足标记） | VERIFIED | PARTIAL（契约共享） | VERIFIED |
| 19 | replenishment | VERIFIED | VERIFIED（COST） | VERIFIED | N/A | VERIFIED（保守参数） | VERIFIED | PARTIAL（契约共享） | VERIFIED |
| 20 | forecast | VERIFIED | VERIFIED | VERIFIED | N/A | VERIFIED（无历史=0） | VERIFIED | PARTIAL（契约共享） | VERIFIED |
| 21 | forecast-error | VERIFIED | VERIFIED | **VERIFIED（V4.6 夹具）** | N/A | **VERIFIED（3 模型回测）** | VERIFIED（管线逐行） | PARTIAL（契约共享） | VERIFIED |
| 22 | transfer | VERIFIED | VERIFIED | **VERIFIED（V4.6 两仓夹具）** | N/A | **VERIFIED（数量 SUM）** | VERIFIED（管线逐行） | PARTIAL（契约共享） | VERIFIED |
| 23 | inventory-risk | VERIFIED | VERIFIED | VERIFIED | N/A | VERIFIED | VERIFIED | PARTIAL（契约共享） | VERIFIED |
| 24 | inventory-capital | VERIFIED | VERIFIED（COST） | VERIFIED | N/A | VERIFIED | VERIFIED | PARTIAL（契约共享） | VERIFIED |
| 25 | abc | VERIFIED | VERIFIED（COST） | VERIFIED | N/A | VERIFIED（A/B/C 规则） | VERIFIED | PARTIAL（契约共享） | VERIFIED |

- "PARTIAL（契约共享）"含义：分页/大数据读取走同一 `ReportWorkspace.readAll` 代码路径，
  已在 206 行（sales-orders）与 1005 行（purchase-orders）验证；这些数据集行数由业务基数
  （SKU×仓库、账户数等）决定，构造 1000 行业务数据不适用，未逐一构造超大数据集。

## 3. 未完成/残余

1. 除 sales-orders/purchase-orders 外，其余 23 集的超大数据构造不适用（见上），分页契约共享已验证；如需逐集大数据需先扩展业务夹具基数；
2. 6 个决策集仍为 `NON_PRODUCTION_PROVISIONAL_PARAMETERS`，不得作为生产采购/预测；
3. GUI 验证为 dev 浏览器渲染，不等于正式产品入口验收；
4. 条件组合验证覆盖"等于/包含"工作区路径；日期范围/数值区间的适配器原生过滤（BusinessQuery.status/warehouseId）仍按 V4.5 状态。

## 4. 证据

- `evidence/v4-formal-adapter/`：适配器测试、Stage 测试、全量 p5 日志；
- V4.6 新增：`FormalIsolatedDatasetQualityTest`（7 项）、`ReportMultiSortTest`（15 项）、
  `ShowcaseStageTest#reportDesignerMultiSortConfigureSaveRestoreAndClear`（真实 Stage）；
- 相关源文件：`FormalIsolatedReportAdapterTest`（14 项）、`DatasetBrowserStageTest`、`UnifiedIsolatedStageTest`。
