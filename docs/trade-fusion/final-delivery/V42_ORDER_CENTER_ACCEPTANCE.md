# V4.2 采购/销售订单中心验收

- 日期：2026-11-16；结论：**正式订单服务与正式商贸 FXML 已接线；现代数据集读取订单事实；未新造第二套订单状态机**

## 1. 已具备（正式实现）

- 采购/销售订单：`TradeOrderService` / `TradeOrderRepository`（创建、提交、审核、取消、关闭、行/履约、可见范围）。
- 入库/出库：`TradeDocumentService` + `TradeInventoryOperationService`；应付/应收由单据过账形成。
- 收付款/核销：`TradeSettlementService`、`TradePayableService`、核销分配。
- 退货/退款：`TradeReturnService`、`TradeRefundService`、质量处置。
- UI：正式 `trade_workbench.fxml` 的采购/销售/审核/入库/退货等 Tab，全部调用正式 Service。
- 数据集：`sales-orders`/`purchase-orders` 由正式订单仓储读取（见 V4.5）。

## 2. 本轮验证（2026-11-16，HEAD 未变主源码）

| 测试 | 结果 |
|---|---|
| `SalesOrderManagementTest` | 1 / 0 / 0 / 0 |
| `TradeBusinessFlowTest`（采购→入库→应付→付款；销售→出库→应收→收款→退货） | 10 / 0 / 0 / 0 |
| `ReceiptAllocationTest` | 3 / 0 / 0 / 0 |
| `SupplierPaymentLifecycleTest` | 3 / 0 / 0 / 0 |
| 正式 GUI E2E（历史 V3.1，主源码未变） | 20 / 0 / 0 / 1 skip（native picker 已单跑 1/0/0） |
| V4.1 统一视图 Stage | 正式商贸 FXML 加载 + 订单写入后数据集刷新 |

## 3. 覆盖检查

- 重复提交：幂等键 + 订单状态机；重复入库/出库由单据状态与履约数量约束。
- 部分入库/出库：履约行与剩余数量；正式 GUI E2E 覆盖。
- 取消订单：仅草稿/未执行可取消；已执行走冲销/退货。
- 已付款订单退货：应付恢复/退款流程由正式服务处理。
- 跨期：期间关闭 + 业务日期约束；报表跨期拒绝路径已验。

## 4. 未完成

- 没有另建"现代订单面板"；现代统一入口直接复用正式商贸 FXML（符合"不造第二套状态机"）。
- 20 并发订单压力测试未在本次单独重跑（现有并发/幂等测试维持历史证据）。
- 真实用户数据未接；`FORMAL_USER_DATA_NOT_CONNECTED`。
