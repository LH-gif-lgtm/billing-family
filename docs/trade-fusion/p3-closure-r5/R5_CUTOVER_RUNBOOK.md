# R5_CUTOVER_RUNBOOK

- 状态机（模拟，不执行生产）
- 结论：staging 状态机可运行；生产切换仍 BLOCKED

## 1. 状态

```text
PREPARING
 -> SOURCE_FROZEN
 -> BACKUP_VERIFIED
 -> STAGING_IMPORTED
 -> RECONCILED
 -> READY_FOR_CUTOVER
 -> CUTOVER_SIMULATED
 -> POST_CUTOVER_VALIDATED
```

失败：

```text
CUTOVER_FAILED
 -> RECOVERY_PLAN_SELECTED
 -> RECOVERY_EXECUTED
 -> RECOVERY_RECONCILED
```

## 2. 实际模拟

| 状态 | 结果 |
|---|---|
| PREPARING | staging DB 复制到 `cutover/live.db` |
| SOURCE_FROZEN | 23/25 只读副本 |
| BACKUP_VERIFIED | `pre-cutover.db` SHA 一致 |
| STAGING_IMPORTED | 24,361 行 |
| RECONCILED | 14/14 不变量 |
| READY_FOR_CUTOVER | 是 |
| CUTOVER_SIMULATED | 插入 1 张测试采购单 |
| POST_CUTOVER_VALIDATED | 1 张存在，库存 +1 |
| 恢复演练 | 恢复 pre-cutover 后 0 张 |
| 重放 | 从 JSON 导出重放后 1 张，integrity ok |

## 3. 权限/审计（生产要求）

- 每次状态切换需操作员、原因、时间、批次；
- 切换人/审批人分离；
- 回滚决策人明确；
- 禁止自动重放资金/库存；
- 生产执行前单独授权。

## 4. 结论

```text
staging 状态机：PASS
生产切换：NOT EXECUTED
生产授权：NO
```
