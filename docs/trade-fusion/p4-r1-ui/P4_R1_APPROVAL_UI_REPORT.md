# P4_R1_APPROVAL_UI_REPORT

## 已实现

- 采购 Tab 选择订单
- “提交”按钮 → `TradeOrderService.submit`
- “审核”按钮 → 审核意见输入 → `TradeOrderService.approve`
- 审核人来自当前 Billing 身份绑定操作员
- 自审由服务层拒绝

## 未实现

- 独立审核页面
- 退回修改
- 审核历史列表
- 第二身份 GUI 登录/切换验证

```text
提交/审核按钮：PASS
异人审核 GUI：NOT_VERIFIED
自审拦截：服务层 PASS
```
