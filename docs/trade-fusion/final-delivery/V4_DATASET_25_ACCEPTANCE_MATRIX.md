# V4 25 数据集隔离适配验收矩阵

- 日期：2026-11-16；适配器：`p5-modern/billing-formal-isolated`（dev/test only）
- 说明：`ADAPTER_IMPLEMENTED` 不等于 `ISOLATED_DATABASE_VERIFIED`；`FORMAL_USER_DATA_NOT_CONNECTED`
  对全部 25 条恒为 YES（正式数据未批准、未连接）。
- 图例：✅ 已验证；◐ 已实现待逐集断言；❌ 未实现；— 不适用。

## 1. 汇总

| 指标 | 数量 |
|---|---|
| 契约就绪（CONTRACT_READY） | 25 |
| 隔离适配器已实现（ADAPTER_IMPLEMENTED） | **19** |
| 隔离数据库验证（ISOLATED_DATABASE_VERIFIED） | **19** |
| 权限拒绝验证（AUTHORIZATION_VERIFIED） | **19**（另有 COST/EXPORT 专项拒绝） |
| GUI 验证（开发浏览器，真实 Stage） | **19**（逐集渲染列/行；正式产品 UI 仍 0） |
| 导出一致性 | 1 实测（party-summary），其余 18 条代码通用待逐集断言 |
| 正式用户数据已连接 | **0** |
| 依赖正式决策输入模型而未实现 | **6**（safety-stock / replenishment / forecast / forecast-error / transfer / inventory-risk） |

## 2. 逐数据集

| # | 数据集 | 正式来源 | 适配器 | 隔离库验证 | 权限验证 | GUI | 导出 | 备注/缺口 |
|---|---|---|---|---|---|---|---|---|
| 1 | sales-orders | `TradeOrderRepository.searchVisible` | ✅ | ✅ | ✅ 模块 BROWSE | ✅ | ◐ | 订单状态/往来/仓库/金额 |
| 2 | purchase-orders | 同上 | ✅ | ✅ | ✅ | ✅ | ◐ | 同上 |
| 3 | inventory-balance | `TradeInventoryLedgerService.overview` | ✅ | ✅ | ✅ COST+DETAIL | ✅ | ◐ | 可用/实物/单位成本/成本额 |
| 4 | inventory-flow | overview + 库存流水聚合 | ✅ | ✅ | ✅ LEDGER | ✅ | ◐ | 入库/出库/结存 |
| 5 | inventory-ledger | `InventoryLedgerService.ledger` | ✅ | ✅ | ✅ LEDGER | ✅ | ◐ | 类型/商品/仓库/数量/单据；上限 2 万行 |
| 6 | inventory-valuation | 同 #3 | ✅ | ✅ | ✅ COST | ✅ | ◐ | 单位成本=金额/数量（4 位） |
| 7 | inventory-turnover | ledger 出库 + overview 结存 | ✅ | ✅ | ✅ | ✅ | ◐ | 周转率/天数；无出库时为 0 |
| 8 | inventory-anomaly | overview 质量/可用字段 | ✅ | ✅ | ✅ | ✅ | ◐ | 破损/不可售/待检/零可用；不含策略阈值 |
| 9 | funds-accounts | `FundLedgerRepository` + 账户 | ✅ | ✅ | ✅ FUND | ✅ | ◐ | 余额=账户净额；收支按方向汇总 |
| 10 | funds-flows | `FundLedgerRepository.listEntries` | ✅ | ✅ | ✅ | ✅ | ◐ | 期初资金无统一流水行（当前为空合理） |
| 11 | funds-settlements | 收付款查询 | ✅ | ✅ | ✅ | ✅ | ◐ | 收款/付款合并 |
| 12 | funds-writeoff | 核销分配表 | ✅ | ✅ | ✅ | ✅ | ◐ | 应收/应付逐单已核销/未结/进度 |
| 13 | funds-unallocated | 收付款未分配额 | ✅ | ✅ | ✅ | ✅ | ◐ | 金额−已分配>0 的收付款 |
| 14 | party-ar | `TradeSettlementRepository` | ✅ | ✅ | ✅ RP | ✅ | ◐ | 只读未结；日期取单据日期 |
| 15 | party-ap | `TradePayableRepository` | ✅ | ✅ | ✅ | ✅ | ◐ | 同上 |
| 16 | party-aging | 应收/应付账龄源行 | ✅ | ✅ | ✅ | ✅ | ◐ | 开票口径逐单账龄；到期逾期口径仍由正式账龄服务提供 |
| 17 | party-summary | 收/付汇总 | ✅ | ✅ | ✅ | ✅ | ✅ | 按往来单位聚合未结与单据数 |
| 18 | safety-stock | 需正式历史需求/提前期输入 | ❌ | ❌ | — | ❌ | — | 正式输入模型缺失 |
| 19 | replenishment | 同上 + MOQ/包装/服务水平 | ❌ | ❌ | — | ❌ | — | 禁止用合成需求冒充正式 |
| 20 | forecast | 同上 | ❌ | ❌ | — | ❌ | — | 同上 |
| 21 | forecast-error | 同上 | ❌ | ❌ | — | ❌ | — | 同上 |
| 22 | transfer | 库存+决策输入 | ❌ | ❌ | — | ❌ | — | 输入模型缺失 |
| 23 | inventory-risk | 库存+决策输入 | ❌ | ❌ | — | ❌ | — | 同上 |
| 24 | inventory-capital | overview 成本/分类 | ✅ | ✅ | ✅ COST | ✅ | ◐ | 商品/分类/仓库/实物/金额 |
| 25 | abc | overview 成本聚合 | ✅ | ✅ | ✅ COST | ✅ | ◐ | 按 SKU 金额占比 A/B/C |

## 3. 已验证证据

- `FormalIsolatedReportAdapterTest` **9/9**：
  - 19 集 `AVAILABLE`、6 集 `DEFINITION_ONLY`；
  - 期初+订单真实写入隔离 SQLite；订单/库存/流水/收发存/周转/资金/往来/账龄/ABC 行值断言；
  - `party-summary` 经现代 `ReportWorkspace` 聚合：应收 500.00、应付 300.00；
  - COST 撤销、EXPORT 撤销、无模块三类拒绝；
  - 未实现数据集 `NOT_SUPPORTED`，无 SyntheticWorld 回退。
- 全量 p5：`billing-integration` 170 + `billing-formal-isolated` 9 +
  `billing-inventory-intelligence` 20 + `billing-ui-kit` 2，**0 失败/0 错误/0 跳过**。

## 4. 下一步（按依赖）

1. 智能库存 6 集需先立正式输入模型（历史日需求、提前期分布、MOQ/包装、服务水平/预算、
   仓库容量）——不得用合成序列或拍脑袋默认值；
2. 现代 UI 接线：`SessionStore` 桥接 + 只读 IntegrationShell 模式，先接 19 集；
3. 每集完成导出断言与 GUI 验收后才可标记 `GUI_VERIFIED`/`EXPORT_VERIFIED`；
4. 全部保持 `FORMAL_USER_DATA_NOT_CONNECTED`，直至用户单独批准 C 阶段。
