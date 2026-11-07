# P4_R3_PERMISSION_SECURITY_REPORT

## 1. 身份链

```text
Billing 登录会话
→ AccessContext.identityId
→ biz_operator.identity_id
→ TradeOperator
→ TradeAuthorizationService
```

付款/收款/核销/查询均要求当前绑定商贸操作员，页面不传可信 operatorId。

## 2. 权限

- 付款创建：`RECEIVABLE_PAYABLE:CREATE`。
- 付款核销：`RECEIVABLE_PAYABLE:EXECUTE`。
- 收款创建：`RECEIVABLE_PAYABLE:CREATE`。
- 收款核销：`RECEIVABLE_PAYABLE:EXECUTE`。
- 应付/应收/付款/收款/资金流水查询：`RECEIVABLE_PAYABLE:BROWSE`。
- 冲正：`RECEIVABLE_PAYABLE:EXECUTE`。

页面隐藏按钮不是权限边界；Service 仍检查。

## 3. 业务主体校验

本轮新增强化：

- 付款供应商必须存在、ACTIVE、具有 SUPPLIER 角色。
- 付款资金账户必须存在、ACTIVE。
- 收款客户必须存在、ACTIVE、具有 CUSTOMER 角色。
- 收款资金账户必须存在、ACTIVE。
- 跨供应商付款核销拒绝。
- 跨客户收款核销拒绝。
- 未绑定/停用/冒用 operatorId 仍拒绝。

## 4. 会话

复用 `SecuritySession.requireCurrent` 和 `TradeIdentityService`；未修改会话实现。

## 5. 并发/幂等

- 付款创建幂等。
- 付款核销幂等。
- 收款创建幂等。
- 收款核销幂等。
- 写事务由 `TxManager` 公平锁串行化。
- 并发付款核销/收款核销测试各一个成功。

## 6. 测试

- `SupplierPaymentLifecycleTest`：停用供应商、幂等、并发、跨供应商。
- `ReceiptAllocationTest`：跨客户、并发、超额。
- `TradeIdentityServiceTest`：未绑定/冒用/管理员绑定。

## 7. 限制

- 本轮未实现付款审批状态机；现有付款服务没有审批流，未强行套用采购订单审核。
- 冲正 GUI 未开放；Service 存在且测试。
- 未做会话过期/撤销的 GUI 专项；既有身份测试覆盖。

## 8. 结论

```text
身份绑定：PASS
Service 权限：PASS
主体/账户状态：PASS
跨主体核销：拒绝
幂等/并发：PASS
GUI 不传 operatorId：PASS
```
