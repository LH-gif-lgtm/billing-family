# P4_R1_SECURITY_REVIEW

- Mimosa：`scan-2026-11-07T10-08-02.340Z-889c7ba6e508`，seal `sha256:32a0a7cb6d64cada900ec164ed24777e070b624dc0c5859558a66a01c730323a`，findings 0

## 已实现

- 身份绑定用 identityId + 会话校验
- V13 identity 唯一索引
- 订单提交/审核字段与职责分离
- UI 不传可信 operatorId
- 所有 Service 写操作走现有权限
- 无 Controller SQL
- 错误消息不再拼接 SQL 异常

## 未完成

- 操作员管理/停用/解绑 UI
- 第二身份 GUI 审核
- 并发绑定/撤销竞争
- Windows SID/ACL/符号链接

```text
静态安全：PASS（Mimosa 0）
GUI 安全 E2E：NOT_VERIFIED
```
