# P4_R1_APPROVAL_SEPARATION_REPORT

## 实现

- V13：`biz_order.submitted_by/submitted_at/approved_by/approved_at/approval_note`
- `TradeOrderService.submit/approve(orderId,operatorId,note)`
- `TradeOrderRepository.submit/approve(...)`
- 审核检查：
  - 状态 DRAFT
  - 已提交
  - 审核人 != 制单人
  - 审核人 != 提交人
  - AUDIT 权限

## 测试

`TradeOrderApprovalSeparationTest`：

```text
制单人自审 -> BusinessException
另一审核人 -> APPROVED，approvedBy/submittedBy 正确
```

## 未完成

- GUI 审核页面未实现
- 退回修改界面未实现
- 旧 `approve(orderId,operatorId)` 仍保留兼容路径；GUI 未使用
