# P5-R10 权限矩阵

| 能力 | 管理员 | 业务 | A 仓 | B 仓 | 只读 | 无成本 |
|---|---|---|---|---|---|---|
| 进入智能库存决策 | ✅ | ✅ | ✅（仅本仓） | ✅（仅本仓） | ✅ | ✅ |
| 风险查看 | ✅ 全部 | ✅ 全部 | ✅ 本仓 | ✅ 本仓 | ✅ | ✅（金额类风险隐藏） |
| 安全库存查看 | ✅ | ✅ | ✅ 本仓 | ✅ 本仓 | ✅ | ✅ |
| 补货建议数量 | ✅ | ✅ | ✅ 本仓 | ✅ 本仓 | ✅ | ✅ |
| 补货预计金额 | ✅ | ✅ | ❌ 无 COST | ❌ | ✅ | ❌ |
| 生成演示采购计划 | ✅ | ✅ | ✅ | ✅ | ❌ 禁用 | ✅ |
| 预测与回测 | ✅ | ✅ | ✅ 本仓 | ✅ 本仓 | ✅ | ✅ |
| 调拨建议 | ✅ 双仓 | ✅ 双仓 | ❌ 单仓无建议 | ❌ | ✅ 只读 | ✅ |
| 记录模拟调拨 | ✅ | ✅ | — | — | ❌ 禁用 | ✅ |
| 资金分析/ABC | ✅ | ✅ | ❌ 无 COST | ❌ | ✅ | ❌ 明确拒绝 |
| 决策报表数据集 | ✅ 8 个 | ✅ 8 个 | ✅ 非成本集 | ✅ 非成本集 | ✅ | ✅ 非成本集 |
| 报表导出预览 | ✅ | ✅ | ✅ | ✅ | ❌ 禁用 | ✅ |

## 实现位置

- 仓库可见性：`SyntheticBusinessRepository.stock/orders/ledger` 按 `SyntheticPermissionProvider.canSee` 过滤。
- 中心可读：`canRead` 对仓库角色开放 HOME/INTELLIGENCE/DECISIONS/REPORTS/INVENTORY/PURCHASE/SALES/RETURNS。
- 成本：`costsVisible()` 控制 `Stock.unitCost` 是否进入决策输入；资金引擎与数据集显式抛 `SecurityException`。
- 只读：`writable(DECISIONS)` 禁用模拟/处理按钮；报表保存同样受 `writable(REPORTS)` 限制。

## 负向测试

`DecisionEngineTest.permissionBoundariesAndCapitalDenial`：NO_COST 资金与数据集拒绝；A 仓输入仅 A 仓、调拨为空；READ_ONLY 无导出。Stage 测试验证按钮禁用与“权限拒绝”徽章、A 仓多仓页无建议、报表目录隐藏成本数据集。

## 声明

隐藏列不代替数据层权限：越权数据在引擎层拒绝，而不是仅从 UI 移除。原型权限是演示模型，不等同正式 `TradeAuthorizationService`。
