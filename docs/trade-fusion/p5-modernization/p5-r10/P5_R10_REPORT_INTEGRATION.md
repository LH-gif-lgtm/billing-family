# P5-R10 报表中心联动

## 复用关系

R9 的 `ReportEngine` 与专业设计器未改动核心能力；R10 仅新增 8 个数据集 loader，全部调用 `DecisionEngine.datasetRows`，共享同一决策结果：

| 数据集 ID | 名称 | 关键字段 | 权限 |
|---|---|---|---|
| `safety-stock` | 安全库存分析 | 模型、服务水平、日均、σ、提前期、SS、现有、差距 | 决策中心可读 |
| `replenishment` | 补货建议 | 库存位置、ROP、建议量、金额、优先级、供应商 | 决策中心 |
| `forecast` | 需求预测 | 模型、30 天总量、MAE/WAPE/Bias、可信度 | 决策中心 |
| `forecast-error` | 预测误差 | 各模型 MAE/WAPE/Bias/验证点 | 决策中心 |
| `transfer` | 多仓调拨建议 | 来源/目标、数量、盈余/缺口、成本 | 决策中心 |
| `inventory-risk` | 库存风险汇总 | 风险 ID、类型、等级、证据、建议 | 决策中心 |
| `inventory-capital` | 库存资金占用 | 分类、实物、金额、年化需求 | 需 COST |
| `abc` | ABC 分类 | 金额、占比、累计、分级 | 需 COST |

## 能力复用

- 字段选择、列顺序、列宽、最多 3 条条件 + AND/OR、排序、分组小计、合计、分页（每页 20 行）、方案保存/另存为/重命名/删除/恢复。
- 数据行仍由报表引擎实时过滤/汇总，小计与合计不是硬编码。
- 统计一致：决策页展示的 SS/补货/预测结果与报表数据集同源，避免两套口径。

## 测试

- `PrototypeStageTest.decisionDatasetsAppearInReportDesigner`：目录出现 8 个数据集；设计器选择第 18 个数据集（safety-stock 之后索引）预览有匹配；NO_COST 下 ABC 数据集入口消失。
- `ReportEngineTest` 继续覆盖引擎的过滤/分组/分页，与服务端无关。
- 截图：`evidence/stage-captures/decisions/report-dataset.png`（设计器预览安全库存数据集）。

## 边界

导出仍为“预览”，不生成文件；报表方案仅内存保存；不接入正式报表引擎与真实数据库。
