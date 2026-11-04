# BASELINE TEST REPORT — P0 真实基线

- 日期：2026-11-04
- 分支：`feature/trade-fusion`
- 基线 HEAD：`7fabe5ddcb45f673e11b6a4343d8f8e6177c56b2`
- 环境：Windows 11 10.0.26100 x64；Java 21.0.11（Oracle）；Maven 3.9.9；UTF-8
- 测试数据库：JUnit 临时目录（除显式真实根验收外）
- 命令：`mvn -B clean verify`

## 1. 首次基线（修复前）

```text
Tests run: 993, Failures: 0, Errors: 1, Skipped: 2
BUILD FAILURE
```

失败：

```text
PersonalReleaseAcceptanceTest.openPersonalLedger:118
com.billing.infra.BusinessException: 该成员已经完成登录凭据设置。
```

根因不是产品失败，而是测试隔离缺陷：

- `PersonalReleaseAcceptanceTest` 默认直接解析真实 `%LOCALAPPDATA%\Billing`；
- 测试硬编码 PIN `246810`；真实账本已有用户凭据（PIN 可能不同/已变更）；
- `authenticate` 失败后，测试的 `catch (RuntimeException)` 误把“认证失败”当成“尚未设置 PIN”，
  调用 `initializeCredential`，于是抛出“已经完成登录凭据设置”。

真实账本事后只读检查：

```text
PRAGMA quick_check = ok
txn = 4
account = 1
schema_version = 2
owner_sid = S-1-5-21-2713600493-2359823537-1978580923-1001
database_uuid = 61082090-03a4-44f2-8058-f487499416e8
```

未发现逻辑数据变化；SQLite 打开/关闭可能改变文件 mtime/WAL 检查点，因此不声称“字节绝对未变”。

## 2. 测试隔离修复

修改 `src/test/java/com/billing/ui/PersonalReleaseAcceptanceTest.java`：

- 默认 LOCALAPPDATA = JUnit `@TempDir` 下的独立根；
- 真实用户根仅在 `BILLING_ACCEPTANCE_REAL_USER=1` 时启用；
- 真实模式必须提供 `BILLING_ACCEPTANCE_PIN`，不再硬编码真实 PIN；
- 12 步验收逻辑、真实 FXML/按钮/Service 路径不变。

定向复跑：

```text
mvn -B -Dtest=PersonalReleaseAcceptanceTest test
Tests run: 1, Failures: 0, Errors: 0, Skipped: 0
BUILD SUCCESS
```

日志显示数据库位于：

```text
C:\Users\L.L\AppData\Local\Temp\junit-...\localappdata\Billing\data\billing.db
```

## 3. 新增基础类型定向测试

```text
mvn -B -Dtest='ErrorClassifierTest,IdempotencyKeyTest,TradeValueTypesTest,TradeDocumentCatalogTest,BusinessEventIdTest,ArchitectureTest' test
Tests run: 30, Failures: 0, Errors: 0, Skipped: 0
BUILD SUCCESS
```

覆盖：

- 金额 2 位/有符号/整数分/溢出；
- 数量 4 位/有符号；
- 单价 6 位/非负/显式舍入；
- 17 类/32 条子类/31 业务子类；
- 12 操作/15 模块；
- 业务事件 UUID；
- 错误分类；
- 幂等键/记录校验（持久化接口待 V3）；
- 架构测试（离线、UI 不碰 DB、SQL 分层、金额不用 float、换算集中）。

## 4. 第二次全量回归：备份并发问题与修复

在加入 P1 基础类型后的全量回归中出现：

```text
Tests run: 1013, Failures: 0, Errors: 1, Skipped: 2
PersonalReleaseAcceptanceTest.twelveStepPersonalAcceptance:215
DbException: 生成备份失败 ... cannot VACUUM from within a transaction
```

根因：`DbSnapshot.create` 复用唯一写连接执行 `VACUUM INTO`；当另一个线程（UI/后台）
尚有未提交写事务时，SQLite 直接拒绝。单跑通过、全量偶发，属于真实并发缺陷，不是测试断言问题。

修复：`VACUUM INTO` 改在**独立短连接**上执行；它只读取已提交状态，未提交数据不会进入备份，
`busy_timeout` 会在写事务提交后继续。`DbSnapshotTest` 6 项 + 个人验收 1 项定向通过。

## 5. 最终全量回归

```text
mvn -B clean verify
Tests run: 1013, Failures: 0, Errors: 0, Skipped: 2
BUILD SUCCESS
Total time: 03:32 min
```

- Surefire XML：121 个测试类报告；
- `target/billing.jar`：4.0 MiB；
- SHA-256：`5620e17854d19ca5af4aea8874e149c9011f478ad23bc1804d792d7c98169ebc`；
- schema 仍为 v2（P0 未新增迁移）；
- 证据：`evidence/POST_FIX_FULL_VERIFY.txt`。

## 6. 结论口径

- 修复前基线**不是 PASS**，已如实记录；
- 修复后全量 **1013/0/0/2 PASS**，P0 基线门禁关闭；
- 这 1013 项主要证明既有 Billing 家庭版功能未回归 + 新增基础类型可用，
  **不证明商贸业务已完成**；
- 商贸业务实现仍为 `NOT_STARTED`，下一步是 P1 schema/P2 纵向切片。
