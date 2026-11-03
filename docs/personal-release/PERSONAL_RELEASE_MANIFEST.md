# 个人版发行清单（PERSONAL RELEASE MANIFEST）

- 日期：2026-11-04
- 发行目录：`release-personal/Billing/`（独立目录；旧 `dist/Billing` 未触碰）

---

## 1. 关键哈希

| 文件 | SHA-256 |
| --- | --- |
| `Billing.exe` | `0bb30c472bf8db9820c1c17515f22c9da354f07d76228af210a322505efeaf91` |
| `app/billing.jar` | `124fb674a050c69525355017e42b51820b33f164a7af784eb7d4b7527ee2cb8c` |
| 完整清单 | `SHA256SUMS.txt`（187 项；`sha256sum -c` 全部 OK，release-personal 副本复验通过） |

## 2. 目录结构（发行物内容）

```
release-personal/Billing/
├── Billing.exe          jpackage app-image 启动器（自带运行时）
├── app/                 billing.jar + 33 个运行时依赖（含 jna/jna-platform 5.17.0）
├── runtime/             jlink 裁剪运行时（无 java.net.http，保持离线）
├── data\                空（账本将建立在 %LOCALAPPDATA%\Billing\data）
├── backup\  export\  logs\  temp\  config\  metadata\   全部为空
└── SHA256SUMS.txt
```

## 3. 卫生声明

- 不含：真实账本、任何 *.db/*.db-wal/*.db-shm、备份、CSV/XLSX、日志、app.properties、
  测试数据库、源码、测试依赖（junit/opentest4j/apiguardian 为 0）；
- 版本：2.1.0（`billing-version.properties`，与 jar manifest 一致）；
- 构建命令：`tools\package\package.bat`（第 7 步卫生门禁通过后才产出）。

## 4. 运行前提

- Windows 10/11 x64；无需 JDK/网络/安装器；
- 双击 `Billing.exe`；数据自动建立在当前 Windows 用户的
  `%LOCALAPPDATA%\Billing\data\billing.db`；
- 首次启动设置 PIN（验收环境已设 `246810`，用户可自行修改）。

## 5. 与旧版共存

- 旧 `dist/Billing`（含家庭真实账本与 8 个备份）保持原样，可继续用旧 exe 打开
  旧布局数据；
- 新个人版与旧 dist 数据互不可见（新库在用户根，所有权标记绑定当前 SID）；
- 若日后需要把家庭账本迁入个人版，使用受控迁移：
  `java -cp "app/*" com.billing.cli.BillingCli migrate-legacy <旧数据库> 迁移`
  （要求源 owner/ACL 安全；详见 `LEGACY_DATA_MIGRATION_REPORT.md`）。
