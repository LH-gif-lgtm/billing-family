# V4.8 V4 统一隔离 GUI E2E 报告

- 日期：2026-11-16；性质：开发/验收专用，不改变正式发行入口
- 入口：`p5-modern/billing-formal-isolated` → `UnifiedIsolatedApp`
- 数据：显式隔离目录（默认 `build/formal-isolated-unified`），临时 SQLite + 合成期初/订单；
  **未打开 `%LOCALAPPDATA%\Billing`，未触碰真实账本**

## 1. 统一入口结构

`UnifiedIsolatedApp` 在同一 JavaFX Stage 内提供三个 Tab：

| Tab | 内容 | 数据来源 |
|---|---|---|
| 商贸经营 | 正式 `trade_workbench.fxml` / `TradeWorkbenchController` | 正式 `TradeServices` + 隔离 SQLite |
| 财务分析 | 正式 `reports.fxml` / `ReportCenterController` | 正式服务（账龄/毛利/凭证/家庭报表） |
| 数据集（25） | `DatasetBrowser` + `ReportWorkspace` | `FormalIsolatedReportAdapter` → 正式服务（6 决策集含保守参数标注） |

## 2. 真实 Stage 验收（`UnifiedIsolatedStageTest` 1/1）

- 真实 JavaFX Stage 加载 1600×960；断言 `TabPane` 3 个 Tab；
- 正式 FXML 页面无加载错误（`#unified-load-error` 不存在）；
- 数据集 Tab 25 个可用数据集；`party-summary` 渲染 2 行，合计 500.00/300.00；
- **跨模块闭环**：`sales-orders` 初始 1 行 → 通过正式 `TradeOrderService` 创建新销售订单 →
  同一 GUI `refresh()` 后 2 行，证明现代数据集读取的是正式服务事实，而非静态夹具；
- 独立 `DatasetBrowserStageTest`：真实 Stage 逐集渲染 25 个数据集，`inventory-ledger` 1 行、
  导出预览 3 行（party-summary）。

## 3. 与既有正式 GUI E2E 的关系

- 正式主应用已有 V1–V3 GUI E2E（20 项，受保护文件 `TradeGuiE2ETest`）覆盖：
  登录/绑定、期初建账→总账→冲销→重建、采购/销售/收付款/退货、库存/资金/报表、
  撤权、备份恢复、重启持久化、数据隔离等；
- 本报告新增的是**现代数据集工作台与正式服务的同进程集成**，不替代正式 GUI E2E；
- 两者均使用合成数据与隔离 SQLite，均不代表真实账本验收。

## 4. 未完成/如实披露

| 项 | 状态 |
|---|---|
| 现代浏览器写操作 | 只读；业务写入仍由正式商贸工作台完成 |
| 智能库存 6 数据集 | 已接入隔离适配；提前期/MOQ/包装/服务水平为固定保守参数并标注数据不足，生产决策需政策配置 |
| 25/25 全部 GUI | 25/25（dev 浏览器逐集渲染）；生产 UI 未接线 |
| 正式产品入口 | 未改变；统一隔离应用为 dev-only，不进入 ZIP |
| 真实数据 | `FORMAL_USER_DATA_NOT_CONNECTED`；未访问真实账本 |

## 5. 证据

- `p5-modern/billing-formal-isolated/target/surefire-reports/`：
  `UnifiedIsolatedStageTest`、`DatasetBrowserStageTest`、`FormalIsolatedReportAdapterTest`；
- 日志：`evidence/v4-formal-adapter/`（Maven 与 Surefire 摘要）；
- 运行：`powershell -NoProfile -ExecutionPolicy Bypass -File tools/acceptance/Start-UnifiedIsolatedApp.ps1`
