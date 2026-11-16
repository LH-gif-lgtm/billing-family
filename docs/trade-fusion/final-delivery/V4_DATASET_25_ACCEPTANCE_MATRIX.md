# V4 25 数据集隔离适配验收矩阵

- 日期：2026-11-16；适配器：`p5-modern/billing-formal-isolated`（dev/test only）
- 说明：`ADAPTER_IMPLEMENTED` 不等于已接正式用户数据；`FORMAL_USER_DATA_NOT_CONNECTED`
  对全部 25 条恒为 YES。
- 图例：✅ 已验证；◐ 已实现待逐集断言；❌ 未实现；— 不适用。

## 1. 汇总

| 指标 | 数量 |
|---|---|
| 契约就绪（CONTRACT_READY） | 25 |
| 隔离适配器已实现（ADAPTER_IMPLEMENTED） | **25** |
| 隔离数据库验证（ISOLATED_DATABASE_VERIFIED） | **25** |
| 权限拒绝验证（AUTHORIZATION_VERIFIED） | **25**（模块/COST/EXPORT 专项） |
| GUI 验证（开发浏览器，真实 Stage 逐集） | **25** |
| 导出一致性 | 1 实测（party-summary），其余 24 条代码通用待逐集断言 |
| 正式用户数据已连接 | **0** |
| 决策数据集使用固定保守参数（非正式政策） | **6**（safety-stock / replenishment / forecast / forecast-error / transfer / inventory-risk） |

## 2. 逐数据集

| # | 数据集 | 正式来源 | 适配器 | 隔离库验证 | 权限验证 | GUI | 导出 | 备注/缺口 |
|---|---|---|---|---|---|---|---|---|
| 1 | sales-orders | `TradeOrderRepository.searchVisible` | ✅ | ✅ | ✅ | ✅ | ◐ | 订单状态/往来/仓库/金额 |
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
| 16 | party-aging | 应收/应付账龄源行 | ✅ | ✅ | ✅ | ✅ | ◐ | 开票口径逐单账龄；到期逾期口径由正式账龄服务另行提供 |
| 17 | party-summary | 收/付汇总 | ✅ | ✅ | ✅ | ✅ | ✅ | 按往来单位聚合未结与单据数 |
| 18 | safety-stock | overview + 90 天出库历史 | ✅ | ✅ | ✅ | ✅ | ◐ | 历史/提前期不足时共享算法回退固定安全库存 20，模型列标注“样本不足” |
| 19 | replenishment | 同上 + 采购在途 | ✅ | ✅ | ✅ COST | ✅ | ◐ | 提前期 7 天/MOQ 1/包装 1/服务水平 0.95 为**固定保守参数**，政策未确认 |
| 20 | forecast | 90 天出库历史 | ✅ | ✅ | ✅ | ✅ | ◐ | 无有效需求时模型列标注“无有效需求历史”，预测 0 |
| 21 | forecast-error | 同上 | ✅ | ✅ | ✅ | ✅ | ◐ | 仅输出回测有效的模型；历史不足可能 0 行 |
| 22 | transfer | 多仓库存+需求 | ✅ | ✅ | ✅ | ✅ | ◐ | 单仓为 0 行；调拨成本固定 1.50 |
| 23 | inventory-risk | 库存/成本/质量 | ✅ | ✅ | ✅ | ✅ | ◐ | 成本可见时包含资金类风险 |
| 24 | inventory-capital | overview 成本/分类 | ✅ | ✅ | ✅ COST | ✅ | ◐ | 商品/分类/仓库/实物/金额 |
| 25 | abc | overview 成本聚合 | ✅ | ✅ | ✅ COST | ✅ | ◐ | 按 SKU 金额占比 A/B/C |

## 3. 已验证证据

- `FormalIsolatedReportAdapterTest` **10/10**：25 集逐一执行且列契约一致；订单/库存/流水/收发存/
  周转/资金/往来/账龄/ABC 行值；决策数据集样本不足标记与固定安全库存回退；
  COST/EXPORT/模块拒绝；无 SyntheticWorld 回退。
- `DatasetBrowserStageTest` **1/1**：真实 Stage 逐集渲染 **25** 数据集；
  `party-summary` 合计、`inventory-ledger` 1 行、导出预览。
- `UnifiedIsolatedStageTest` **1/1**：商贸 FXML + 财务分析 + 25 数据集同 Stage；正式订单写入后刷新可见。
- 全量 p5：见 `evidence/v4-formal-adapter/`（0 失败/0 错误/0 跳过）。

## 4. 正式输入诚实分层

- **完全来自正式数据**：19 集（订单/库存/资金/往来/成本）；
- **正式事实 + 固定保守参数**：6 集决策数据（历史需求/在途/供应商来自正式服务；
  提前期/MOQ/包装/服务水平未配置，使用 7 天/1/1/0.95 并在输出标注数据不足）；
- **禁止**：把上述 6 集当作生产补货/预测决策依据；正式使用需先建立采购提前期、
  MOQ/包装与服务水平配置（不改 Schema V17，可通过新读模型/设置实现并需政策确认）；
- 全部 25 集 `FORMAL_USER_DATA_NOT_CONNECTED`；无真实账本访问。
