# R5_CUTOVER_BLOCKERS

| 编号 | 阻断 | 证据 | 影响 |
|---|---|---|---|
| CB01 | 23/25 主体关系未确认 | R5_LEDGER_SCOPE_POLICY | 不能选定正式来源 |
| CB02 | 25 付款缺失 | R5_PAYMENT_GAP_DECISION | 应付未确认 |
| CB03 | 期初未确认 | R5_OPENING_BALANCE_POLICY | 不能结转 |
| CB04 | FIFO 仅为候选 | R5_ALLOCATION_PROVENANCE | 账龄/核销不可称原始 |
| CB05 | 正式会计/税务未确认 | R4/R5 政策 | 不能出正式报表 |
| CB06 | 业务凭证附件缺失 | R5 附件审计 | 附件链不完整 |
| CB07 | 生产备份/恢复未演练 | R5_D | 生产回滚未证明 |
| CB08 | Windows SID/ACL 未测试 | R5_F | 数据隔离未证明 |
| CB09 | 生产迁移未授权 | 任务边界 | 不能执行 |
| CB10 | 重放引擎未产品化 | R5_E | 切换后新交易保护不足 |

## 结论

```text
CUTOVER：NOT AUTHORIZED
PRODUCTION：BLOCKED
```
