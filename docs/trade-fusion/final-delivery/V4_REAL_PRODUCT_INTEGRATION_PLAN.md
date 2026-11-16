# V4 真实产品集成计划与里程碑状态

- 日期：2026-11-16；基线：`ee69923` 起（分支 `feature/trade-fusion-p4-r1-closure`）
- 目标：把已有正式业务实现、现代报表/数据集与发行工程连成可使用产品；**不访问真实账本**。

## 1. 里程碑

| # | 里程碑 | 状态 | 证据 |
|---|---|---|---|
| 0 | 真实 Git/受保护文件/门禁/CVE 计划触发复核 | DONE | 3 个受保护文件未动；Hook `3d0098ac…`；CVE 2026-11-16 19:49 真实触发 result=0 |
| 1 | 报表正确性 P0（200 条截断/列位置猜聚合） | **DONE** | `V4_REPORT_CORRECTNESS_ACCEPTANCE.md`；29 项测试；p5 170/0/0/0 |
| 2 | 现代工作台 ↔ 正式服务差距矩阵 | **DONE** | `V4_MODERN_WORKSPACE_INTEGRATION_MATRIX.md` |
| 3 | 25 数据集隔离适配 | **25/25 DONE（6 决策集固定保守参数+数据不足标注）** | `V4_DATASET_25_ACCEPTANCE_MATRIX.md`；`billing-formal-isolated` 9/9 + Stage |
| 4 | 现代数据集 GUI（浏览/筛选/分页/合计/导出预览） | **DONE（dev-only）** | `DatasetBrowser` + `DatasetBrowserStageTest` 逐集 25 |
| 5 | 统一隔离入口（商贸 FXML + 财务分析 + 19 数据集） | **DONE（dev-only）** | `V4_UNIFIED_GUI_E2E_REPORT.md`；跨模块写入→刷新 |
| 6 | 智能库存正式集成 | **ADAPTER DONE（保守参数）/ 生产决策配置待政策** | `V4_SMART_INVENTORY_ACCEPTANCE.md` |
| 7 | 发行运行时许可（Temurin） | **IN_PROGRESS** | `Fetch-Temurin21.ps1`；官方 API + SHA-256 |
| 8 | 最终 ZIP 重建与部署验收 | PENDING（依赖 #7） | 待 Temurin 下载/重建 |
| 9 | 全域缺口与最终 B1/用户决策 | IN_PROGRESS | 见 `V4_FINAL_GAP_REGISTER.md`（收口时生成） |

## 2. 边界

- B1=`PENDING_USER_DECISION`、FORMAL_ACCESS=`DISABLED`、GATE0=`NOT_APPROVED` 未改变；
- 正式应用对 `com.billing.integration.*` 引用仍为 0；新适配器/浏览器/统一入口均为 dev/test 模块，
  不进入发行 ZIP；
- 所有验收数据为合成/隔离 SQLite；未访问真实账本、真实 MDB 或用户数据目录；
- 智能库存 6 数据集不使用合成需求序列冒充正式输入；保持 `DEFINITION_ONLY`。

## 3. 已知限制

1. 现代数据集浏览器只读；业务写入由正式商贸工作台完成（同一统一入口）。
2. 25/25 数据集已接隔离正式服务；6 集决策数据使用固定保守参数并标注数据不足，生产使用需提前期/MOQ/包装/服务水平配置与政策确认。
3. 导出仅对 party-summary 做了逐字节断言；其余 18 集代码通用、待逐集断言。
4. 多用户/DPI 实机验收仍 BLOCKED（无第二交互账户）。
5. Temurin 下载因网络带宽以约 70KB/s 进行；下载完成后才可重建候选。

## 4. 下一步

- 等待 Temurin 下载 → 校验 SHA-256 → 重建 app-image/ZIP → 双部署验收 → 更新许可证声明；
- 补齐 6 个智能库存数据集的正式输入模型（需新读模型/政策确认，不修改 Schema V17）；
- 逐集导出断言与主产品 UI 接线（须 B1/C 阶段授权）；
- 更新最终 B1 申请、独立审计、主控台账与用户决策。
