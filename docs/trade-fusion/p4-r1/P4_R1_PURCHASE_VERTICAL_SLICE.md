# P4_R1_PURCHASE_VERTICAL_SLICE

## 目标链

```text
商品/SKU → 供应商 → 采购订单 → 提交 → 审核 → 入库 → 库存/成本/应付/事件
```

## 实际状态

| 环节 | 状态 | 证据 |
|---|---|---|
| 商品/SKU 服务 | 已有 | `TradeMasterDataService` |
| 供应商服务 | 已有 | `TradeMasterDataService.createParty` |
| 采购订单创建 | 服务已有 | `TradeOrderService.create` |
| 提交/审核 | 服务已有 | `TradeOrderService.approve` |
| 采购入库 | 服务已有 | `TradeOrderFulfillmentService.receive` |
| 库存/成本/应付/事件 | 服务已有 | `TradeDocumentService`/`TradePayableService` |
| **GUI 采购页面** | **未实现** | 工作台采购 Tab 只读 |
| **GUI 入库页面** | **未实现** | 无 |
| **GUI 审核页面** | **未实现** | 无 |
| **端到端 GUI** | **NOT_VERIFIED** | 未执行 |

## 服务事务链（已有）

`receive` 内部：
1. 校验订单 APPROVED/PARTIAL；
2. 校验未履约数量；
3. `documentService.createDraft`；
4. 关联订单/订单行；
5. `submit`；
6. `approve`；
7. `post`；
8. 同一事务提交库存、成本、应付、业务事件。

## 本轮未完成

- 采购订单表单
- 审核人 != 制单人（订单表无 approved_by，服务未校验）
- 采购入库表单/部分收货
- GUI 库存/成本/应付核对
- GUI 反例（超量、重复、无权限、停用供应商）

## 结论

```text
服务层采购链：已有（既有测试）
GUI 采购垂直切片：NOT_IMPLEMENTED
P4-R1-C：BLOCKED
```

不得把“服务存在”写成“GUI 闭环完成”。
