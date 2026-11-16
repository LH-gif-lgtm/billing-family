# V4.1 现代工作台正式架构整合审计

- 日期：2026-11-16；基线 HEAD `cf570ab`；本轮新增 `FormalWorkspaceView`（dev/验收）
- 结论：**架构适配层已就绪并通过真实 Stage 验收；正式应用启动/导航载荷未修改，等待 B1/C 授权后接入**

## 1. 正式应用如何启动

1. `Launcher.main` 装配 `AppContext`（paths/config/单实例锁/Database/AppServices），调用 `BillingApplication`。
2. `BillingApplication.start`：检查启动状态 → 登录对话框（`MemberLoginDialog`）→ `SecuritySession.switchTo` →
   加载 `/fxml/shell.fxml` → `ShellController` → `Scene` → Stage。
3. `ShellController.select` → `PageLoader.load(NavItem)` 按需加载 FXML 并缓存；`notifyShown` 触发页面刷新。
4. 页面控制器通过 `AppContext.current()` 取 `Database/AppServices/SecuritySession`。

## 2. 现代工作台如何加载

- V4.0 的 `UnifiedIsolatedApp`/`DatasetBrowser` 位于 `p5-modern/billing-formal-isolated`（dev-only），
  自行创建隔离账套/种子并构建 TabPane。
- V4.1 新增 `FormalWorkspaceView`：不再创建数据库/登录/种子，只接收已认证的 `TradeServices + operatorId`，
  组装：
  - `商贸经营`：正式 `/fxml/trade_workbench.fxml`（`TradeWorkbenchController`）
  - `财务分析`：正式 `/fxml/reports.fxml`（`ReportCenterController`）
  - `数据集（25）`：`DatasetBrowser` + `FormalIsolatedReportAdapter`
- 真实 Stage 测试 `UnifiedIsolatedStageTest` 已改用 `FormalWorkspaceView`，并保留“正式下单→数据集刷新”闭环。

## 3. 身份/会话/授权是否共享

| 维度 | 结论 |
|---|---|
| 身份 | 共享：正式 `SecuritySession` 的 `AccessContext.identityId`；适配器 operator 由 `findByIdentityId` 解析 |
| 会话 | 共享：`AppContext.services().securitySession()`；无独立登录态 |
| 授权 | 共享：`TradeAuthorizationService`（模块/操作）、`TradeInventoryAccessService`（COST/仓库/EXPORT） |
| 撤权 | 每次读取重新校验；`readStable` 检查 generation；无权限缓存绕过 |
| 数据访问 | 共享同一 `Database`；视图不直接执行 SQL |

## 4. 是否存在重复/回退

| 问题 | 结论 |
|---|---|
| 重复数据库连接 | 否：仅 `AppContext` 的 Database；`TradeServices` 复用同一 `ConnectionManager` |
| 重复 Service/业务状态机 | 否：现代 UI 只调用正式 Service；数据集浏览器只读；无第二套库存/凭证/核销规则 |
| SyntheticWorld 回退 | 否：`FormalIsolatedReportAdapter` 未实现数据集抛 `NOT_SUPPORTED`；正式路径不引用 `SyntheticWorld` |
| UI 直接改库存/凭证 | 否：无写操作；业务写入仍由正式商贸页执行 |
| 权限捷径 | 否：适配器/页面仍走正式授权；无“现代 UI 更宽松”路径 |

## 5. 正式接入需要修改的文件（待批准，不在本轮执行）

| 文件/位置 | 变更 | 说明 |
|---|---|---|
| 根 `pom.xml` / 新模块 | 将 `FormalIsolatedReportAdapter`、`DatasetBrowser`、`FormalWorkspaceView` 迁入根应用可见范围 | dev 模块依赖根构件，根不能反向依赖；需复制为 `com.billing.ui.workspace` 或抽独立 API 模块 |
| `TradeWorkbenchController` | 增加“数据集”Tab（宿主 `DatasetBrowser`）并复用其 `TradeServices` 与已绑定 operator | 需解析 `operatorId`（`findByIdentityId`）并处理未绑定状态 |
| `NavItem`/`ShellController` | 可选：新增独立“数据集”一级入口；或只作为商贸工作台 Tab | 不改启动/登录流程 |
| `p5-modern` | 保留 dev 模块；正式载荷不依赖它 | 避免反向依赖 |
| 安全/准入 | 默认 OFF 的 feature flag + B1/C 审批记录 | Gate 0 未批准前不得启用 |

## 6. 验收（本轮已执行）

- `FormalWorkspaceView` 在真实 JavaFX Stage 加载 3 个 Tab；正式 FXML 无加载错误；
- 25 数据集浏览器可用；`party-summary` 2 行、合计 500/300；
- `sales-orders` 初始 1 行 → 正式 `TradeOrderService` 创建订单 → 刷新 2 行；
- 无会话/伪造身份/跨仓/COST/EXPORT 拒绝路径由适配器测试覆盖（10/10）。

## 7. 结论与边界

- 架构层面已可审查：正式应用只需在获批后新增一个 Tab/页面并迁入适配层，不需要修改业务 Service；
- 本轮**未修改** `BillingApplication/ShellController/NavItem/正式 FXML`，正式载荷与 ZIP 内容不变；
- 正式接入仍属 C 阶段，等待用户授权；`FORMAL_USER_DATA_ACCESS=DISABLED` 维持。
