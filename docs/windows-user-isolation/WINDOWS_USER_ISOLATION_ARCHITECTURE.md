# Billing 2.1.0 — Windows 用户隔离架构合规审计

- 日期：2026-11-03
- 审计性质：只读审计。未修改产品源码、候选包、正式 `dist/Billing`、真实账本、数据库或配置。
- 代码基线：`909a2dc`（文档 HEAD `95a5e67`）
- 最终候选：`%TEMP%\Billing-2.1.0-Final-909a2dc\Billing`
- 正式 dist：`dist/Billing`（仍为 Phase 4 状态，未覆盖）
- 结论：**FAIL（架构不符合“一机一用户一账本”）**

---

## 1. 要求模型

本次合规基线要求：

1. 一个 Windows 用户 = 一个独立的 Billing 账本。
2. 账本由 NTFS ACL + Windows SID + Billing 内部权限三重保护。
3. 数据根目录必须位于该用户的 `%LOCALAPPDATA%\Billing`，不得默认落在程序目录、公共目录、`ProgramData` 或共享盘。
4. 启动时必须校验：当前 Windows SID、数据库所有权标记、数据路径、ACL、reparse point/junction、WAL/SHM 侧车文件、外来数据。
5. 同一 SID 只允许一个实例；不同 SID 可以各自运行；不得存在全局跨用户锁。
6. 现有 Billing 角色、FAMILY/PERSONAL/PRIVATE、TXN 授权、撤销、重新验证、会话、备份恢复能力不得被削弱。

## 2. 当前实现（事实）

### 2.1 数据目录解析顺序

`AppPaths.resolve()` 的实际顺序（`src/main/java/com/billing/app/AppPaths.java:105-139`）：

| 优先级 | 条件 | 数据目录 | 备份/导出/日志锚点 |
| --- | --- | --- | --- |
| 1 | `config/app.properties` 中 `data.dir` 非空且可写 | 该路径 | 该路径 |
| 2 | 程序目录下 `data` 可写 | `<程序目录>\data` | `<程序目录>` |
| 3 | 程序目录不可写 | `%LOCALAPPDATA%\Billing\data` | `%LOCALAPPDATA%\Billing` |

关键事实：

- 程序目录可写时，**默认数据目录是程序目录，不是 `%LOCALAPPDATA%`**。
- `%LOCALAPPDATA%\Billing` 只是“程序目录不可写”时的回退，不是主路径。
- 配置模板明确写着：`data.dir` 留空表示 `<程序目录>/data`（`config/app.properties:10`）。
- 用户手册也明确写着：数据默认保存在程序目录的 `data\billing.db`（`docs/Billing_2.1.0_User_Manual.md:17`）。
- README 同样把 `dist\Billing\data\billing.db` 作为默认数据位置（`README.md:123`）。

这意味着当前产品模型是 **“一个程序文件夹 = 一个账本”**，不是 **“一个 Windows 用户 = 一个账本”**。

### 2.2 路径回退与配置

- 回退基准：`%LOCALAPPDATA%\Billing`；取不到 `LOCALAPPDATA` 时退到 `user.home`（`AppPaths.java:160-167`）。
- 配置目录：程序目录下 `config` 可写时用 `<程序目录>\config`，否则用 `%LOCALAPPDATA%\Billing\config`（`AppPaths.java:90-103`）。
- `config/app.properties` 由程序自动生成；若已存在则直接读取，没有 ACL、所有者或完整性校验。
- `data.dir` 可以是任意绝对/相对路径；程序只做可写性探测，不做“是否属于当前用户”“是否公共目录”“ACL 是否只允许当前用户”的校验（`AppPaths.java:109-122`）。
- 只对网络共享/云同步目录给出警告（`AppPaths.java:186-228`），警告不是阻断。

### 2.3 身份与权限

- Billing 内部有 `ADMIN` / `MEMBER` / `GUEST`、`FAMILY` / `PERSONAL_SHARED` / `PRIVATE`、`resource_access`、`privacy_grant`、`AccessControlService`、`SecuritySession`、`AuthenticationService.requireRecentVerification`。
- 这些是**账本内部**授权，不是 Windows 用户隔离。
- 数据库中没有 Windows SID、数据库 UUID、初始化时间、所有者标记；`schema_version` 只有 schema 版本与迁移记录，`household.created_at` 只是创建时间，均可被复制。
- 启动时不读取 `Files.getOwner()`，不比较 Windows SID，不校验数据库是否属于当前用户。

### 2.4 单实例

- 锁文件：`<dataDir>\.billing.lock`。
- 获取方式：`FileChannel.tryLock()`（`src/main/java/com/billing/app/SingleInstanceLock.java:39-59`）。
- GUI 启动顺序：先解析路径，再开日志，再取锁，最后开数据库（`src/main/java/com/billing/Launcher.java:73-80`）。
- 锁的身份是“数据目录”，不是 Windows SID；锁文件内容只写 pid/时间，且运行中其他进程读不到。
- **CLI 不获取该锁**：`BillingCli.main()` 直接 `AppPaths.resolve()` 后执行 `check/backup/restore/seed-demo` 等命令（`src/main/java/com/billing/cli/BillingCli.java:58-73`）。因此 GUI 运行时 CLI 的写命令不受单实例锁保护，可能并发写/恢复（可能因文件锁失败，但风险未消除）。
- 不存在全局命名 mutex；不同数据目录之间不会互相阻塞。

### 2.5 文件系统安全

- 数据目录、备份目录、导出目录、日志目录都通过 `ensureWritableDir()` 创建；创建后继承父目录 ACL。
- 没有显式设置 owner，没有禁用 ACL 继承，没有移除 `Users` / `Authenticated Users` / `Everyone`，没有校验 ACL。
- 没有对数据根目录做 reparse point / junction / symlink 检查。
- 只在备份文件选择和恢复回滚来源上做了符号链接/真实路径校验（`src/main/java/com/billing/backup/BackupService.java:149-160`、`RestoreService.java:422-430`）；这些校验保护的是“备份文件不要越界”，不是“数据根目录属于当前用户”。
- SQLite 使用 WAL：`journal_mode=WAL`、`synchronous=FULL`、`busy_timeout=5000`（`src/main/java/com/billing/db/ConnectionManager.java:153-156`）。数据目录中会出现 `billing.db-wal`、`billing.db-shm`；恢复时删除这两个侧车文件（`RestoreService.java:173-177`）。
- 临时文件只有空探针：
  - `.write-probe-*.tmp`（`AppPaths.java:178`）
  - `.backup-probe-*.tmp`（`DbSnapshot.java:109`）
  未发现把账本内容写入临时目录的代码路径。

### 2.6 数据与发布形态

- 正式 `dist/Billing` 当前包含：
  - `data/billing.db`、`billing.db-wal`、`billing.db-shm`、`.billing.lock`
  - `backup/` 8 个备份文件
  - `logs/` 7 个日志文件
  - `config/app.properties`
- `tools/package/package.bat` 在重新打包时会把 `dist/Billing` 下的 `data`、`backup`、`config`、`export`、`logs` 移到 `dist/_keep`，jpackage 完成后**再移回新包**，并明确提示“existing ledger found — it will be restored unchanged”（`tools/package/package.bat:93-120`）。
- 这意味着：打包脚本把“构建产物”和“用户真实数据”放在同一个目录，且默认保留真实数据。若把 `dist/Billing` 直接压缩分发，账本、备份、日志会一起进入发布包。
- 没有安装器、没有卸载器、没有更新器；只有 jpackage app-image 便携目录。没有注册表写入，没有 `ProgramData` 写入，没有云同步。

## 3. 目标架构（建议）

以下为目标设计，本轮**未实施**。

### 3.1 每用户数据根

- 唯一主根：`%LOCALAPPDATA%\Billing`。
- 数据：`%LOCALAPPDATA%\Billing\data\billing.db`。
- 备份：`%LOCALAPPDATA%\Billing\backup`。
- 导出：`%LOCALAPPDATA%\Billing\export`。
- 日志：`%LOCALAPPDATA%\Billing\logs`。
- 配置：`%LOCALAPPDATA%\Billing\config\app.properties`。
- 程序目录只读，不存放任何账本、备份、导出、日志、配置。
- 不再支持“程序目录可写就写程序目录”的隐式行为；如需便携模式，必须显式选择，并仍将数据写入当前用户的 LocalAppData，或明确警告“此目录可能被其他用户读取”。

### 3.2 ACL 策略

- 数据根由当前用户创建，owner = 当前用户 SID。
- 禁用继承（`PROTECTED_DACL_SECURITY_INFORMATION`），只保留显式 ACE：
  - 当前用户 SID：FullControl，`(OI)(CI)`
  - `NT AUTHORITY\SYSTEM`（`S-1-5-18`）：FullControl，`(OI)(CI)`
  - `BUILTIN\Administrators`（`S-1-5-32-544`）：FullControl，`(OI)(CI)`
- 不授予 `Everyone`（`S-1-1-0`）、`Users`（`S-1-5-32-545`）、`Authenticated Users`（`S-1-5-11`）。
- **不使用 DENY ACE**。发现异常 ACL 时失败关闭（拒绝启动并给出修复指引），而不是用 DENY 去“压住”其他允许项。
- 启动时读取 DACL 并校验；任何非当前用户/SYSTEM/Administrators 的允许项（尤其是读/写/删除/改 ACL）都视为不合规。
- 备份文件、导出文件、日志文件继承同一策略；恢复/导入的外部文件单独校验。

### 3.3 所有权标记

优先使用现有 `app_setting` 表，避免 Schema V3：

| 键 | 内容 | 作用 |
| --- | --- | --- |
| `security.owner_sid` | 初始化时的 Windows 用户 SID | 检测跨用户复制/共用 |
| `security.ledger_uuid` | 首次初始化生成的 UUID | 区分不同账本，检测克隆/覆盖 |
| `security.initialized_at` | 首次初始化时间（UTC） | 取证与迁移判断 |
| `security.layout_version` | 数据布局版本 | 迁移状态 |

- 首次初始化时写入；之后每次启动比对当前 SID。
- 旧库没有标记时：
  1. 读取数据库文件的 NTFS owner；
  2. 若 owner 是当前用户，或 owner 是 Administrators 且当前进程以管理员运行，则允许“认领”并写入标记；
  3. 若 owner 是其他用户，拒绝启动，提示“此账本属于其他 Windows 用户”，不得静默接管；
  4. 若 owner 无法判定（例如 FAT32/exFAT、网络盘），拒绝启动或要求显式迁移确认。
- 迁移/导入其他用户的备份必须走显式“导入他人账本”流程：复制到当前用户目录、校验、写新标记、保留原文件，不得直接覆盖当前账本。

### 3.4 启动守卫

启动顺序建议：

1. 解析 `%LOCALAPPDATA%`，拒绝空值/相对路径。
2. 规范化数据根，要求其真实路径等于 `%LOCALAPPDATA%\Billing`（或显式配置的、已通过 ACL 校验的当前用户目录）。
3. 拒绝：`%PUBLIC%`、`%ProgramData%`、`C:\` 根、UNC 路径、网络盘、云同步目录、程序目录（除非只读安装且数据已重定向）。
4. 检查数据根及每一级父目录不是 reparse point/junction/symlink；用 `toRealPath()` 比较真实路径。
5. 读取 owner SID 与 DACL，执行 3.2 的校验。
6. 打开数据库前读取 `security.owner_sid`；缺失则按 3.3 的旧库认领规则处理；不匹配则阻断。
7. 检查 `billing.db-wal` / `billing.db-shm` 是否属于同一账本；发现外来侧车文件时阻断并提示。
8. 以上全部通过后才获取单实例锁、打开数据库。

### 3.5 单实例

- 锁文件放在每用户数据根：`%LOCALAPPDATA%\Billing\data\.billing.lock`。
- 锁的身份仍是数据目录；由于数据目录已按用户隔离，不同 SID 不会争用同一把锁。
- 同一 SID 的 GUI 只允许一个实例；不同 SID 可以各自运行。
- CLI 的写命令（至少 `restore`、`seed-demo`、`import-repair apply`、`legacy-access-repair apply`）必须获取同一把锁，或使用独立的“写操作锁”；只读 `check`/`stats`/`backups` 可以不取锁。
- 不需要全局跨用户 mutex；也不应引入 `Global\` 命名对象。

### 3.6 备份、恢复、导出、日志、临时

- 备份：只写入当前用户备份目录；备份记录增加 `owner_sid`、`ledger_uuid`（可放在 `backup_record` 或文件名旁的 sidecar，不改变 DB 格式）。
- 恢复：校验备份的 owner/ledger UUID；跨用户恢复必须显式确认；恢复前仍保留 `.replaced_` 回滚文件。
- 导出：默认写入当前用户导出目录；CSV/XLSX 是明文，导出前提示“文件包含敏感账目”；用户选择公共目录时给出明确警告。
- 日志：写入当前用户日志目录；避免记录金额、备注、完整账号等敏感内容（现有日志以路径/操作为主，仍建议审计）。
- 临时：继续使用空探针；不要把数据库内容复制到 `%TEMP%`。目前的探针实现可保留。

### 3.7 升级迁移

从旧布局迁移到每用户布局，必须一次性、可验证、可回滚：

1. 检测旧 `<程序目录>\data\billing.db`。
2. 复制到 `%LOCALAPPDATA%\Billing\data\billing.db`（不移动，保留旧文件）。
3. 对副本执行 `PRAGMA quick_check`、`foreign_key_check`、schema 版本校验、账户余额一致性校验。
4. 写入 `security.owner_sid` / `security.ledger_uuid` / `security.initialized_at`。
5. 将旧目录标记为只读备份，不再作为活动数据目录。
6. 如果旧库 owner 不是当前用户，或检测到多个 Windows 用户都可能使用过该目录，停止自动迁移，要求管理员显式选择归属。
7. 迁移失败时保留旧库与原路径，不删除任何文件。

### 3.8 打包与发布

- `package.bat` 应改为“干净 staging 目录”构建，禁止把 `data/backup/config/export/logs` 从旧 `dist/Billing` 搬入新包。
- 发布 zip 必须显式排除上述目录，并在打包后扫描确认没有 `billing.db`、`*.db`、`*.csv`、`*.xlsx`、日志、`app.properties`。
- 用户数据升级由应用内的迁移流程处理，不由打包脚本处理。

## 4. 差距总表

| 要求 | 当前 | 结论 |
| --- | --- | --- |
| 数据根在 `%LOCALAPPDATA%\Billing` | 程序目录优先，LocalAppData 仅回退 | FAIL |
| Windows SID 绑定 | 无 | FAIL |
| DB UUID / 初始化标记 | 无 | FAIL |
| ACL 显式硬化、无 DENY | 继承父目录 ACL，无校验 | FAIL |
| owner 校验 | 无 | FAIL |
| reparse/junction 检查 | 数据根无检查 | FAIL |
| 外来 DB/备份检测 | 无 | FAIL |
| 同 SID 单实例 | GUI 有锁；CLI 无锁 | PARTIAL |
| 不同 SID 各自运行 | 数据目录分离时可以；默认共享目录时不可以 | PARTIAL |
| 无全局跨用户锁 | 无全局锁 | PASS |
| 无 `ProgramData`/公共库 | 未发现 | PASS |
| 临时文件不泄露账本 | 只有空探针 | PASS |
| 内部权限模型保持 | 未改动 | PASS |
| 打包不带用户数据 | `package.bat` 会保留并搬回 | FAIL |

## 5. 结论

当前版本实现的是“**一个可写程序目录 = 一个账本**”，并在此基础上叠加 Billing 内部角色/PIN/隐私授权。它没有实现“**一个 Windows 用户 = 一个独立账本**”：

- 默认数据位置由程序目录可写性决定，而不是 Windows SID；
- 数据库没有 SID/UUID 所有权标记；
- 启动时不校验路径、ACL、owner、reparse point、侧车文件；
- 共享可写目录中的候选/发行目录，其数据、备份、导出、日志会继承其他标准用户的 Modify 权限；
- 打包脚本会把真实数据保留进发布目录。

因此本项架构合规评级为 **FAIL**。实际双账户登录读取测试因凭据不可用而 BLOCKED；但 ACL 授权与路径解析代码已足以判定“存在跨用户读取/修改条件”，不需要依赖尚未执行的双账户测试才能给出 FAIL。
