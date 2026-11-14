# 统一报表架构审计 V2.0（阶段一）

- 日期：2026-11-14；HEAD：`8e97c1a`（以 `git log` 实际为准）
- 基线重验（本轮真实执行，非复制历史）：正式 `mvn -o test` **1314 / 0 fail / 0 err / 22 skip，BUILD SUCCESS**；集成 `billing-integration` **149 / 0 / 0**。日志 `build/v2-baseline-regression.log`。

## 1. 现有页面/服务/数据集映射表

| 区域 | 实现 | 统一入口状态 | 数据来源 | 权限 |
|---|---|---|---|---|
| 家庭财务报表（总览/分类/成员/结构/账户/预算/年度 7 Tab） | `ReportCenterController`（1429 行）+ `ReportCenterViewModel` + `reports.fxml` | ✅ 已是统一入口（NavItem.REPORT → `/fxml/reports.fxml`） | `ReportQueryService`（正式家庭账本） | 家庭身份 + `AnalysisRevision` 撤权/变更轮询刷新 |
| 期间导航/比较/TOP-N/自定义范围 | 同上（上一期/下一期/本期/自定义/较上期/较去年同期） | ✅ | — | — |
| 导出 CSV/XLSX | `ReportExportService` + 导出前后身份/代际/revision 双重校验，失效即作废删除 | ✅ | — | 家庭体系 |
| 打印预览 | `ReportPrintService` + `ReportPrintPaginator`（分 Tab 枚举） | ✅（家庭 Tab） | — | 身份校验 |
| 缓存/取消/外部变更轮询 | `loadedTabs` + `Task` 取消 + 2s `externalChangePoller` | ✅ | — | — |
| 商贸经营工作台 | `TradeWorkbenchController`（NavItem.TRADE，17 Tab：基础资料/采购/销售/库存/往来资金/会计/期初建账） | ⚠️ 独立页面，不在报表中心 | `TradeServices` 正式 | TradeModule×TradeOperation + 仓库 ACL |
| D-11=B 应收账龄 | `TradeReceivableAgingService` + 会计页账龄卡 + 字节可比 CSV | ⚠️ 仅会计页卡片 | 正式服务 | RECEIVABLE_PAYABLE BROWSE |
| D-08/09/10 毛利与周转 | `TradeGrossProfitService` + 会计页毛利卡 | ⚠️ 仅会计页卡片 | 正式服务 | ⚠️ 仅 BROWSE —— 见 GAP-1 |
| 凭证查询 | workbench 会计页（已过账 50 张）+ `TradeVoucherService`/`TradeLedgerService` | ⚠️ | 正式 | RECEIVABLE_PAYABLE |
| 应付账龄 | ❌ 无任何实现（D-11 只做了应收） | ❌ | — | — |
| 25 数据集专业报表工作台 | p5-modern `IntegrationShell`/`ShowcaseApp` + `SyntheticReportEngine` | ❌ 不在正式 shell（模块边界，Gate 0） | 合成隔离（显式模式） | SyntheticSessions（REPORTS/COST/EXPORT/仓库） |
| `ReportGateway`（25 plan） | 失败关闭（FORMAL_UNCONFIGURED 默认拒绝） | ❌ 展示层隔离 | `SyntheticAdapters` | 网关边界 COST 门 |
| `FormalReadPorts`/`IntegrationBridge` | 五端口失败关闭骨架 | ❌ | — | — |

## 2. 完成清单（不重复开发）

家庭报表 7 Tab、期间/比较/TOP-N、CSV/XLSX 导出、打印、缓存/撤权刷新、
商贸工作台、D-11=B 应收账龄、D-08/09/10 毛利周转（服务+卡）、期初全链路、
25 数据集合成工作台与 Gateway 契约、正式读端口失败关闭骨架。

## 3. 重复实现识别

1. `ReportsController`（P-18，389 行）无任何 FXML 引用，已被 `ReportCenterController`
   取代——遗留类，保留不删（不动历史），仅登记。
2. 账龄/毛利将同时出现在会计页卡与报表中心新贸易 Tab：共享同一正式服务
   （单源），卡片保留于工作台上下文——服务单源，非有害重复。

## 4. 仍使用独立查询的报表

- `TradeWorkbenchController` 各视图直接查 Repository（工作台模式，保留）。
- 家庭报表中心经 `ReportQueryService`（单一入口，保留）。
- **新增的报表中心贸易 Tab 必须经正式 Trade 服务取数，不得再散布 SQL。**

## 5. Gateway 数据集接入状态

25 个数据集全部 `FORMAL_ADAPTER_REQUIRED`/`COST_SOURCE_VERIFIED_POLICY_PENDING`/
`POLICY_PENDING`，未接统一 Gateway 的正式适配（Gate 0）。其中
`inventory-turnover`、`party-aging` 仍标 `POLICY_PENDING` —— **状态过时**：
D-10/D-11 政策已获批准并有正式实现（GAP-3）。

## 6. 合成数据 vs 正式数据

- 合成隔离：25 数据集工作台、`IntegrationShell`、`OpeningBalancePlan` 预演。
- 正式数据：家庭报表中心、商贸工作台、D-08～D-11 正式服务。
- 两者无交叉；Gateway 正式适配保持失败关闭。

## 7. Gate 0 不可接入清单

ReportGateway 正式适配、IntegrationBridge 正式数据源、真实敏感
Service/Repository 直接接线——全部维持失败关闭，本轮不触碰。

## 8. 差距与本轮工作项

| # | 差距 | 性质 | 本轮动作 |
|---|---|---|---|
| GAP-1 | `TradeGrossProfitService` 仅 BROWSE——销售成本/毛利是成本敏感数据，与现代 `grossProfit(..., hasCostPermission)` 语义不对齐，无 COST 时经汇总/导出泄漏成本 | **安全差距** | 正式服务加 COST 门禁（InventoryAction.COST + 可见仓非空），拒绝时抛 TradeAccessDeniedException；UI/测试同步 |
| GAP-2 | 报表中心无商贸 Tab；毛利/周转/账龄/凭证散在会计页卡 | 统一体验 | 报表中心新增「商贸经营」Tab 组（商贸总览/毛利与周转/往来账龄与凭证），复用中心期间导航/缓存/导出/打印框架与既有正式服务 |
| GAP-3 | ReportGateway 两个数据集状态过时（POLICY_PENDING） | 诚实性 | 更新为 POLICY_APPROVED_FORMAL_ADAPTER_REQUIRED（仍不接正式数据） |
| GAP-4 | 应付账龄无实现 | 功能 | 正式 `TradePayableAgingService`（对称 D-11=B 逾期口径）+ 与已批政策金向量对账 |
| GAP-5 | 销售/采购/库存/资金统计未进统一入口 | 统一体验 | 商贸总览 Tab 汇总 + 各表独立查询列，经 `trade.workbenchReadService()` |

## 9. 本轮不做什么

- 不把 25 数据集接正式数据（Gate 0）。
- 不把合成数据标记为正式数据。
- 不改家庭报表既有 Tab 与导出/打印行为。
- 不动 Schema V17。
