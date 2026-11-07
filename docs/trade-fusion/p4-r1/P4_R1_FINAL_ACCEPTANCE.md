# P4_R1_FINAL_ACCEPTANCE

- 起始 HEAD：`01316e7`
- 分支：`feature/trade-fusion-p4-ui`
- Schema：V12，82 表，未改
- 全量回归：1131 / 0 / 0 / 2，BUILD SUCCESS，4:05
- 受保护资产：6/6 未变
- **最终结论：P4-R1 PARTIAL / PURCHASE GUI BLOCKED**

## 1. 本轮完成

| 项 | 状态 |
|---|---|
| 可信身份绑定服务（identityId + 会话校验） | PASS |
| 绑定 UI 按钮 | PASS |
| 未绑定/非管理员/冒用 operatorId 拒绝 | PASS（单测） |
| 单位/商品/SKU/供应商/资金账户创建服务 | PASS（单测） |
| 重复编码回滚 | PASS |
| 工作台真实数据只读 | PASS（上轮 + 本轮） |
| 全量回归 | PASS（1131） |
| 保护资产 | PASS（6/6） |

## 2. 本轮未完成

| 项 | 状态 |
|---|---|
| 商品/供应商/仓库/单位 UI 新增/编辑/停用 | NOT_IMPLEMENTED |
| 采购订单 GUI 创建/编辑/提交 | NOT_IMPLEMENTED |
| 采购审核 GUI（审核人≠制单人） | NOT_IMPLEMENTED |
| 采购入库/部分收货 GUI | NOT_IMPLEMENTED |
| 库存/成本/应付 GUI 一致性 | NOT_VERIFIED |
| GUI E2E | NOT_VERIFIED |
| 真实截图/DPI/主题 | NOT_VERIFIED |
| 并发收货/并发编辑 | NOT_TESTED |

## 3. 关键阻断

1. **采购 GUI 闭环未实现**：服务层已有，但没有订单表单/审核/入库页面。
2. **订单自审未阻断**：`TradeOrderService.approve` 不校验 approver != creator；订单表无 `approved_by`。
3. **identity_id 无唯一索引**：仅事务内检查，理论并发窗口。
4. **基础资料 UI CRUD 未实现**：仅服务层与只读列表。
5. **无真实 GUI 截图/E2E**：不能把 FXML 加载当 GUI 验收。

## 4. 验收判定

```text
P0 基线：PASS
P1 身份设计：PASS
P2 身份绑定：PASS（服务+UI 按钮）
P3 基础资料：PARTIAL（服务 PASS，UI 未实现）
P4 采购订单/审核 UI：BLOCKED
P5 入库 UI：BLOCKED
P6 库存/成本/应付一致性 GUI：NOT_VERIFIED
P7 GUI E2E：NOT_VERIFIED
P8 回归/安全/资产：PASS（除生产授权）
P4-R1：PARTIAL / BLOCKED
```

## 5. 结论

本轮把“商贸身份绑定”从 0 做到了可信服务 + 最小 UI，并补了基础资料服务层 CRUD 与 6 个测试；  
但没有完成采购业务垂直切片，不能宣布 P4-R1 完成，也不能把服务层测试当成 GUI 业务验收。

下一步必须：

1. 先修订单自审阻断（需 `approved_by` 字段或审计替代方案）；
2. 实现基础资料写表单；
3. 实现采购订单→审核→入库页面；
4. 再接库存/成本/应付核对与真实 GUI E2E。
