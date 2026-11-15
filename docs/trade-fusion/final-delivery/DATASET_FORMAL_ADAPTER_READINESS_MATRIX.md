# 25 数据集正式适配就绪矩阵（V3.3）

- 日期：2026-11-15；依据：`ReportCatalog.definitions()`（25 条，逐条核对，非合并）
- 阶段定义（V3.3 Q2）：A=隔离适配准备（已允许）｜B=单数据集验收准备（隔离可执行）｜
  C=正式数据接入（**仅用户单独授权后**）
- 全局状态：FORMAL_ACCESS=DISABLED；网关 `FORMAL_UNCONFIGURED` 下 25/25 逐一
  run+export 失败关闭（`ReportGatewayTest` D5，7/0/0/0）；正式应用对桥接类引用=0

## 1. 共同基线（全部 25 条适用，已验证）

| 维度 | 状态 | 证据 |
|---|---|---|
| 注册与目录一致 | VERIFIED | `gatewayPlansExactlyMatchCatalog` |
| 未配置逐项拒绝（run/export） | VERIFIED | D5（25/25 NOT_SUPPORTED） |
| 无会话拒绝 | VERIFIED | `SyntheticSessions.require` + `FormalReadPortsSecurityTest` |
| 撤权即时拒绝 | VERIFIED | SyntheticSessions revoke 用例 |
| COST 边界（成本敏感集） | VERIFIED | `gatewayEnforcesCostAtBoundaryForEveryCostDataset` |
| EXPORT 边界 | VERIFIED | gateway.export 需 EXPORT；正式侧仓库 EXPORT 拒绝路径 D1-C |
| 仓库维度过滤 | VERIFIED（合成） | InventoryReadPort + 仓库 ACL；正式侧聚合前过滤 `exportScoped` |
| 自动回退 SyntheticWorld/真实库 | **不存在** | 正式应用引用数 0；网关无隐式回退路径 |
| 字段/排序/分页契约 | 已定义 | `ReportCatalog` FieldMeta（金额列求和规则、可分组/可排序列） |

## 2. 逐数据集就绪表（25 条，编号稳定）

| # | 数据集 ID | 业务含义 | 正式来源族（现有 plan） | COST 敏感 | 仓维度 | 阶段 | 备注 |
|---|---|---|---|---|---|---|---|
| 1 | sales-orders | 销售订单 | ORDER_READ_PORT | 否 | 是 | A_READY | 契约含单号/往来/仓/状态/金额 |
| 2 | purchase-orders | 采购订单 | ORDER_READ_PORT | 否 | 是 | A_READY | 同上 |
| 3 | inventory-balance | 库存余额 | INVENTORY_READ_PORT | 是 | 是 | A_READY | 含单位成本列（COST 门） |
| 4 | inventory-flow | 收发存汇总 | INVENTORY_READ_PORT | 否 | 是 | A_READY | — |
| 5 | inventory-ledger | 库存流水 | INVENTORY_READ_PORT | 否 | 是 | A_READY | 正式侧导出已实测（D1-C） |
| 6 | inventory-valuation | 库存估值 | COST_LEDGER | 是 | 是 | A_READY | 成本台账来源已标 VERIFIED |
| 7 | inventory-turnover | 库存周转 | POLICY_APPROVED | 是 | 是 | A_READY | D-10=A 正式服务已有金向量 |
| 8 | inventory-anomaly | 库存异常 | INVENTORY_READ_PORT | 否 | 是 | A_READY | — |
| 9 | funds-accounts | 资金账户 | SETTLEMENT_READ_PORT | 是 | 否 | A_READY | 正式资金卡已验 |
| 10 | funds-flows | 资金流水 | SETTLEMENT_READ_PORT | 是 | 否 | A_READY | — |
| 11 | funds-settlements | 收付款 | SETTLEMENT_READ_PORT | 是 | 否 | A_READY | — |
| 12 | funds-writeoff | 核销明细 | SETTLEMENT_READ_PORT | 是 | 否 | A_READY | — |
| 13 | funds-unallocated | 未分配金额 | SETTLEMENT_READ_PORT | 是 | 否 | A_READY | — |
| 14 | party-ar | 客户应收 | SETTLEMENT_READ_PORT | 是 | 否 | A_READY | 正式账龄服务可复用 |
| 15 | party-ap | 供应商应付 | SETTLEMENT_READ_PORT | 是 | 否 | A_READY | 正式应付账龄服务可复用 |
| 16 | party-aging | 账龄分析 | POLICY_APPROVED | 是 | 否 | A_READY | D-11=B 双口径正式实现+金向量 |
| 17 | party-summary | 往来单位汇总 | SETTLEMENT_READ_PORT | 是 | 否 | A_READY | — |
| 18 | safety-stock | 安全库存分析 | INVENTORY_READ_PORT | 否 | 是 | A_READY | — |
| 19 | replenishment | 补货建议 | INVENTORY_READ_PORT | 是 | 是 | A_READY | 金额列 COST 门 |
| 20 | forecast | 需求预测 | INVENTORY_READ_PORT | 否 | 是 | A_READY | 预测模型输入待正式数据 |
| 21 | forecast-error | 预测误差 | INVENTORY_READ_PORT | 否 | 是 | A_READY | — |
| 22 | transfer | 多仓调拨建议 | INVENTORY_READ_PORT | 否 | 是 | A_READY | — |
| 23 | inventory-risk | 库存风险汇总 | INVENTORY_READ_PORT | 否 | 是 | A_READY | — |
| 24 | inventory-capital | 库存资金占用 | COST_LEDGER | 是 | 是 | A_READY | — |
| 25 | abc | ABC 分类 | COST_LEDGER | 是 | 是 | A_READY | — |

阶段说明：全部 25 条 **A_READY**（契约、权限、失败关闭、正反例齐备）；
**B_PENDING**（单数据集正式口径对账记录需在真实数据环境逐集生成，当前仅合成）；
**C_LOCKED**（正式接入等待用户单独授权，任何单集 B 通过不推导其余集）。

## 3. 单数据集验收模板（阶段 B 交付物）

每个数据集在获批接入时逐项产出（不得合并）：

1. 输入契约（查询参数/时间范围/分页上限）与输出契约（列/单位/排序）快照；
2. 身份/模块/仓库/COST/EXPORT 权限矩阵实测（正例+反例）；
3. 正式数据只读查询 → 与合成口径对账（金额差异须为 0 或书面解释）；
4. 失败关闭复测（未配置/撤权/越权三态）；
5. 导出结果与页面一致（BOM/公式中和/行数）；
6. 证据归档 + 账本封印追加。

## 4. 结论

- 25/25 处于 A_READY；无一条处于已接入状态；FORMAL_ACCESS=DISABLED 维持。
- 适配器架构（ReportGateway/FormalReadPorts/IntegrationBridge）失败关闭完备，
  **不存在**自动回退合成或真实数据库的路径。
- 下一步：用户批准 B1 后按 §3 模板逐集执行 B、再逐集申请 C。

## 5. V3.4.1 复核（2026-11-15，HEAD `0839a17`）

- `ReportGatewayTest`：**7/7 通过**，含
  `unconfiguredGatewayDeniesAllTwentyFiveDatasetsIndividually`（D5，25/25 逐项 run/export 拒绝）；
- 正式应用对 ReportGateway/FormalReadPorts/IntegrationBridge 引用数：**0**
  （`grep -rn` `src/main/java` = 0 行）；
- 状态定义复核：A_READY 仅表示契约/权限/失败关闭/正反例齐备，**不代表**已实现适配器或已验证正式口径；
  当前不存在 `ADAPTER_IMPLEMENTED`/`ISOLATED_TEST_VERIFIED`/`FORMAL_PROVIDER_CONNECTED` 的条目；
- 25 条状态维持 A_READY / B_PENDING / C_LOCKED，无任何一条因本轮工具或文档改动而升级；
- 证据：`evidence/v341-business/com.billing.integration.ReportGatewayTest.txt`。
