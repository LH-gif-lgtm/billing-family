# V4.6 专业报表与打印验收

- 日期：2026-11-16（V4.6 修订：2026-11-17）；结论：**报表正确性/多字段排序已验；实机打印保持 NOT_VERIFIED**
- V4.6 修订：多字段排序已完整实现并验收（见 `V46_REPORT_DATASET_QUALITY_ACCEPTANCE.md`），
  本文档保留打印状态口径。

## 1. 已完成

- `ReportWorkspace`：条件、列选择/调序、**多字段排序（V4.6：SortSpec 列表/ASC-DESC/空值排序/方案迁移）**、分组、小计/总计、分页、方案保存/加载/重命名/删除。
- 显式 `FieldMeta.Aggregation`：SUM/COUNT/COUNT_DISTINCT/AVERAGE/MIN/MAX/NONE；金额/数量/比率为 NONE 的列不参与合计。
- 全量读取：超过 200 条自动翻页；206 行销售订单在现代报表中 5 页、合计/导出一致；**1005 行采购订单 21 页跨页无重复无遗漏（V4.6）**。
- 导出：25 数据集表头/行数 = 完整授权结果；CSV 复用公式中和/转义；**V4.6 六数据集导出值级比对 + 隐藏列不泄露**。
- 打印：`TradePrintPaginationTest` 2/2（V3.1）；`ReportPrintLayoutTest`（真实 JavaFX 节点）多页渲染、
  页眉标题、第 X/Y 页页码、跨页重复表头、续页「（续）」标记、当前页签打印范围全部 PASS；
  `ReportPrintPaginatorTest` 分块规则 PASS。正式 `src/main` 本轮零变更，历史证据沿用。

## 2. 未完成/残余

| 项 | 状态 |
|---|---|
| 多字段排序 UI | **VERIFIED（V4.6）**：设计器加/删/优先级/方向/空值/恢复默认/方案保存恢复（真实 Stage E2E） |
| A4 横向/纵向、页眉页脚、续页 | VERIFIED（`ReportPrintLayoutTest` H3 断言，代码级）；版式逐项截图矩阵沿用 V3 证据 |
| 实机打印机走纸/页边距 | NOT_VERIFIED（无硬件，不得标 PASS） |
| PDF 输出 | NOT_IMPLEMENTED（当前导出为 CSV；PDF 需另行立项） |
| 方案跨重启持久化 | PARTIAL（内存方案；持久化需 UI/存储接线确认） |
| 25 集逐集金额/特殊字符导出 | **VERIFIED（V4.6）**：六空集升级为值级比对；其余 19 集 = 表头/行数 + 契约级 |

## 3. 结论

- 报表计算正确性（200 条/聚合语义/非加总字段）**VERIFIED**；
- 多字段排序**VERIFIED**（服务级 15 测试 + GUI Stage E2E）；
- 专业打印：分页/页眉页脚/续页/重复表头**代码级 VERIFIED**；实机打印保持 NOT_VERIFIED（无硬件）。
