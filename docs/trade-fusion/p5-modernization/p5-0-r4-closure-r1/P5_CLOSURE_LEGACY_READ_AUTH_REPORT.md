# 旧业务读取授权整改

基线 `0d7ddf7`，仅使用合成 SQLite。修改前复现：A 仓操作员的首页采购数包含 B 仓订单（预期 1，实际 2）；当前会话可用另一个操作员 ID 查询收款计数；单仓成员可用调拨 ID 读取跨仓库存流水。三个负例均在修改前实际失败。

| 入口 | 整改后调用链及权限 | 数据范围 |
|---|---|---|
| 首页、采购/销售、待审核、履约列表 | Workbench → OrderService → TradeReadAccess → 当前会话/ACTIVE 绑定操作员 → PURCHASE 或 SALES/BROWSE、库存 DETAIL → OrderRepository | 仓条件在 SQL 中先于 LIMIT、OFFSET 和 COUNT；首页保持最近 200 张口径 |
| 订单详情、明细、历史、履约记录 | ActionDialogs → OrderService → 同一授权订单 → 子记录 Repository / 审计 | 不可见与不存在同样拒绝 |
| 采购入库/销售出库的退货来源、采购/销售退货 | Workbench/ActionDialogs → ReturnService → 采购/销售模块与当前仓授权 → DocumentRepository | SQL 按来源与退货仓范围过滤后再分页/计数；详情再校验来源仓；表单只显示可见已退数量，写入仍按真实剩余量校验 |
| 调拨、盘点、报损、领/退料详情 | Workbench/ActionDialogs → InventoryOperationService → 会话、DETAIL、涉及仓；流水附加 LEDGER，成本附加 COST → Document/InventoryOperationRepository | 调拨两端均需授权；没有成本权限仍可看有权查看的数量，UI 不把隐藏成本显示成零 |
| 资金账户、净额、流水 | Workbench → WorkbenchReadService → FUND/BROWSE → MasterData/FundLedgerRepository | 现有资金账套口径，无仓字段，不套用仓 ACL |
| 收/付款、应收/应付、预收/预付、退款与分配 | Workbench/ActionDialogs → Settlement/Payable/RefundService → 当前会话与 RECEIVABLE_PAYABLE/BROWSE → 对应 Repository | 原账套及往来主体查询；跳转显示源订单/单号另查采购、销售及仓范围，不因能看款项而打开来源单据 |
| 已过账凭证、凭证明细 | Workbench → WorkbenchReadService → REPORT_FINANCE/BROWSE → VoucherRepository | 当前会计账套；明细服务限已过账；现有桌面无凭证明细/来源下钻 |
| 总账与试算、独立全账套对账 | LedgerService → REPORT_FINANCE/BROWSE；独立对账还要求 FUND、RECEIVABLE_PAYABLE 和全业务仓 COST → Voucher/Subledger/Cost | 内部结账仍走原有事务与业务规则 |
| R3 财务报表及成本 | FinancialReportService → 既有当前会话及 RECEIVABLE_PAYABLE；成本按 COST 和仓权限 → Voucher/CostRepository | 保留 R3 报表口径及现有权限，不把完整报表功能提前接到 P5 |

`TradeReadAccess` 在查询前、事务中及返回前核对会话与授权。库存/订单/退货查询不缓存权限，仓 ACL 来源于 SQLite；测试覆盖同会话撤权后的下一次读取。来源编号在无权时不展示。已核对改动未更改 Schema、成本算法、记账、支付、退货过账或冲正计算。

旧业务测试仍核对原有数据库事实；以前无登录的夹具不再调用面向用户的受保护读 API。对账断言继续调用 Service，改用独立真实登录夹具。新增专项负责验证受保护 API 的正反例；不把夹具查询当作权限证据。

边界：本轮不是对整个商贸系统所有主数据、写入口或账套主体 ACL 的重新认证。资金/会计复用既有账套模块授权，不新增主体授权表。数据库级 Repository 仍承担内部写事务、诊断和测试读取，不构成 UI 权限入口。完整跨文件静态证明见扫描报告。


## R2 追加：新仓默认拒绝

新增 `InventoryLedgerTest.newlyCreatedWarehouseStaysHiddenUntilExplicitGrant`：

1. 在旧操作员已有 `LEDGER-A` 授权后新建 `LEDGER-NEW`；
2. `visibleWarehouseIds(DETAIL)` 不包含新仓；
3. 首页订单计数、订单列表和订单详情均看不到新仓订单；
4. 通过现有 `TradeInventoryAccessService.setWarehouse(operator, operator, newWh, DETAIL, true)` 显式授权后，新仓订单才可见。

该测试证明“新仓不自动授权”是产品策略，不是 UI 隐藏；也验证授权服务而非直接 UPDATE 权限表。完整回归 1288/0/0/20。
