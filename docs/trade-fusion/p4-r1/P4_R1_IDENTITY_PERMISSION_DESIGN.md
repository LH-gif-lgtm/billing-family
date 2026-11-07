# P4_R1_IDENTITY_PERMISSION_DESIGN

## 目标身份链

```text
AccessContext（Billing 登录会话）
  -> identityId
  -> biz_operator.identity_id
  -> TradeOperator
  -> biz_operator_permission
  -> TradeModule / TradeOperation
```

## 绑定规则

- 使用 `AccessContext.identityId()`，不是用户名、显示名、memberId 或页面字段。
- `SecuritySession.requireCurrent()` 会校验会话仍有效；撤销/过期会话直接拒绝。
- `biz_operator` 必须 `status=ACTIVE`，否则拒绝。
- 同一 `identity_id` 只允许一个操作员；绑定在事务内先查后插。
- 绑定动作只允许 `FamilyRole.ADMIN`。
- UI 不传可信 `operatorId`；页面按钮只调用 `bindCurrent`。
- 旧服务适配时可用 `requireOperator(submittedId)` 校验提交 ID 必须等于当前会话绑定操作员。

## 权限

管理员：全部 15 模块 × 12 操作。
普通操作员（默认）：

```text
MASTER_DATA: BROWSE/CREATE/EDIT
PURCHASE: BROWSE/CREATE/EDIT/EXECUTE
INVENTORY: BROWSE
RECEIVABLE_PAYABLE: BROWSE
REPORT_*: BROWSE
```

- 审核（AUDIT）默认不授予普通操作员，避免自审。
- 现有 `TradeAuthorizationService` 仍逐动作校验。
- 无权限/未绑定/停用统一抛 `TradeAccessDeniedException`。

## 审计

`TradeIdentityService.bindCurrent` 写：
- `trade.operator.bind` 业务事件
- 对应审计记录
- 操作者 `identity:<id>`
- 审计与绑定同事务

## 未完成

- `TradeOrderService.approve` 尚未强制“审核人 != 制单人”；订单表无 `approved_by`。
- 迁移审批人/执行人分离未实现。
- 商贸 UI 写页面尚未使用 `TradeIdentityService.requireOperator`。
- `identity_id` 无数据库唯一索引，仅事务内检查；并发绑定仍存在理论竞态。

```text
身份解析：IMPLEMENTED
会话有效性：依赖现有 SecuritySession
权限服务：复用现有
订单自审阻断：NOT_IMPLEMENTED
数据库唯一约束：NOT_ADDED
```
