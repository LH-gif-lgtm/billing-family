# V5.1 现代工作台最终产品审计

- 审计日期：2026-11-17
- 核心结论（V5.1 基线）：**现代工作台（统一壳/25 数据集/智能库存决策中心）真实存在并通过隔离验收，
  但不在最终 ZIP 载荷中；正式应用仍使用经典 Shell + 商贸工作台。**
- **V6.0 更新（2026-11-17）**：用户已批准 C；现代工作台/25 数据集/智能库存已进入正式 JAR 与导航，
  ZIP `468add90…` 冒烟可打开数据集与智能库存页。本文保留为 V5.1 审计基线，最终结论见
  `V6_FINAL_DELIVERY_REPORT.md`。
- 禁止误读：dev-only 验收不能冒充正式产品验收。

## 1. 十个问题逐项回答

| # | 问题 | 结论 | 代码位置/调用链 | 测试 | 最终 ZIP 是否包含 |
|---|---|---|---|---|---|
| 1 | 现代工作台是否真正存在于最终 ZIP | **否** | `BillingApplication` → `/fxml/shell.fxml` → `ShellController`；`NavItem` 无数据集/决策项 | JAR 类清单 0 匹配；`UnifiedProductShellStageTest` 仅 dev | **否** |
| 2 | 是否存在 dev 与正式模块差异 | 是，且是明确边界 | dev：`p5-modern/billing-formal-isolated/UnifiedIsolatedApp` → `UnifiedProductShell`；正式：`BillingApplication` | 两套测试分层 | dev 不打包 |
| 3 | 正式应用入口是否使用统一工作台 | 使用经典统一 Shell，不是现代候选壳 | `BillingApplication` 加载 `shell.fxml`；`ShellController.select/showPage` | `AllButtonsSmokeTest`、`TradeGuiE2ETest` | 是（经典 Shell） |
| 4 | 25 数据集是否进入用户入口 | **否** | 仅 `DatasetBrowser` + `FormalIsolatedReportAdapter`（dev 模块） | `DatasetBrowserStageTest`、适配器 14 项 | **否** |
| 5 | 智能库存是否接入正式服务 | 隔离候选读正式事实；正式载荷未接 | `FormalDecisionInputs` 读正式库存/订单/成本；`DecisionCenterService` | A–H 11 项 + 引擎 48 | **否** |
| 6 | 是否存在 SyntheticWorld 回退 | 正式 `src/main` 无引用；dev 适配器未实现数据集明确拒绝，不回退 | 全库 grep：`src/main` 0 命中；适配器注释/`NOT_SUPPORTED` | `allTwentyFiveDatasetsRunOnFormalAdapterWithoutSyntheticFallback` | 否 |
| 7 | 是否存在只展示不执行业务的按钮 | 未发现正式页面空按钮；全部按钮冒烟 + 21 项真实窗口业务 | `ShellController`/各 Controller → Service | `AllButtonsSmokeTest`、`TradeGuiE2ETest` | 是 |
| 8 | 登录/会话/权限是否统一 | 是：全部走 `AppServices.authenticationService`/`SecuritySession`/`TradeAuthorizationService` | `BillingApplication.start` 登录；`TradeServices.create(database, family)` | `PermissionMatrixAcceptanceTest`、正式授权测试 | 是（经典） |
| 9 | 退出后数据访问是否立即失效 | 服务边界会话校验；dev 适配器已修复无会话读取；正式页面退出/重启 | `TradeAuthorizationService.requireCurrentOperator`；`FormalIsolatedReportAdapter.requireSession` | `PermissionMatrixAcceptanceTest` 3/0；D49-01 | 是（经典）；dev 修复 |
| 10 | 导出/成本是否受授权控制 | 是：模块 BROWSE/EXPORT、COST、仓库范围 | 适配器 `requireExport`/`requireCostScope`；正式报表服务授权 | 适配器 14、权限 3、正式 COST 门禁测试 | 是（经典） |

## 2. 正式载荷事实（可复核）

- `src/main/java/com/billing/ui/shell/NavItem.java` 的 16 个枚举值：
  总览、记一笔、账单、账户、分类、家庭成员（隐藏别名）、家庭中心、财务分析、预算、
  固定账单、智能财务中心、数据导入、个人中心、数据安全、设置、商贸经营；
- 没有“数据集”“智能库存中心”“决策中心”入口；
- `trade_workbench.fxml` 页签：工作台/基础资料/采购/采购审核/采购入库/销售/退货退款/
  库存/往来资金/会计/期初建账；
- 最终 JAR 中现代类匹配数 **0**；根 `pom.xml` 无 p5 模块。

## 3. 现代候选事实（dev-only）

- 入口：`UnifiedIsolatedApp`（`Start-UnifiedIsolatedApp.ps1`，`ISOLATED_INTEGRATION_CANDIDATE`）；
- 壳：`UnifiedProductShell` 导航：首页/商贸/财务分析/数据集（25）/智能库存中心/数据安全/家庭中心；
- 数据：隔离 SQLite（`billing.isolated.home` 显式目录）；正式 Service/Repository；
- 测试：壳 4、统一入口 1、决策中心 2、数据集 1，均真实 Stage；全 reactor 339/0/0/0；
- 与正式载荷相同的服务/权限/成本语义；但**不进入发行 ZIP**。

## 4. 结论与建议

1. 若以“统一现代工作台产品”宣传当前 ZIP，属于**不真实**；
2. 当前 ZIP 是“经典家庭财务 + 商贸工作台”完整候选；
3. 把现代工作台接入正式载荷需要 **C 审批**（差异清单、正式启动路径、回归、重建）；
4. 在 C 批准前，25 数据集/智能库存只能作为隔离验收能力披露，不能作为最终用户功能。
