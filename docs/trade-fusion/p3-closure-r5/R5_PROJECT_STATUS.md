# R5_PROJECT_STATUS

## 已完成

- 10,444 条来源全部处置：10,437 正式迁移 + 7 只读保全
- 7 条排除记录完整归档，不影响业务
- 24,361 条目标记录：19,988 直接血缘 + 4,373 派生说明
- 23/25 继续隔离，不合并
- 25 付款缺失保持 BLOCKED
- AR/AP FIFO 候选，不升级 CONFIRMED
- 48 个附件登记；0 业务附件
- staging 迁移 24,361；幂等 0 新增；失败/真实 kill 0 残留
- 备份恢复 SHA/行数一致
- WAL 主文件单独复制会丢记录，backup API 正确
- SQLITE_FULL 受控模拟通过
- Mimosa 0 findings
- 1125 测试通过

## 未完成/阻断

- 23/25 主体关系
- 25 付款外部凭证
- 期初确认
- 原始逐票核销
- 实际业务附件
- 正式会计/税务
- 生产 Windows SID/ACL
- 符号链接测试
- 生产备份/恢复
- 生产迁移授权

## 状态

```text
STAGING_READY：YES
REHEARSAL_VERIFIED：PARTIAL
DATA_EVIDENCE_PARTIAL：YES
ACCOUNTING_POLICY_BLOCKED：YES
MIGRATION_READY：NO
PRODUCTION_BLOCKED：YES
PRODUCTION_AUTHORIZED：NO
```
