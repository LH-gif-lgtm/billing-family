# P1-V3 TEST REPORT — 商贸持久化基础设施

- 日期：2026-11-04
- 分支：`feature/trade-fusion`
- 起点：`9dbd394`
- 结果：**PASS（场景内）**
- 声明：本报告不表示采购/销售/库存/成本/会计/迁移已完成。

## 1. 最终全量回归

```text
mvn -B clean verify
Tests run: 1046, Failures: 0, Errors: 0, Skipped: 2
BUILD SUCCESS
Total time: 03:44 min
```

- 测试类报告：见 `target/surefire-reports/`（构建产物，不提交）；
- `target/billing.jar`：4.0 MiB，SHA-256 `d348cf1e9cc0d20be6d976bc8d4af5ebd8d6643a620d41d25ba847d7c69d7012`；
- schema：**v3**；总表数 **34**（V2 的 20 + V3 的 14）；
- 与 P0 的 1013 项相比：**新增 33 项测试**。

## 2. 测试覆盖

| 类别 | 测试 | 结果 |
| --- | --- | --- |
| Schema 全新/迁移 | `TradeSchemaV3Test`（6） | 6/6 PASS |
| 主数据约束/往返 | `TradeMasterDataRepositoryTest`（7） | 7/7 PASS |
| 主数据 + 审计事务 | `TradeMasterDataServiceTest`（2） | 2/2 PASS |
| 幂等持久化 | `IdempotencyServiceTest`（7） | 7/7 PASS |
| 幂等键/记录 | `IdempotencyKeyTest`（4） | 4/4 PASS |
| 审计/敏感字段 | `TradeAuditServiceTest`（4） | 4/4 PASS |
| 精度/换算/汇总 | `TradeValueTypesTest`（12） | 12/12 PASS |
| 备份并发 | `DbSnapshotConcurrencyTest`（1） | 1/1 PASS |
| 忙锁 | `TradeBusyLockTest`（1） | 1/1 PASS |
| 既有回归 | 既有 1013 项（含家庭功能/UI/备份/安全） | 0 failures, 0 errors |

### 2.1 迁移场景

- 空库 → V3；
- V2 → V3，保留家庭 `txn` 数据；
- V3 再次打开为 no-op；
- V3 迁移遇到冲突对象：整版回滚，`schema_version` 不记录 V3；
- 迁移前自动备份存在；
- 版本不兼容由既有 `MigratorTest` 覆盖；
- 34 张表/关键外键/唯一约束/默认仓/默认资金账户/条码唯一。

### 2.2 幂等场景

- 首次执行只产生一次动作；
- 相同请求重放返回原结果；
- 同键不同请求内容/操作拒绝；
- 动作失败整体回滚，PENDING 不残留，可用同一键重试；
- PENDING/FAILED 状态拒绝静默覆盖；
- 关闭并重新打开数据库后仍能识别已完成请求；
- 两个线程并发提交只执行一次；
- 存储层重复插入/非法状态更新直接拒绝。

### 2.3 精度/事务场景

- 金额 2 位、数量 4 位、单价 6 位；
- 正负边界、最大值/溢出；
- 大数量 × 大单价拒绝；
- 1 万行 0.01 元汇总精确等于 100.00；
- 单位换算 1/3 显式舍入；
- 64 位换算分子/分母数据库往返；
- 数据库忙锁等待后抛 `DbException`，释放锁后恢复写入；
- 备份期间有未提交写事务：备份只含已提交数据，完成后可打开并通过完整性检查。

### 2.4 审计场景

- 成功审计：业务事件 + 审计同事务；
- 失败/拒绝审计：结果与原因；
- 敏感键（pin/password/secret/token/credential/private_key/apikey/authorization）拒绝；
- 合法 `shippingAddress` 不误报；
- 拒绝时事件/审计均不残留。

## 3. 失败与修复记录（如实）

| 尝试 | 结果 | 说明 |
| --- | --- | --- |
| full1 | 1043/0/0/2 PASS | 尚未包含最后加入的 busy/service 测试 |
| full2 | 1044/0/1/2 FAIL | `Phase4EIntelligenceUiTest` 等待超时；单跑通过；既有 JavaFX 测试时序问题 |
| full3 | 1046/0/1/2 FAIL | `TxnEditInteractionTest` 等待超时；同样由前序测试后台任务/全局上下文泄漏触发 |
| 修复 | — | `DashboardController`/`TxnListController` 在初始化时捕获 `AppServices`，不再在后台任务执行时读取全局 `AppContext`；V3 UI 定向 35/35 PASS |
| full4 | **1046/0/0/2 PASS** | 3 分 33 秒；修复 UI 控制器捕获服务后的全量通过 |
| full5 | **1046/0/0/2 PASS** | 3 分 37 秒；加入测试日志目录隔离，但崩溃子进程仍写根 logs（随后修复） |
| full6 | **1046/0/0/2 PASS** | 3 分 44 秒；崩溃子进程也改临时日志目录，最终门禁 |

这不是通过修改断言/跳过测试得到的：失败原样记录，修复点是有真实生产意义的“控制器绑定自己的服务实例”。

## 4. 2 项 skipped

| 测试 | 原因 | 是否应纳入后续门禁 |
| --- | --- | --- |
| `BackupPathMigrationReconciliationTest.t12ExternalSymbolicLinkWithMatchingShaIsRejected` | 当前 Windows 用户权限/文件系统无法创建符号链接，测试用 `Assumptions` 跳过 | 应：在支持符号链接的 CI/管理员环境执行；不能视为已通过 |
| `BackupPathMigrationReconciliationTest.t12InternalSymbolicLinkWithMatchingShaIsRejected` | 同上 | 应：同上 |

## 5. 真实数据边界

- 所有 V3 测试使用 JUnit 临时数据库；
- `AppLaunchTest`/验收测试使用 `%LOCALAPPDATA%\Billing-Acceptance-Tests` 独立根，不使用真实 `%LOCALAPPDATA%\Billing`；
- 受保护账本/发行哈希见 `PROTECTED_ASSETS.md`；
- **日志目录有已记录的变化**：早期测试的 JVM 与 `CrashTest` 子进程曾向项目根受保护 `logs/`
  写日志（`application.log` 最终事件哈希 `e54593d8…`，`error.log` `c874ce05…`，新增 2 个 gz）；
  已通过 Surefire + `ProcessLauncher` 临时日志目录隔离；full6 全量前后根日志哈希保持不变；
  旧内容无法证明未变，详见 `P1_V3_SECURITY_REVIEW.md` 与 `PROTECTED_ASSETS.md`。

## 6. 未证明/未覆盖

- 进程被强杀后的 V3 业务状态恢复（仅有 SQLite 事务/WAL 基础与既有崩溃测试，未做 V3 专项 kill -9）；
- 多进程同时写同一 V3 账本（单机单实例设计，不承诺跨进程并发）；
- 迁移中断后的“从迁移前备份恢复”仅验证备份存在，未做真实恢复演练；
- 成本/税额/折扣舍入政策未实现；
- 商贸操作员/权限未实现。
