# P5-R10 真实 JavaFX 验收

执行：`P5_PROTOTYPE_STAGE=true`，真实 `Stage`/`Scene` 控件事件，非离屏 mock。测试类 `PrototypeStageTest` 共 13 项，全部通过（BUILD SUCCESS）。

## 决策中心测试

`decisionCenterCoversSixPagesWithRealControls`（1440×900）：

1. 导航到 `nav-decisions`，标题“智能库存决策”，总览表与统计渲染（实测 39ms）。
2. 风险页：等级筛选、表格行、打开详情抽屉（`dec-risk-handle` 存在），截图。
3. 安全库存：服务水平 95%→99%，逐行安全库存求和后严格增加（实测重算 8ms），截图。
4. 补货页：计划按钮存在；截图。
5. 预测页：切换 90 天与移动平均、统计含“件”、切换回 30 天；截图（含历史/预测曲线与回测表）。
6. 多仓页与资金页：表格/统计渲染；截图。

`decisionCenterRespectsReadOnlyAndCostPermissions`：

- READ_ONLY：补货计划按钮禁用；若存在调拨建议，模拟按钮禁用；截图。
- NO_COST：资金页出现“权限拒绝”徽章；补货金额列含“—”；截图。
- A 仓：多仓页无空状态、无跨仓建议；截图。

`decisionDatasetsAppearInReportDesigner`：

- 报表目录出现安全库存/补货/ABC 入口；设计器预览安全库存数据集有匹配行；NO_COST 下 ABC 入口消失。

## 数据压力与既有回归

- 千级报表分页：1,515 条匹配/76 页，预览 57ms。
- R8/R9 场景、驾驶舱、智能分析、报表设计器、身份切换、视觉矩阵等 10 项原有 Stage 测试继续通过。

## 截图索引

`evidence/stage-captures/decisions/`：overview、risk-drawer、safety-stock、replenishment、forecast、transfers、capital、readonly、no-cost-denied、warehouse-a、report-dataset。
矩阵截图：`evidence/stage-captures/matrix/`（5 分辨率 × 2 主题 × 3 缩放，含新决策中心路由）。

## 声明

- 所有交互按钮均有实际效果；无占位按钮。
- 截图来自真实窗口渲染（Stage snapshot），非桌面裁切。
- 原型验收不改变 Gate 0；安全门禁见 `P5_R10_OPEN_ISSUES.md` 与 R9 Gate 0 文档。
