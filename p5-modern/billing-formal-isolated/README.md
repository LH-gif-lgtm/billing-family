# billing-formal-isolated（开发/测试专用）

V4.0 隔离适配模块：把现有正式 `TradeServices` 接到现代报表契约 `ReportReadPort`，
数据只来自**临时/隔离 SQLite 账套**。

## 边界

- 不进入正式应用依赖，不进入便携 ZIP 载荷；
- 不打开默认 `%LOCALAPPDATA%\Billing`；调用方负责传入已认证的 `TradeServices` 与 operatorId；
- 未实现数据集返回 `NOT_SUPPORTED`，绝不回退 SyntheticWorld；
- 每次读取调用正式授权（模块 BROWSE / EXPORT / COST / 仓库可见性）。

## 构建前置

p5-modern 聚合构建需要本地已安装根构件：

```bash
mvn -o -Dmaven.test.skip=true install
mvn -o -f p5-modern/pom.xml -pl billing-formal-isolated -am test
```

## 当前覆盖

19/25：sales-orders、purchase-orders、inventory-balance、inventory-valuation、
inventory-ledger、inventory-flow、inventory-turnover、inventory-anomaly、
inventory-capital、abc、funds-accounts、funds-flows、funds-settlements、
funds-writeoff、funds-unallocated、party-ar、party-ap、party-aging、party-summary。
其余（safety-stock、replenishment、forecast、forecast-error、transfer、inventory-risk）
因正式历史需求/提前期/MOQ/包装/服务水平输入模型缺失而保持 `DEFINITION_ONLY`。

## 开发浏览器

真实 JavaFX 数据集工作台（19 集、筛选/分页/合计/导出预览）：

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File tools/acceptance/Start-IsolatedDatasetBrowser.ps1
```

默认账套位于 `build/formal-isolated-browser`，不会打开 `%LOCALAPPDATA%\Billing`。
`surefire` 中 `DatasetBrowserStageTest` 在真实 Stage 上逐集渲染 19 个数据集。

## 已知限制

- 库存可用/实物取成本池数量；零成本库存暂不出现；
- 资金流水只含统一资金台账事件，期初资金无对应流水行；
- 应收/应付日期取业务单据日期；账龄行级数据集尚未接入；
- 智能库存所需历史需求/提前期/包装/服务水平输入尚不存在，禁止用合成序列冒充正式数据。
