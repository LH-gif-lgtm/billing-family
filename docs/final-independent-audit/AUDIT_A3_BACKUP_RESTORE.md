# A3 — 备份、恢复与数据完整性

时间：2026-11-03
结论：**PASS（正常备份/恢复 + 数据一致性）；异常备份仅部分复用 R3，未在本轮全部重注入。**

## 1. 定向测试

| 测试类 | Tests | 结果 |
| --- | --- | --- |
| BackupRestoreTest | 19 | PASS |
| DbSnapshotTest | 6 | PASS |
| IntegrityCheckerTest | 5 | PASS |
| RestoreAuditAttributionTest | 4 | PASS |

合计 34 tests，0 failures / 0 errors。

覆盖：备份生成/校验、恢复、恢复审计归属、快照、完整性检查。

## 2. 本轮 CLI 实测

在 A1 独立账本副本上：

```
BillingCli backup
文件大小 272 KB
账单笔数 5
校验状态 可用
```

恢复：

```
restore <backup>，输入“恢复”
RESTORE_EXIT 0
```

恢复后：

```
txn=5
account=5
resource_access=10
privacy_grant=0
balances: cash 0, family 495000, admin 90001, memberA 80866, memberB 91112
```

与恢复前 A1 期望完全一致。

恢复后 `check --full`：

- 20 表 / 34 索引 / 8 触发器 / 2 视图；
- 结构指纹一致；
- 数据体检通过。

## 3. 异常场景

本轮未重新注入：

- 空文件/随机文件/截断数据库；
- 缺表/结构版本不兼容；
- 校验失败备份；
- 恢复中断/连接关闭。

已有 R3 审计记录（非本轮）显示：损坏库启动阻断、无效备份恢复被拒绝、只读库写失败明确。本轮不把 R3 结果重复记为本轮 PASS。

## 4. 判定

正常备份/恢复和恢复后数据一致性 **PASS**；异常备份/恢复中断在本轮为 **NOT TESTED**。
