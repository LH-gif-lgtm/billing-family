# P5-R10 基线与复用审计

## 事实基线（2026-11-11）

```text
HEAD：fa8fe1e
分支：feature/trade-fusion-p4-r1-closure
Schema：V17（不改）
正式成本策略：MOVING_AVERAGE（不改）；FIFO 保留
工作区：仅 R6/R7 遗留 3 文件修改 + 用户未跟踪目录（保留）
正式回归：1297 / 1276 pass / 0 fail / 0 error / 21 skip
原型：31 / 31 pass（R9）
Gate 0：BLOCKED（G0-1 引擎跨文件覆盖、G0-2 符号链接）
```

## 直接复用（禁止重复实现）

| 现有能力 | 位置 | R10 用法 |
|---|---|---|
| 报表引擎（过滤/排序/分组/小计/合计/分页/列宽/方案） | `ReportEngine` | 新增 8 个决策数据集复用同一引擎与设计器 |
| 数据集目录与权限过滤 | `ReportDatasets` | 新增安全库存/补货/预测/误差/调拨/资金/ABC/风险汇总 |
| 场景管理（管理员切换、状态重建） | `DemoScenario` / `SyntheticDataProvider` | 新增 10 个决策场景，不覆盖旧场景 |
| 权限模型（仓/COST/EXPORT/只读） | `SyntheticPermissionProvider` | 决策页与数据集复用同一判定 |
| 仓库范围过滤 | `SyntheticBusinessRepository` | 决策输入只取可见行 |
| UI 组件（stats/table/records/drawer/badge/属性列表） | `Ui` | 六个决策页面复用 |
| 图表与主题 | `AnalysisPages.Trend` / 主题切换 | 预测曲线、风险趋势复用绘制思路 |
| 全局搜索与详情路由 | `Workbench` | 决策建议跳转采购/库存/报表 |
| 智能分析中心 | `AnalysisPages.intelligence` | 风险卡与服务水平联动 |
| 性能基准框架 | `PrototypePerformanceTest` / `ReportEngineTest` | 决策批量性能扩展 |

## R10 新增（原型内）

1. 确定性需求历史（365 天/商品/仓库，固定种子、无随机展示数据）。
2. 安全库存三模型（固定/需求波动/需求+提前期波动）、服务水平 Z 值。
3. 补货点、库存位置、包装倍数、MOQ、预算与容量约束。
4. 预测四模型（MA/WMA/SES/季节朴素）+ 滚动回测（MAE/WAPE/Bias）+ 模型选择。
5. 12 类库存风险规则与证据字段。
6. 多仓调拨建议与 8 条不变量。
7. 库存资金/周转/ABC/集中度/方案成本对比。
8. 决策报表数据集与 UI 页面、驾驶舱联动。

## 统计口径统一

- 需求：过去 365 天日销量序列（合成确定性）。
- 提前期：按供应商基准天数与标准差，场景可放大。
- 库存位置：`IP = onHand + onOrder − backorders`；原型中 onOrder = 已审核/部分执行的采购未履约数量，backorders = 0（无真实欠交），不可售与待检不计入 onHand。
- 成本：沿用 `Stock.unitCost`；无 COST 权限时决策金额字段整体隐藏/拒绝。
- 资金：库存金额 = 实物数量 × 单位成本；采购金额 ≠ 销售成本。

## 风险边界

所有新代码位于 `p5-prototype/`，不引用正式类路径、SQL、文件或网络；隔离边界测试继续强制执行。原型不接受真实账本数据，不生成正式采购/调拨单。
