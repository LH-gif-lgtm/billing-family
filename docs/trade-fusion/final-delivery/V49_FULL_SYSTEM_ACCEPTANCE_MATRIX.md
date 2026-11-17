# V4.9 全系统综合验收矩阵

- 日期：2026-11-17
- 基线：分支 `feature/trade-fusion-p4-r1-closure`，V4.9 起始 HEAD `1f3ffa8`
- 性质：逐项区分 **当前重新验证 / 历史沿用 / 环境无法验证 / 真实缺陷 / 需授权**
- 说明：本矩阵不以历史测试数量冒充当前验收；当前新增/复测结果均来自本轮真实执行。

## 0. 本轮执行摘要

| 项目 | 结果 |
|---|---|
| billing-formal-isolated 全模块 | **55 / 0 / 0 / 0 BUILD SUCCESS**（2026-11-17，`build/v49-formal-isolated.log`） |
| 新增验收测试类 | 6 个：全业务链、并发、权限、故障注入、报表边界、性能稳定性 |
| 真实缺陷 | 2 个已修复：D49-01 报表适配器无会话读取；D49-02 候选关闭竞态 |
| 未验证/阻塞 | 正式载荷 GUI 全套重跑、真实双 Windows 用户、多 DPI、实机打印、长时运行 |

## 1. 验收矩阵

| # | 领域 | 实际入口 | 数据来源 | 验收方法（本轮） | 成功标准 | 证据 | 状态 | 阻塞交付 |
|---|---|---|---|---|---|---|---|---|
| 1 | 家庭财务 | `AppServices` / 正式 FXML | 隔离 SQLite | 历史正式回归 1297+；候选壳加载 dashboard/security/family 页 | 页面可加载、写入持久化 | `UnifiedProductShellStageTest`、历史 V1–V3 证据 | 当前 GUI 复核通过；服务层历史沿用 | 否 |
| 2 | 期初建账 | `TradeOpeningBalanceService` | 隔离 SQLite | 期初→试算→冲销→重建全链路 | 库存/成本/应收/应付/资金精确、试算平衡 | `FormalFullChainAcceptanceTest#openingReversalThenRebuildStaysBalanced` | **当前重新验证 PASS** | 否 |
| 3 | 采购链路 | `TradeOrderService`/`TradeDocumentService`/`TradePayableService`/`TradeVoucherService` | 隔离 SQLite | 采购→入库→应付→付款→核销→凭证→报表 | 金额/库存/成本/应付/资金/凭证逐项独立金向量 | `FormalFullChainAcceptanceTest#purchaseAndSalesChainProduceExactGoldVector` | **当前重新验证 PASS** | 否 |
| 4 | 销售链路 | `TradeDocumentService`/`TradeCostService`/`TradeGrossProfitService` | 隔离 SQLite | 销售→出库→应收→收款→成本→毛利→凭证 | 收入/成本/毛利/应收/库存/凭证精确 | 同上 + 毛利报表断言 | **当前重新验证 PASS** | 否 |
| 5 | 退货/冲销 | `TradeReturnService`/`TradeReversalService` | 隔离 SQLite | 销售退货、采购退货、收款冲销、重复冲销拒绝、重启 | 库存/成本/应收/应付/资金精确回滚，不重复 | `FormalFullChainAcceptanceTest#returnsAndReversalThenRestartKeepExactFacts` | **当前重新验证 PASS** | 否 |
| 6 | 库存 | `TradeStockRepository`/`TradeCostService`/`TradeInventoryLedgerService` | 隔离 SQLite | 数量=流水净额、成本池、多仓、调拨、退货 | 无不一致、不超卖、不重复扣减 | 全链路/并发测试 | **当前重新验证 PASS** | 否 |
| 7 | 资金与往来 | `TradeSettlementRepository`/`TradePayableRepository`/`TradeFundLedgerRepository` | 隔离 SQLite | 收款/付款/核销/冲销/余额 | 明细=汇总，核销不超额 | 全链路/并发测试 | **当前重新验证 PASS** | 否 |
| 8 | 凭证与总账 | `TradeVoucherService`/`TradeFinancialReportService` | 隔离 SQLite | 事件→凭证→试算/利润表/资产负债表 | 借贷平衡、科目余额=独立预期 | 全链路测试（含 86.5k/116.5k 借贷总额断言） | **当前重新验证 PASS** | 否 |
| 9 | 25 数据集 | `FormalIsolatedReportAdapter` | 隔离 SQLite | 25 集定义/读取/导出；6 个原空集业务夹具 | 全定义可读、原空集 VERIFIED | `FormalIsolatedReportAdapterTest` 14、`FormalIsolatedDatasetQualityTest` 7 | 历史 V4.6 沿用 + 本轮回归 PASS | 否（候选内） |
| 10 | 报表边界 | `ReportWorkspace` | 隔离 SQLite | 200/201/500/1005 行、分页、导出、多字段排序 | 无重复无遗漏、导出=行数+1、排序逐行一致 | `ReportBoundaryAcceptanceTest` | **当前重新验证 PASS** | 否 |
| 11 | 智能库存 | `DecisionCenterService`/引擎模块 | 正式事实派生 | A–H 场景 + 采纳草稿 + 计算不自动下单 | 参数临时、数据不足不伪造、建议不自动提交 | `FormalDecisionCenterTest` 11、`DecisionEnginesTest` 37 | 历史 V4.7 + 本轮新增 1 项 PASS | 否（参数仍待 Q9） |
| 12 | 现代工作台 | `UnifiedProductShell` | 隔离 SQLite | 7 页导航、跨模块一致、重启、撤权、全流程导出/决策/安全页 | 页面可加载、数据同源、重启持久 | `UnifiedProductShellStageTest` 4、`UnifiedIsolatedStageTest` 1、`DecisionCenterStageTest` 2 | **当前重新验证 PASS** | 否 |
| 13 | 登录与权限 | `AuthenticationService`/`SecuritySession`/`TradeAuthorizationService` | 隔离 SQLite | 无会话/无模块/无 COST/无 EXPORT/撤权/跨仓/聚合前过滤 | 全部拒绝或仅可见范围；撤权即时 | `PermissionMatrixAcceptanceTest` 3 | **当前重新验证 PASS**（含修复 D49-01） | 否 |
| 14 | 备份恢复 | `BackupService`/`RestoreService` | 隔离 SQLite | 正常备份、损坏备份拒绝、错误确认拒绝、有效恢复、重启 | 拒绝时原库不变；恢复回快照；重启可读 | `FaultInjectionRecoveryTest#backupCorruptionAndRestoreGuardsProtectLedger` | **当前重新验证 PASS** | 否 |
| 15 | 故障恢复 | `Database`/`ConnectionManager` | 隔离 SQLite | 损坏库、无效根路径、busy/locked、恢复中断/拒绝 | 失败关闭、不覆盖、不写半条、释放后恢复 | `FaultInjectionRecoveryTest` 4 | **当前重新验证 PASS** | 否 |
| 16 | Windows 隔离 | `AppPaths`/`WindowsSecurity`/ACL | 真实 Windows 11 | 中文/空格路径、双部署、ACL、独立数据/备份/导出 | 部署互不共享；真实账本未触碰 | `PORTABLE_DEPLOYMENT_VERIFIED`、`PORTABLE_UNICODE_PATH_VERIFIED` | **当前重新验证 PASS（单用户）**；真实双用户 BLOCKED | 环境（第二用户） |
| 17 | ZIP 候选 | `Build-RcCandidate`/`Build-RcPortable` | 正式 `src/main` | 重建、两次构建哈希、来源核对、干净部署 | 同源码同哈希、候选可启动 | ZIP `e32d7e87…`（V5.1 指南修正后）两次逐字节一致；`RC_PROVENANCE_VERIFIED`（233/0）；双部署 PASS | **当前重新验证 PASS** | 否 |
| 18 | 安全门禁 | BillingSecurityGate/R7/Semgrep/CVE/许可证 | 仓库 | 提交门禁、控制套件、证据封印 | 门禁有效、证据可验证 | 提交输出 + `EVIDENCE_LEDGER` | 待本轮提交时执行 | 是（若失败） |
| 19 | 性能/稳定性 | 隔离账本 | 隔离 SQLite | 打开/登录/查询/导出/决策/备份/100 轮 | 记录实测值；短时无泄漏 | `PerformanceStabilityAcceptanceTest` | **当前实测 PASS（短时）**；长时 NOT_VERIFIED | 否 |

## 2. 真实缺陷登记（本轮）

| 编号 | 级别 | 描述 | 证据/复现 | 修复 | 状态 |
|---|---|---|---|---|---|
| D49-01 | P1（越权） | `FormalIsolatedReportAdapter` 仅校验操作员权限，未校验当前登录会话；退出登录后仍可凭 operatorId 读取订单数据集 | `PermissionMatrixAcceptanceTest#sessionAndModulePermissionMatrix` 首次执行失败（未抛拒绝） | 新增带 `SecuritySession` 构造器与 `requireSession()`；候选/测试改用会话绑定构造器 | **已修复并复测 PASS** |
| D49-02 | P2（退出竞态） | 候选关闭数据库时，正式后台智能分析任务仍可能查询，导致 JavaFX 线程抛出“数据库连接已关闭” | `UnifiedProductShellStageTest` 全类首轮运行出现 FX 线程异常 | `UnifiedIsolatedApp.stop()` 先排空后台队列，再在 FX 线程关闭数据库 | **已修复**；连续两轮全类测试 0 次异常 |

## 3. 历史沿用与边界（不得混写）

- **历史沿用（代码未变化）**：正式模块 1297+ 服务层回归、V3 正式 GUI 20 项、V4.6 25 数据集质量收口、V4.7 智能库存引擎 48 项。本轮未重跑正式模块全套（`src/main` 自 V4.5 后无变更；受保护 `TradeGuiE2ETest` 保持本地修改未提交）。
- **环境无法验证**：真实第二 Windows 用户（`MULTI_USER_REAL_OS = BLOCKED`）、多 DPI/多显示器（`NOT_VERIFIED`）、实机打印（`NOT_VERIFIED`）。
- **需授权**：25 数据集/智能库存进入正式载荷（C 审批）、正式家庭账本访问（D 授权）、最终发行（E 批准）。
- **不得声称**：ISOLATED_E2E_PASS ≠ PRODUCTION_USER_DATA_VERIFIED；ENGINEERING_COMPLETE ≠ FINAL_RELEASE_APPROVED。
