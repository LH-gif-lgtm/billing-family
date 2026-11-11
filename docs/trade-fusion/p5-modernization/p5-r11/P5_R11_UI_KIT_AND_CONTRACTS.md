# P5-R11 UI Kit 与业务/权限契约

## UI Kit（`billing-ui-kit`）

仅依赖 JavaFX 21，无业务/数据库/文件依赖。`Tokens` 统一间距、圆角、字号与浅深色颜色；`Theme` 切换主题与逻辑缩放；`Kit` 提供文本、按钮、面板、统计卡、表格、分页器（23 行→3 页）、属性列表、进度、时间线；`Drawer` 提供遮罩/关闭/重开；`States` 提供空/加载/错误/无权限。`KitShowcase` 五段展示，真实 Stage 测试 2 项（主题、分页、抽屉、状态、150% 缩放、1024×640）。截图 `evidence/stage-captures/uikit/`。

## 业务契约（`billing-integration`）

端口：`OrderReadPort`（采购/销售）、`InventoryReadPort`、`SettlementReadPort`、`ReportReadPort`、`InventoryDecisionReadPort`。方法只接收 `BusinessQuery`，**不接受 SessionContext/operatorId**。

查询：`BusinessQuery(search,status,warehouseId,PageRequest)`；`PageResult(rows,total,page,size)`，total 为授权过滤后的总数。错误码：NO_SESSION、MODULE_DENIED、WAREHOUSE_DENIED、COST_DENIED、EXPORT_DENIED、INVALID_ARGUMENT、NOT_FOUND、NOT_SUPPORTED。

DTO：不可变 record；金额 `BigDecimal` 两位小数；`DecisionInput` 复制历史数组；集合 `List.copyOf`。

## 权限契约

10 类合成身份：管理员、采购、销售、A 仓、B 仓、双仓、无成本、无导出、只读、无授权。默认拒绝；切换/撤权递增代次；每次调用重读会话，撤权后立即生效；无 COST 时成本字段不进入 DTO；EXPORT 独立校验；仓库过滤先于分页与聚合。

## 已验证

`ContractPermissionTest` 9 项：无会话拒绝、模块拒绝、单仓隔离与跨仓拒绝、成本不外泄、导出分离、撤权即时生效、端口无身份参数、分页总数正确、DTO 不可变与金额精度。全部通过。
