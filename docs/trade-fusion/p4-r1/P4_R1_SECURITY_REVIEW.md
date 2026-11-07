# P4_R1_SECURITY_REVIEW

- Mimosa：`scan-2026-11-07T09-15-57.268Z-57d2464fbbb4`
- seal：`sha256:6acf998181a13ca6bd9167ce65bb1d4591896b793c44307bb49220aea7b1c208`
- findings：0

## 身份边界

- 绑定使用 `AccessContext.identityId()`，不是用户名/页面字段。
- `SecuritySession.requireCurrent()` 校验会话；撤销/过期会话拒绝。
- 未绑定/停用操作员拒绝。
- 非管理员不能绑定。
- 冒用 operatorId 被 `requireOperator` 拒绝。
- 绑定写业务事件 + 审计，同事务。

## 数据边界

- 本轮未执行采购/库存/资金/凭证写操作。
- 未连接真实 `%LOCALAPPDATA%\Billing` 做测试。
- 未修改受保护账本/发行物/旧原件。
- 未执行生产迁移。

## 残余风险

| 风险 | 状态 |
|---|---|
| 订单审核人=制单人 | **NOT_FIXED**（订单无 approved_by，服务未校验） |
| identity_id 无唯一索引 | OPEN（事务内检查，理论并发窗口） |
| 迁移审批/执行分离 | NOT_IMPLEMENTED |
| 写页面权限接线 | NOT_IMPLEMENTED（无写页面） |
| Windows SID/ACL | NOT_VERIFIED |
| 符号链接测试 | 2 skipped |

## 结论

```text
身份绑定：PASS（服务 + 单元测试）
会话校验：依赖现有 SecuritySession
权限服务：复用现有
订单自审阻断：BLOCKED
生产安全：NO
```
