# P4_R1_SECURITY_DESIGN

```text
AccessContext.identityId
 -> biz_operator.identity_id（V13 唯一索引）
 -> 当前会话 requireCurrent
 -> 权限模块/操作
 -> 订单提交/审核字段
```

- 身份只取自 Billing 会话，不取页面字段。
- 未绑定/停用/非当前 operatorId 一律拒绝。
- V13 增加 identity_id 唯一索引。
- 订单增加 submitted_by/approved_by/approved_at/approval_note。
- 审核必须：已提交、非制单人、非提交人、有 AUDIT 权限。
- 未改 V1–V12；V13 为增量迁移。
