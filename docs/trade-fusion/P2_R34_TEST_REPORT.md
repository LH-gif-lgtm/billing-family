# P2-R3/R4 TEST REPORT — 订单履约、调拨与局部库存特殊业务

- 日期：2026-11-04
- 起点：`fe690a8`（schema v5 / 56 表 / 1062 tests）
- 结果：**R3 订单部分履约与 R4 调拨/其他收发货通过定向测试；盘点和 R5 扩展未完成**
- 声明：P2-R 整体验收**未通过**

## 1. 最终全量

```text
mvn -B clean verify
Tests run: 1066, Failures: 0, Errors: 0, Skipped: 2
BUILD SUCCESS
Total time: 03:34 min
```

- Schema：**v6**，总表 **61**（V5 56 + V6 5）；
- 新增测试：`TradeOrderTransferTest` 4 项；
- `target/billing.jar` SHA-256：`0418f76c27ffd5cc56a7074fce18ee6ff150ac8c4df0a3d40d09ab82b96081ad`。

## 2. R3 订单履约

新增：

- `biz_order`、`biz_order_line`、`biz_order_fulfillment`；
- `biz_document.order_id`、`target_warehouse_id`；
- `biz_document_line.order_line_id`。

已验证：

- 采购订单创建/审核不改变库存；
- 采购订单分三次收货：库存、履约数量、订单状态（PARTIAL→COMPLETED）；
- 销售订单分两次发货：库存、应收、订单状态；
- 重复履约（同幂等键）不重复入库/出库；
- 超额收货/发货拒绝；
- 部分收货后关闭订单，关闭后不能继续收货；
- 订单行关联到实际单据行，入库/出库可追溯。

**未完成**：

- 订单修改/取消时对已履约数量的复杂约束；
- 发货后取消/已结算订单退货；
- 订单与资金结算的完整联动；
- UI。

## 3. R4 库存特殊业务（局部）

已实现/验证：

- 仓库调拨：来源 OUT + 目标 IN，数量守恒；超量调拨拒绝；
- 其他收货/其他发货/报损通过统一单据过账（IN/OUT 方向）；
- 调拨/其他业务写库存流水、结存、待成本/待制证、审计。

**未完成**：

- 盘点（账面快照/实盘/差异/快照过期检测）服务；
- 盘盈/盘亏正式单据；
- 报溢独立业务；
- 授权库存调整；
- 调拨成本池规则；
- 调拨撤销/反向处理；
- 盘点并发冲突测试。

`biz_stocktake_line` 表已建，但**没有完成盘点服务**，不能宣称盘点已实现。

## 4. R5 往来资金扩展

本轮未新增：

- 供应商退款（已付款采购退货）；
- 收付款撤销/冲正；
- 预收/预付自动或人工分配；
- 人工应收应付抵销；
- 商贸账户内部转账；
- 退款撤销。

上一轮已有的应收/收款/核销、应付/付款/退款核心仍保留；但 P2-R R5 全量未完成。

## 5. P3 事件契约

- `biz_business_event` 已有 V5 契约字段；
- V6 新增 `biz_accounting_event` 表（多事件模型表结构）；
- **尚未实现**按库存行/应收/应付/资金逐项写 `biz_accounting_event` 的服务；
- 当前事件仍以单据级为主，不能宣称 P3 多事件契约完成。

## 6. 测试

| 测试 | 数量 | 结果 |
| --- | ---: | --- |
| `TradeOrderTransferTest` | 4 | 4/4 PASS |
| `TradeBusinessFlowTest` | 10 | 10/10 PASS |
| `TradePayableRefundTest` | 4 | 4/4 PASS |
| `TradeSchemaV3Test`（V2/V3/V4/V5→V6） | 8 | 8/8 PASS |
| 既有 Billing + P2 回归 | 1062 | 0 failures/errors |

> 最终 1066 = 上一轮 1062 + 订单/调拨 4 项。

## 7. skipped

仍为 2 项 Windows 符号链接测试：

- `t12ExternalSymbolicLinkWithMatchingShaIsRejected`
- `t12InternalSymbolicLinkWithMatchingShaIsRejected`

原因：当前 Windows 权限/文件系统无法创建符号链接；不能视为通过。

## 8. 旧资产

- 473 条：6 条 `IN_PROGRESS`（采购/销售及收货退货），467 条 `NOT_STARTED`，0 条 `ACCEPTED`；
- 订单/调拨代码不自动把旧资产升级为 ACCEPTED；旧行为对照和客户验收仍缺。
