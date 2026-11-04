# P1-V3 SECURITY REVIEW — 商贸持久化基础设施

- 日期：2026-11-04
- 范围：V3 迁移、主数据 Repository/Service、幂等存储/服务、审计、备份并发、UI 控制器隔离
- 结论：**本范围内未发现新增可利用安全问题；但存在已记录的数据保护事件和未覆盖项**

## 1. 扫描结果

| 项 | 值 |
| --- | --- |
| 工具 | Mimosa 深度安全扫描（depth=normal） |
| scanId | `scan-2026-11-04T11-29-44.390Z-bf55b5095cda` |
| seal | `sha256:ccf47dd7b3f1663a4d3378ce5ff10be3f684a49c6fb37298374aaa0b96d09dbb` |
| findings | **0** |
| 依赖风险 | **0 个受影响包**（completion=completed） |
| 局限 | 0 findings 只代表本次扫描范围，不等于项目绝对安全 |

## 2. SQL 与输入

- 所有外部值均使用 `PreparedStatement` 参数绑定；
- SQL 文本只包含固定字面量，直接写在 JDBC 调用点；
- 没有用字符串拼接/format/f-string 组装 SQL；
- 扫描器在审查过程中拦截过“SQL 放在变量中再传递”的写法，已改为调用点字面量；
- `TradeSchemaV3Test` 的表名测试也改成固定 SQL，不动态拼表名；
- 测试中的 `PRAGMA`/DDL 使用固定字符串或参数。

## 3. 审计与凭据

- `TradeAuditService` 在写库前递归检查敏感键：
  `password/passwd/secret/credential/token/privatekey/apikey/authorization`，
  以及 `pin`/`userPin`/`pinCode`；
- `shippingAddress` 等合法业务字段不会因包含 “pin” 子串被误拒（已加测试）；
- 拒绝时业务事件和审计都不落库（同事务回滚）；
- 审计只保存业务变更摘要，不保存 PIN、密码、密钥、完整请求体；
- 审计表是“可追溯基础”，**不是**防篡改账本；哈希链/签名未实现。

## 4. 数据边界

- V3 表只引用 `biz_*` 表；没有跨域外键（测试检查 `sqlite_master` 中的 `REFERENCES`）；
- 家庭表未改；V2→V3 测试确认 `txn` 数据保留；
- 商贸操作员/权限尚未实现：V3 只是表/服务基础，不能宣称商贸授权已完成；
- 跨域资金转账未实现，仅保留 ADR/接口边界。

## 5. 备份/恢复

- `VACUUM INTO` 使用独立短连接，不复用唯一写连接；
- 备份期间存在未提交事务时，备份只包含已提交状态；
- 备份完成后可独立打开并通过 `quick_check`；
- 恢复测试使用隔离目录；未在真实 `%LOCALAPPDATA%\Billing` 上执行；
- 未实现备份加密/密钥托管；依赖 Windows 用户 ACL/所有权隔离。

## 6. 测试隔离与真实数据

- V3 测试全部使用 JUnit 临时数据库；
- 个人验收测试默认临时 LOCALAPPDATA，真实根验收 opt-in；
- **事件（必须记录）**：在 P1-V3 的早期全量测试中，Maven 测试进程与崩溃测试子进程因
  `logback.xml` 默认 `logs/` 目录，向项目根受保护 `logs/` 写入了测试日志：
  - 现有文件 `logs/application.log` 哈希由 P0 的 `578b3947…` 变为最终事件值
    `e54593d86163caa98e53b75b57a97a48ab03311f8d067810718ea2183fe2258e`；
  - `logs/error.log` 哈希由 `42d4835e…` 变为
    `c874ce05b242b4f3cd51c011cba7529a4bdca85d9cd3c151891aa5a6b15c8a66`；
  - 新增 `logs/application.2026-11-04.0.log.gz`、`.1.log.gz`；
  - 根 `logs/` 文件数由 29 变为 31。
- 原因：测试 JVM 未设置 `billing.logs.dir`，Logback 使用默认 `logs/`；`CrashTest` 的独立
  子进程也未设置该属性。
- 修复：
  1. Surefire 增加 `-Dbilling.logs.dir=${project.build.directory}/test-logs`；
  2. `ProcessLauncher` 给 `CrashHarness` 子进程传 `-Dbilling.logs.dir=<临时数据目录>/logs`；
  3. 定向 `CrashTest` 前后根 `logs/application.log` 哈希保持不变（已验证）。
- **无法证明旧日志内容未变**；没有对旧日志做恢复/覆盖，避免进一步修改受保护资产。
- 真实账本 `data/billing.db`、`dist`、`release-personal` 关键哈希未变（见 `PROTECTED_ASSETS.md`）。

## 7. 未覆盖/风险

| 风险 | 状态 |
| --- | --- |
| 商贸操作员/权限未实现 | OPEN，P2 前必须补 |
| 审计无哈希链/签名 | OPEN，不能宣称防篡改 |
| 备份未加密 | OPEN，依赖 Windows ACL |
| 未做 V3 kill -9 恢复演练 | OPEN |
| 2 个符号链接测试跳过（Windows 权限） | 未通过，需在支持环境执行 |
| 多进程同时写同一 V3 账本 | 不在单机单实例范围 |
| 根日志被测试改动 | 已记录，无法恢复原内容 |
