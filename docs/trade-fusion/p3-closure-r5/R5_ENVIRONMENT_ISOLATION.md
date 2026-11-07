# R5_ENVIRONMENT_ISOLATION

- 结论：**目录隔离 PASS；Windows SID/ACL 隔离 NOT_VERIFIED**
- 未修改真实用户 ACL，未登录其他 Windows 账户

## 1. 隔离目录

```text
target/r5-rehearsal/app
target/r5-rehearsal/data
target/r5-rehearsal/logs
target/r5-rehearsal/backup
target/r5-rehearsal/export
target/r5-rehearsal/tmp
target/r5-rehearsal/staging/db
```

## 2. 硬门禁

- ETL 要求路径包含 `staging`。
- 拒绝 `C:\Users\L.L\AppData\Local\Billing`、`data`、`dist`、`release-personal`。
- 没有连接真实账本。
- 测试数据库路径明确，未使用默认 AppServices。

## 3. 未验证

| 项 | 状态 | 原因 |
|---|---|---|
| 不同 Windows SID | NOT_VERIFIED | 未创建测试 Windows 用户 |
| ACL 隔离 | NOT_VERIFIED | 未修改真实 ACL |
| 安装路径权限 | NOT_VERIFIED | 未运行安装程序 |
| 符号链接/重解析点 | NOT_VERIFIED | 环境权限未确认 |
| 备份目录跨用户 | NOT_VERIFIED | 无第二用户 |
| 真实 `%LOCALAPPDATA%` | 未触碰 | 授权边界 |

## 4. 能证明什么

```text
路径隔离：PASS（代码层面拒绝保护路径）
数据根明确：PASS
未使用生产库：PASS
未复制 PIN：PASS
```

## 5. 不能证明什么

```text
不同 Windows 用户的数据隔离：NOT_VERIFIED
ACL 抗绕过：NOT_VERIFIED
符号链接攻击面：NOT_VERIFIED（测试仍跳过）
```

## 6. 结论

```text
目录/路径隔离：PASS
Windows 安全隔离：NOT_VERIFIED
生产 Windows 验收：BLOCKED
```
