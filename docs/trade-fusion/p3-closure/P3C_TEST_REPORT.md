# P3C-P7 测试报告

- 执行日期：2026-11-06
- 环境：Windows 11 10.0.26100 x64；Git Bash；Maven 3.9.9；Java 21.0.11 Oracle；UTF-8；zh_CN。
- 命令：

```text
mvn -B clean verify
```

## 1. 全量结果

```text
Tests run: 1125, Failures: 0, Errors: 0, Skipped: 2
BUILD SUCCESS
```

- Surefire XML 聚合：`tests=1125 failures=0 errors=0 skipped=2`；
- 未删除测试、未修改断言制造 PASS、未增加跳过；
- `target/surefire-reports` 实际生成 140 个测试报告文件。

## 2. 两项跳过

| 测试 | 原因 | 状态 |
|---|---|---|
| `BackupPathMigrationReconciliationTest.t12InternalSymbolicLinkWithMatchingShaIsRejected` | Windows 当前权限无法创建符号链接（`客户端没有所需的特权`） | NOT_VERIFIED |
| `BackupPathMigrationReconciliationTest.t12ExternalSymbolicLinkWithMatchingShaIsRejected` | 同上 | NOT_VERIFIED |

必须在支持符号链接的 CI 或管理员环境补测；不得把 skipped 当 PASS。

## 3. 定向覆盖

| 套件 | 结果 | 覆盖 |
|---|---|---|
| `TradeVoucherLifecycleTest` | 6/6 | DIRECT/SEPARATION、提交/审核/退回/撤回、手工凭证、冲销、政策边界 |
| `TradeVoucherLifecycleMigrationTest` | 1/1 | V10→V11 历史凭证不伪造审核人/时间 |
| `TradeVoucherEngineTest` | 4/4 | 事件→平衡凭证、失败恢复、反向凭证、内部转账不产生损益 |
| `TradeLedgerCloseTest` | 3/3 | 试算/AR/AP/资金/成本对账、结账阻断、反结账、报表 |
| `TradeCostEngineTest` | 11/11 | MAVG、FIFO、退货、调拨、盘点/报损、成本调整、FIFO 替代、撤销 |
| `TradeAccountingOperationEventTest` | 4/4 | 收付款/核销/退款/抵销/转账/冲正事件 |
| `TradeF2Test` | 19/19 | 预收预付、供应商退款、冲正、抵销、转账 |
| `AppLaunchTest` | 2/2 | 真实启动/退出 |

## 4. 故障/负例

已覆盖：

- 凭证自审拒绝、同人审核拒绝、越权撤回拒绝；
- 已过账凭证修改/重复过账拒绝；
- 制证失败保留 PENDING、补科目后重试成功；
- 成本不足整笔回滚；
- FIFO 来源层不足且当前层不足拒绝；
- 跨期成本调整拒绝，当前期间更正通过；
- 结账期间待事件/失败/对账差异阻断；
- 关账后过账拒绝、反结账权限/原因检查；
- 控制科目手工凭证缺原因拒绝。

未覆盖/无法执行：

- 真实数据库忙锁/进程中断的 P3 专项故障注入（既有事务测试通过，但未覆盖旧库迁移场景）；
- 符号链接两项；
- 旧 Access 到新库的端到端迁移（未授权/未建迁移程序）。

## 5. 结论

测试门禁 **PASS**（1125/0/0/2），但测试通过不等于会计合规或旧账迁移正确；P3 整体仍被政策/历史数据阻断。
