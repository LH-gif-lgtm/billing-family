# P4_R2_SALES_APPROVAL_REPORT

## 1. 独立销售审核页

`销售 → 销售审核`：

- 只列已提交、未审核销售订单。
- 显示单号、日期、客户、状态、制单人、提交人、提交时间。
- 查看详情。
- 审核通过。
- 退回修改。

审核人来自当前 Billing 登录身份绑定的商贸操作员，页面没有审核人输入框。

## 2. 职责分离

复用采购已验证规则：

- 审核人 ≠ 制单人。
- 审核人 ≠ 提交人。
- 必须有 `SALES:AUDIT`。
- 自审失败不改变订单状态。
- 页面不能指定 operatorId。
- `TradeIdentityService` 拒绝未绑定/停用/冒用身份。

## 3. 双身份验证

真实 JavaFX 销售 E2E：

1. A 通过真实登录窗口登录。
2. A 绑定商贸身份。
3. A 创建销售订单并提交。
4. A 在销售审核页点击审核通过，填写“A 自审销售”。
5. 服务拒绝：审核人不能与制单人或提交人相同。
6. A 的销售订单仍为 DRAFT。
7. 关闭 A 窗口。
8. B 通过真实登录窗口登录。
9. B 绑定商贸身份。
10. B 在销售审核页审核通过，填写“B 销售复核通过”。
11. 采购列表/销售列表记录审核人 B。

数据库断言：

```text
submitted_by -> A 的 Billing identity
approved_by  -> B 的 Billing identity
```

截图：

- `s00-login-a.png`
- `s00-login-b.png`
- `s03-sales-self-reject.png`
- `s04-sales-approval-b.png`
- `s10-sales-completed.png`
- `s20-final-sales-order.png`

## 4. 退回

`TradeOrderService.returnForRevision` 对销售订单同样生效：

- 仅 AUDIT 权限。
- 仅已提交草稿。
- 退回人不能是制单人/提交人。
- 原因写入审计 `order.return`。
- 订单回到未提交草稿。
- 可再次编辑/提交。

`SalesOrderManagementTest` 覆盖退回、再编辑、再提交、再审核。

## 5. 限制

- GUI E2E 未执行“B 退回 → A 重新登录 → A 再提交”的退回主链路；退回由 Service 测试覆盖，UI 入口已实现。
- 审核历史在订单详情里展示，没有独立历史页面。

## 6. 结论

```text
独立销售审核页：PASS
双真实登录身份：PASS
自审拒绝：PASS（GUI + Service）
B 异人审核：PASS（GUI）
退回修改：PASS（Service + UI 入口）
职责分离：PASS
```
