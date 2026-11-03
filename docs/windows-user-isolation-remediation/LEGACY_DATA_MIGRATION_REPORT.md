# 历史数据迁移报告（V1.0）

- 日期：2026-11-03
- 结论：UNKNOWN_OWNER 不自动迁移；受控命令 `migrate-legacy` 已实现并端到端验证（复制、校验、写标记、源保留）。

---

## 1. 迁移原则

| 原则 | 实现 |
| --- | --- |
| 不自动认领 | STRICT 启动遇到无标记库 → `UnknownOwnerException`，在迁移/备份发生**之前**阻断 |
| 明确确认 | 命令需确认词 `迁移` |
| 归属验证 | 源文件 NTFS owner 必须等于当前 SID；owner/ACL/reparse 校验失败即拒绝 |
| 共享目录保护 | 源或源目录 ACL 含其他标准用户时命令拒绝，要求先由可信人员收紧权限——不提供绕过开关 |
| 复制而非移动 | 目标为副本；源文件原样保留 |
| 失败不留半截 | 任何失败删除目标副本与 WAL/SHM；源不受影响 |
| 不破坏数据 | 迁移后 `quick_check` 必须通过；SID/UUID/版本写入 `app_setting` |

## 2. 使用方式

```
java -cp "app/*" com.billing.cli.BillingCli migrate-legacy <源数据库> 迁移
```

- 目标固定为当前用户 `%LOCALAPPDATA%\Billing\data\billing.db`；目标已存在则拒绝（不覆盖）。
- 成功输出：源路径、新数据目录、owner SID、database UUID、数据库版本、体检摘要。
- GUI 启动检测到旧库且新库不存在时，阻断对话框给出该命令指引。

## 3. 端到端验证（`LegacyMigrationCliTest`）

1. 在私有测试根用旧语义创建数据库（schema v2、有数据结构）；
2. 删除 `security.*` 标记 → 构造真实 UNKNOWN_OWNER；
3. 以子进程运行 `migrate-legacy <源> 迁移`；
4. 断言：退出码 0、源文件仍在、目标 `billing.db` 存在；
5. 重新以 STRICT 打开目标：owner_sid == 当前真实 SID，database_uuid 非空。

结果：**PASS**。

## 4. 本机真实 dist 的处置

- `dist/Billing` 含真实账本/8 备份/7 日志，按任务纪律视为受保护资产：**未迁移、未复制、未修改、未删除**。
- 其工作区路径 ACL 含其他标准用户 Modify（沙箱环境所致），按第 1 节规则，
  对该源执行 `migrate-legacy` 会被正确拒绝——真实迁移应由用户在收紧源权限后进行，
  或把源复制到私有目录后再迁移。
- 正式发行前不得把 `dist/Billing` 直接压缩分发（见 `PACKAGE_HYGIENE_REPORT.md`）。

## 5. 未实现项（诚实声明）

- GUI 内迁移向导未实现（CLI 已可用并验证）。
- 跨 Windows 设备/跨用户的“导入他人账本”受控流程未实现；跨 SID 备份恢复当前一律拒绝。
- 迁移不校验源数据库业务级余额一致性之外的深度修复（沿用既有 `check` 体检）。
