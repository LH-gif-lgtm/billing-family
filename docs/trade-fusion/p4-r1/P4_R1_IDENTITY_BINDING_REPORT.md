# P4_R1_IDENTITY_BINDING_REPORT

## 实现位置

- `com.billing.trade.security.TradeIdentityService`
- `com.billing.trade.repository.TradeOperatorRepository.findByIdentityId/listAll`
- `TradeWorkbenchController` 新增“绑定当前身份”按钮

## 行为

1. 未绑定：`currentOperator()` 抛 `TradeAccessDeniedException`。
2. 管理员点击绑定：以 `AccessContext.identityId()` 创建 `biz_operator`，授予全部权限，写审计。
3. 重复点击：按 identity 幂等返回，不重复建操作员。
4. 非管理员：拒绝绑定。
5. 冒用其他 operatorId：`requireOperator` 拒绝。
6. 停用操作员：`currentOperator` 过滤 `status=ACTIVE`。

## 测试

`TradeIdentityServiceTest`：

```text
未绑定身份不能获得商贸操作员          PASS
管理员绑定幂等                         PASS
非管理员不能绑定                       PASS
不得冒用其他操作员 ID                  PASS
```

运行：

```text
mvn -q -Dtest=TradeIdentityServiceTest test
EXIT=0
```

## 未完成

- 没有独立“操作员管理”页面（列表/解绑/角色调整）。
- 订单审核未强制审核人 != 制单人。
- 写页面尚未全部走 `requireOperator`。
- identity_id 无 DB 唯一索引。

```text
身份绑定服务：PASS
身份绑定 UI：PASS（单一按钮）
攻击反例：部分通过
生产可用：NO
```
