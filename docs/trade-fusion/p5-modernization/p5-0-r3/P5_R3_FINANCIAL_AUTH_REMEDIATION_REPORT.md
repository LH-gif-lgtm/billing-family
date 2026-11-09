# P5-0-R3 旧财务报表权限整改

## 原始缺口

`TradeFinancialReportService` 五入口 `trialBalance/incomeStatement/balanceSheet/cashFlow/inventoryValuation` → 仅 `TradeAuthorizationService.require(operatorId, RECEIVABLE_PAYABLE, BROWSE)` → 凭证/成本库。`operatorId` 可由调用者指定，未检查当前 Billing 会话。估值原用 `TradeCostRepository.allPools()` 全仓读取。

## 修复后调用链

`TradeServices.create(database,family)` 装配当前 `SecuritySession`、既有 `TradeInventoryAccessService` 和 `TxManager` → 五个原有入口及本轮增加的两种 GUI 成本读取共用 `readAuthorized` → `requireBound` 验证有效会话、当前 identityId 与 ACTIVE 操作员绑定、原有报表 BROWSE → 同一事务中读取 → 返回前复查会话代次、授权代次及报表权限。无 family 的旧装配仍可用于老业务夹具，但其财务报表读入口一律拒绝。

库存估值及两个成本分录入口通过 `visibleWarehouseIds(operatorId,COST)` 校验独立动作和仓范围；无授权仓时明确拒绝查询。Repository 查询参数化操作员和单据 ID，在 SQL 内用 `WHERE EXISTS` 过滤授权仓并排除系统在途仓，过滤先于返回、计算和 LIMIT。EXPORT 和 COST 各自授权。估值接口没有导出、分页总数或趋势功能。

未新增缓存。权限管理通过 `SecuritySession.notifyPermissionsChanged()` 发布授权代次；会话切换、退出及撤销后查询重新检查。工作台成本标签现接入授权估值和最近分录，原始单据对话框接入授权的按单据成本分录。R2 记录的“未发现调用”描述的是整改前状态。本轮未对这两个页面做新的桌面操作验收。

## 修改范围与限制

- `src/main/java/com/billing/trade/service/TradeFinancialReportService.java`
- `src/main/java/com/billing/trade/repository/TradeCostRepository.java`
- `src/main/java/com/billing/app/TradeServices.java`
- `src/main/java/com/billing/ui/trade/TradeWorkbenchController.java`
- `src/main/java/com/billing/ui/trade/TradeActionDialogs.java`

普通凭证报表是现有全商贸账套管理口径，只实施会话绑定及原报表 BROWSE；它们没有仓库维度，不把库存 COST 权限误加到凭证报表。若未来要做按仓利润、库存趋势等报表，需要重新定义事实归属及 SQL 过滤，不能复用全局凭证结果后在 Java 中裁切。
