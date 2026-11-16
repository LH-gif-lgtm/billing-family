# V4 现代工作台与正式业务服务集成矩阵

- 日期：2026-11-16；基线：HEAD `ee69923` + 本模块新增
- 结论先行：正式主应用（商贸经营/财务分析）**已经**使用正式 Service + 隔离 SQLite（历史 GUI E2E 证明）；
  p5-modern 演示工作台仍为 SyntheticWorld；本轮新增 **`billing-formal-isolated`** 开发模块，
  在隔离 SQLite 上实现 **25/25** 数据集的正式适配器与权限验证（其中 6 个决策集使用固定保守参数并标注数据不足）。正式应用对桥接类引用仍为 **0**，
  正式数据（C）仍未接入。

## 1. 两个运行入口的事实

| 入口 | 数据源 | 状态 |
|---|---|---|
| 正式 JavaFX `Launcher` → 商贸经营 `TradeWorkbenchController` | 正式 `TradeServices` + `%LOCALAPPDATA%\Billing`（测试用 TempDb 隔离） | 已接线；V1–V3 GUI E2E 通过 |
| 正式 JavaFX → 财务分析 `ReportCenterController` | 正式服务（账龄/毛利/凭证）+ 家庭报表 | 已接线；统一报表 4 Tab |
| p5-modern `ShowcaseView` / `IntegrationShell` | `SyntheticWorld`/`SyntheticAdapters` | 演示/契约；未接正式服务 |
| **新增 `billing-formal-isolated`** | 正式 `TradeServices` + 临时 SQLite 账套 | **9 数据集隔离适配已实现并测试** |

## 2. 数据源三分

| 类 | 定义 | 本轮使用 |
|---|---|---|
| A | `SyntheticWorld` 合成演示 | 保留给演示/单测；正式隔离适配器**不回退**到 A |
| B | 正式 Service + 隔离 SQLite 测试账套 | **允许并已使用**；仅 `@TempDir`，不开默认数据目录 |
| C | 用户真实家庭账本 | **完全禁止**；本轮未触碰 |

## 3. 功能接线矩阵

| 功能 | 正式 Service | 正式 UI | 现代 UI | 隔离适配器 | 当前状态 | 缺失环节 |
|---|---|---|---|---|---|---|
| 期初建账/冲销 | `TradeOpeningBalanceService` | 商贸工作台期初 Tab | 无 | 测试夹具使用 | 正式 UI 已验；适配器间接使用 | 现代 UI 入口 |
| 采购/销售订单 | `TradeOrderService`/`TradeOrderRepository` | 订单中心 | SyntheticWorld | `sales-orders`/`purchase-orders` | **ISOLATED_ADAPTER_VERIFIED** | 现代 UI 接线 |
| 库存余额/估值 | `TradeFinancialReportService.inventoryValuation` | 库存/成本卡 | SyntheticWorld | `inventory-balance`/`inventory-valuation` | **ISOLATED_ADAPTER_VERIFIED**（COST 门禁） | 现代 UI 接线 |
| 收发存/流水 | `TradeInventoryLedgerService` | 库存台账 | SyntheticWorld | `inventory-ledger`/`inventory-flow`/`inventory-turnover`/`inventory-anomaly` | **ISOLATED_ADAPTER_VERIFIED** | 现代 UI 接线 |
| 资金账户/流水 | `TradeFundLedgerRepository`/`MasterData` | 资金卡 | SyntheticWorld | `funds-accounts`/`funds-flows`/`funds-settlements`/`funds-writeoff`/`funds-unallocated` | **ISOLATED_ADAPTER_VERIFIED** | 现代 UI 接线 |
| 应收/应付/汇总 | `TradeSettlementRepository`/`TradePayableRepository` | 往来卡 | SyntheticWorld | `party-ar`/`party-ap`/`party-summary`/`party-aging` | **ISOLATED_ADAPTER_VERIFIED** | 账龄行、核销明细 |
| 账龄/毛利/周转 | `TradeReceivableAgingService`/`TradePayableAgingService`/`TradeGrossProfitService` | 报表中心 | 金向量 | 未实现 | 正式 UI + 金向量已验；适配器待 | 行级数据集映射 |
| 凭证/穿透 | `TradeVoucherTraceService`/`TradeWorkbenchReadService` | 凭证卡 | SyntheticWorld | 未实现 | 正式 UI 已验 | 适配器 + 成本遮蔽 |
| 25 数据集 | `ReportCatalog` + 适配器 | 无 25 集 UI | SyntheticWorld 25/25 | **25/25** | 见 `V4_DATASET_25_ACCEPTANCE_MATRIX.md` | 正式采购提前期/MOQ/服务水平配置 + 正式产品 UI |
| 智能库存 | `InventoryIntelligence` | 无 | SyntheticWorld 输入 | 正式历史/在途/供应商 + 固定保守参数 | 6 集 ADAPTER_IMPLEMENTED；**非生产决策** | 提前期/MOQ/包装/服务水平配置与政策 |
| 备份恢复 | `BackupService`/`RestoreService` | 数据安全页 | Synthetic 演示 | 不适用 | 正式 UI E2E 已验 | — |
| 权限/撤权 | `TradeAuthorizationService`/`TradeInventoryAccessService`/`SecuritySession` | 全页面 | 适配器每调用校验 | 9 集已验拒绝路径 | **AUTHORIZATION_VERIFIED（9 集）** | 统一 `Contracts.SessionStore` 桥接 |

## 4. 新增隔离模块

- 路径：`p5-modern/billing-formal-isolated`（**dev/test only，不进入便携发行物**）
- 关键类：`com.billing.formal.isolated.FormalIsolatedReportAdapter`
  - 构造：`TradeServices` + `operatorId`（必须已认证、绑定隔离账套）
  - `definitions()`：25 条目录，25 条 `AVAILABLE`（6 条决策集标注固定保守参数/数据不足）
  - `run/export`：未实现数据集抛 `NOT_SUPPORTED`，**无 SyntheticWorld 回退**
  - 每次读取调用正式授权：模块 BROWSE / 导出 EXPORT / 库存 COST+仓库可见性
  - 异常翻译：`TradeAccessDeniedException` → `Contracts.AccessDeniedException`
- 测试：`FormalIsolatedReportAdapterTest` **10/10** + `DatasetBrowserStageTest` **1/1**（真实 Stage 逐集渲染 25 个数据集）+ `UnifiedIsolatedStageTest` **1/1**；全量 p5 0 失败

## 5. 构建前置

该模块依赖已安装的根构件：

```bash
mvn -o -Dmaven.test.skip=true install          # 根 billing:2.1.0
mvn -o -f p5-modern/pom.xml -pl billing-formal-isolated -am test
```

不得把该模块加入正式应用依赖或发行载荷；正式应用对 `com.billing.integration.*` 引用仍为 0。

## 6. 状态模型（本模块）

| 数据集 | CONTRACT_READY | ADAPTER_IMPLEMENTED | ISOLATED_DATABASE_VERIFIED | AUTHORIZATION_VERIFIED | GUI_VERIFIED | EXPORT_VERIFIED | FORMAL_USER_DATA_NOT_CONNECTED |
|---|---|---|---|---|---|---|---|
| sales-orders / purchase-orders | ✅ | ✅ | ✅ | ✅（模块拒绝） | ❌ | 代码已实现，待逐集断言 | ✅ |
| inventory-balance / valuation | ✅ | ✅ | ✅ | ✅（COST/仓库） | ❌ | 同上 | ✅ |
| funds-accounts / funds-flows | ✅ | ✅ | ✅ | ✅（FUND） | ❌ | 同上 | ✅ |
| party-ar / party-ap / party-summary | ✅ | ✅ | ✅ | ✅（RP） | ❌ | ✅（party-summary 实测 + 拒绝） | ✅ |
| 其余 16 集 | ✅ | ❌ | ❌ | — | ❌ | — | ✅ |

## 7. 依赖与风险

- `p5-modern` 构建新增对根 `billing:2.1.0` 的依赖（仅此开发模块）；根应用构建与发行不受影响；
- 现代 UI（ShowcaseView）仍未接线：需要 `SessionStore` 桥接、写操作禁用、身份选择替换；
- 智能库存正式输入模型缺失，禁止用 SyntheticWorld 需求序列冒充正式数据；
- Gate 0 边界：正式应用引用 0、无真实账本访问；B1 未批准前不得把该模块接入生产 UI。
