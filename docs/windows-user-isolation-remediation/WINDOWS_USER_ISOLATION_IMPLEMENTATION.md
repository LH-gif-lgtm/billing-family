# Windows 用户隔离实施报告（V1.0）

- 日期：2026-11-03
- 分支：`security/windows-user-isolation-v1`
- 基线：代码 `909a2dc`，隔离审计文档提交 `b060efd`
- 结论：**隔离架构已实现并通过自动化验证；真实双 Windows 用户登录测试 BLOCKED，最终评级最高 PARTIAL**

---

## 1. 修复了什么

审计发现的缺陷是“一个可写程序目录 = 一个账本”。本次整改把数据根固定到当前
Windows 用户的 `%LOCALAPPDATA%\Billing`，并叠加 SID 所有权、NTFS ACL、reparse
防护、恢复所有权校验与打包卫生六层防线。

| 层 | 实现 | 代码 |
| --- | --- | --- |
| 数据根 | `%LOCALAPPDATA%\Billing`，data/backup/export/logs/temp/config/metadata | `AppPaths.resolveForUser` |
| data.dir | 只允许当前用户数据根内部；越界/保留目录拒绝并阻断启动 | `AppPaths` + `AppPathsException` |
| 启动守卫 | SID、owner、DACL、reparse/真实路径整树校验；失败关闭 | `WindowsIsolationGuard` |
| 所有权 | `app_setting` 写 owner_sid/database_uuid/created_at/database_version | `LedgerOwnershipStore` |
| SID | JNA 读取当前进程令牌 SID（非用户名） | `JnaWindowsSecurity` |
| 单实例 | GUI/CLI 写命令共用 `.billing.lock`；锁随每用户数据根天然分离 | `BillingCli` |
| 恢复 | 备份 NTFS owner + 备份内 owner_sid/uuid 三重校验 | `RestoreService` |
| 打包 | 全新 staging 目录、dist 不再触碰、卫生检查失败即拒 | `tools/package/package.bat` |

## 2. 新增/修改代码

- 修改 13 个文件（+691 / −157），新增 `security/windows` 包与所有权存储。
- 新增依赖：`net.java.dev.jna:jna-platform:5.17.0`（仅 Windows 原生安全 API 读取；
  运行时仍完全离线；本地库解压到 `%LOCALAPPDATA%\Billing\temp`）。
- 不改 Schema（标记存于现有 `app_setting`），不改 UI 结构，不重构业务层。

## 3. 验证结果

| 验证 | 结果 |
| --- | --- |
| 全量回归 | **992 tests / 0 failures / 0 errors / 2 skipped**（2 skip 为历史 T12 符号链接） |
| 新增隔离测试 | 22 个（路径 4、守卫 9、真实 ACL/JNA 3、CLI 锁 1、迁移 1、恢复所有权 1、所有权 3） |
| 真实 ACL 集成 | 私有 LocalAppData 测试根 PASS；广 ACL TEMP 根被真实拒绝；junction 被检出 |
| 干净候选冒烟 | 程序放共享可写 `%TEMP%`、`LOCALAPPDATA` 指向私有测试根：退出码 0、error.log 0 字节、程序目录 0 数据文件、全部数据落在用户根 |
| 候选卫生 | data/backup/export/logs/temp/config/metadata 全空；无 *.db/*.csv/*.xlsx/*.log；33 个运行时 JAR |

## 4. 刻意保留的边界

- 不自动迁移旧库：`UNKNOWN_OWNER` 由 `migrate-legacy` 受控命令处理（见
  `LEGACY_DATA_MIGRATION_REPORT.md`）。
- 不修改任何 ACL、不添加 DENY：守卫只读校验，异常时失败关闭并提示修复。
- 不宣称完成真实双用户登录验收：两个沙箱标准账户密码不可用，本轮 BLOCKED。
