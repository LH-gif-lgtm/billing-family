# V4 25 数据集隔离适配验收矩阵

- 日期：2026-11-16；适配器：`p5-modern/billing-formal-isolated`（dev/test only）
- 说明：`ADAPTER_IMPLEMENTED` 不等于 `ISOLATED_DATABASE_VERIFIED`；`FORMAL_USER_DATA_NOT_CONNECTED`
  对全部 25 条恒为 YES（正式数据未批准、未连接）。
- 图例：✅ 已验证；◐ 已实现待逐集断言；❌ 未实现；— 不适用。

## 1. 汇总

| 指标 | 数量 |
|---|---|
| 契约就绪（CONTRACT_READY） | 25 |
| 隔离适配器已实现（ADAPTER_IMPLEMENTED） | **9** |
| 隔离数据库验证（ISOLATED_DATABASE_VERIFIED） | **9** |
| 权限拒绝验证（AUTHORIZATION_VERIFIED） | **9**（另有 COST/EXPORT 专项拒绝） |
| GUI 验证（现代工作台） | **0**（正式 UI 另有 4 个商贸 Tab，不属 25 集） |
| 导出一致性 | 1 实测（party-summary），其余 8 条代码通用待逐集断言 |
| 正式用户数据已连接 | **0** |

## 2. 逐数据集

| # | 数据集 | 正式来源 | 适配器 | 隔离库验证 | 权限验证 | GUI | 导出 | 备注/缺口 |
|---|---|---|---|---|---|---|---|---|
| 1 | sales-orders | `TradeOrderRepository.searchVisible` | ✅ | ✅ | ✅ 模块 BROWSE | ❌ | ◐ | 订单状态/往来/仓库/金额 |
| 2 | purchase-orders | 同上 | ✅ | ✅ | ✅ | ❌ | ◐ | 同上 |
| 3 | inventory-balance | `TradeFinancialReportService.inventoryValuation` + 成本池 | ✅ | ✅ | ✅ COST+仓库 | ❌ | ◐ | 可用/实物取成本池数量；零成本库存暂不出现 |
| 4 | inventory-flow | `TradeInventoryLedgerService` | ❌ | ❌ | — | ❌ | — | 需按 SKU×仓汇总收发 |
| 5 | inventory-ledger | `TradeInventoryLedgerService.ledger` | ❌ | ❌ | — | ❌ | — | 全局流水需迭代或新查询 |
| 6 | inventory-valuation | 同 #3 | ✅ | ✅ | ✅ COST | ❌ | ◐ | 单位成本=金额/数量（4 位） |
| 7 | inventory-turnover | `TradeGrossProfitService` | ❌ | ❌ | — | ❌ | — | 服务为汇总报表，需行级映射 |
| 8 | inventory-anomaly | 库存/质量数据 | ❌ | ❌ | — | ❌ | — | 需正式阈值与事件来源 |
| 9 | funds-accounts | `TradeFundLedgerRepository` + 账户 | ✅ | ✅ | ✅ FUND | ❌ | ◐ | 余额=账户净额；收支按方向汇总 |
| 10 | funds-flows | `TradeFundLedgerRepository.listEntries` | ✅ | ✅ | ✅ | ❌ | ◐ | 期初资金无统一流水行（当前为空合理） |
| 11 | funds-settlements | 收付款仓库查询 | ❌ | ❌ | — | ❌ | — | 需 payment/disbursement 合并 |
| 12 | funds-writeoff | 核销/分配表 | ❌ | ❌ | — | ❌ | — | 需 allocation 明细 |
| 13 | funds-unallocated | 未分配收付款 | ❌ | ❌ | — | ❌ | — | 有 totals API，无行级明细 |
| 14 | party-ar | `TradeSettlementRepository.listReceivables` | ✅ | ✅ | ✅ RP | ❌ | ◐ | 只读未结；日期取单据日期 |
| 15 | party-ap | `TradePayableRepository.listAll` | ✅ | ✅ | ✅ | ❌ | ◐ | 同上 |
| 16 | party-aging | 正式账龄服务 | ❌ | ❌ | — | ❌ | — | 已有金向量，需行级适配 |
| 17 | party-summary | 收/付汇总 | ✅ | ✅ | ✅ | ❌ | ✅ | 按往来单位聚合未结与单据数 |
| 18 | safety-stock | 正式历史需求输入 | ❌ | ❌ | — | ❌ | — | 正式需求序列/提前期缺失 |
| 19 | replenishment | 同上 | ❌ | ❌ | — | ❌ | — | 禁止用合成需求冒充正式 |
| 20 | forecast | 同上 | ❌ | ❌ | — | ❌ | — | 同上 |
| 21 | forecast-error | 同上 | ❌ | ❌ | — | ❌ | — | 同上 |
| 22 | transfer | 库存+决策 | ❌ | ❌ | — | ❌ | — | 输入模型缺失 |
| 23 | inventory-risk | 库存+决策 | ❌ | ❌ | — | ❌ | — | 同上 |
| 24 | inventory-capital | 成本池 | ❌ | ❌ | — | ❌ | — | 可由 #3 扩展（尚未接入） |
| 25 | abc | 成本池 | ❌ | ❌ | — | ❌ | — | 需 ABC 分级规则 |

## 3. 已验证证据

- `FormalIsolatedReportAdapterTest` 8/8：
  - 9 集 `AVAILABLE`、16 集 `DEFINITION_ONLY`；
  - 订单/库存/资金/往来行值与隔离账套真实写入一致；
  - `party-summary` 经现代 `ReportWorkspace` 聚合：应收 500.00、应付 300.00；
  - COST 撤销、EXPORT 撤销、无模块三类拒绝；
  - 未实现数据集 `NOT_SUPPORTED`，无 SyntheticWorld 回退。
- 构建：`mvn -o -Dmaven.test.skip=true install`（根）→ `mvn -o -f p5-modern/pom.xml test`
  （integration 170 + formal-isolated 8 + inventory 20 + ui-kit 2，0 失败）。

## 4. 下一步（按依赖）

1. 扩展 #4/#5/#11/#12/#13/#16/#24/#25（有现成服务/表，优先）；
2. #7/#8/#18–#23 需新增正式读模型（历史需求、提前期、阈值、ABC 规则），另行设计；
3. 现代 UI 接线：先做 `SessionStore` 桥接与只读 IntegrationShell 模式，再接 9 集；
4. 每集完成导出断言与 GUI 验收后才可标记 `GUI_VERIFIED`/`EXPORT_VERIFIED`；
5. 全部保持 `FORMAL_USER_DATA_NOT_CONNECTED`，直至用户单独批准 C 阶段。
