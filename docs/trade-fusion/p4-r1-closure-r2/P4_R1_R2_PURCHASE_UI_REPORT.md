# P4_R1_R2_PURCHASE_UI_REPORT

## 1. 已实现

### 订单详情

采购订单详情对话框展示：

- 订单编号、供应商、仓库、订单日期。
- 状态、制单人、提交人、提交时间。
- 审核人、审核时间、审核意见。
- 订单总额。
- 商品明细：行号、商品/SKU、订购、已收、剩余、单价、金额。
- 收货历史：入库单号、日期、单据状态、收货数量（按入库单聚合）。
- 提交/审核/退回历史：时间、操作员、动作、结果、原因、摘要。

### 草稿编辑

- 打开未提交草稿。
- 修改供应商、仓库、日期。
- 添加/删除明细。
- 修改 SKU、数量、单价。
- 重新计算行金额与订单总额。
- 保存草稿。
- 已提交、已审核、已履约订单拒绝普通编辑。
- 修改整单在事务中替换明细；失败回滚。

### 搜索、筛选、分页

数据库查询实现：

- 订单编号模糊匹配。
- 供应商。
- 状态。
- 日期起止。
- 制单人。
- 审核人。
- `LIMIT/OFFSET` 真分页，不把全部订单加载到内存再过滤。

UI 使用 FlowPane 防止筛选控件在 1280/1440 宽度下被压成省略号。

## 2. 代码位置

- `TradeOrderRepository.search/countSearch`
- `TradeOrderRepository.updateDraftHeader/deleteDraftLines`
- `TradeOrderService.updateDraft`
- `TradeWorkbenchController.purchaseView`
- `TradeActionDialogs.editPurchase/orderDetail`

`Order` 记录新增：

```text
submittedAt
approvalNote
```

## 3. 验证

### 自动化测试

`TradeOrderManagementTest`：2/2 通过。

覆盖：

- 草稿改表头/明细并重算总额。
- 提交后禁止编辑。
- 退回原因写审计。
- 退回后可再编辑、再提交。
- 自审拒绝。
- B 审核通过后审核人/提交人字段正确。
- 按编号、供应商、状态、日期、制单人、审核人筛选。
- 25 张订单的两页分页（20 + 5）。

### GUI E2E

- 新建采购订单：两行 SKU，数量/单价。
- 保存草稿。
- 按订单编号筛选并断言 1 行。
- 打开编辑草稿对话框，修改数量后保存。
- 提交审核。
- 打开订单详情对话框。
- 审核后采购列表显示审核人 B。

截图：`07-purchase-list.png`、`07b-purchase-filter.png`、`07-purchase-new.png`、`09-purchase-edit.png`、`08-order-detail.png`、`20-final-order-detail.png`。

## 4. 限制

- UI 分页按钮在 E2E 数据只有 1 张订单时没有翻页；分页正确性由 25 张订单的 Service 测试覆盖。
- 订单没有独立“订单备注”列；编辑器备注写入明细描述。该字段不作为会计事实。

## 5. 结论

```text
创建：PASS
草稿编辑：PASS
详情：PASS
搜索/筛选：PASS
数据库分页：PASS
提交：PASS
```
