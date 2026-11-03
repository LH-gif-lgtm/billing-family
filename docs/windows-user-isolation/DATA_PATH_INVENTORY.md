# 数据路径清单 — Billing 2.1.0

- 日期：2026-11-03
- 性质：只读代码/路径审计；未修改任何文件。
- 代码基线：`909a2dc`
- 结论：**所有持久数据都锚定在“程序目录或 `data.dir`”下；没有按 Windows 用户强制隔离的路径。**

---

## 1. 路径解析总览

### 1.1 程序目录

- jpackage 运行时：`System.getProperty("jpackage.app-path")` 的父目录（`AppPaths.java:147-158`）。
- 开发期：当前工作目录。
- 程序目录只用于定位 `config`、`data`、`app`、`runtime` 等；没有安装器/注册表定位。

### 1.2 数据目录

解析顺序（`AppPaths.java:105-139`）：

1. `config/app.properties` 的 `data.dir`（非空且可写）；
2. `<程序目录>\data`（可写时）；
3. `%LOCALAPPDATA%\Billing\data`（回退）。

`anchor`：

- 自定义 `data.dir`：`anchor = dataDir`；
- 程序目录：`anchor = installDir`；
- 回退：`anchor = fallbackBase`（`%LOCALAPPDATA%\Billing`）。

备份、导出、日志都在 `anchor` 下，而不是固定用户目录。

### 1.3 配置目录

- `<程序目录>\config` 可写时用程序目录；
- 否则 `%LOCALAPPDATA%\Billing\config`。
- 配置文件：`config/app.properties`（`AppPaths.java:90-103`）。

## 2. 完整路径表

| # | 数据 | 默认路径 | 回退/自定义 | 含敏感数据 | 当前 ACL/隔离 | 代码证据 |
| --- | --- | --- | --- | --- | --- | --- |
| 1 | 程序目录 | `<安装目录>` | 无 | 否（但决定数据位置） | 可写时数据落在同目录 | `AppPaths.detectInstallDir()` |
| 2 | 配置目录 | `<程序目录>\config` | `%LOCALAPPDATA%\Billing\config` | 中（`data.dir` 可重定向） | 程序目录可写时继承其 ACL | `AppPaths.java:90-103` |
| 3 | 配置文件 | `<配置目录>\app.properties` | 同上 | 中 | 可被同目录写者修改 | `AppConfig`、`config/app.properties` |
| 4 | 数据目录 | `<程序目录>\data` | `data.dir` 或 `%LOCALAPPDATA%\Billing\data` | 高 | 程序目录可写时共享；LocalAppData 私有 | `AppPaths.java:105-139` |
| 5 | 主数据库 | `<数据目录>\billing.db` | 同上 | **高（全账本）** | 继承数据目录 ACL | `AppVersion.DATABASE_FILE_NAME` |
| 6 | WAL | `<数据目录>\billing.db-wal` | 同上 | **高（最近事务）** | 继承数据目录 ACL | `ConnectionManager.java:153` |
| 7 | SHM | `<数据目录>\billing.db-shm` | 同上 | 中（索引/共享内存元数据） | 继承数据目录 ACL | SQLite WAL |
| 8 | 回滚日志 | `<数据目录>\billing.db-journal` | 仅非 WAL/切换/恢复时可能出现 | 高（若存在） | 继承数据目录 ACL | SQLite |
| 9 | 单实例锁 | `<数据目录>\.billing.lock` | 同上 | 低（pid/时间） | 继承数据目录 ACL；运行中独占 | `SingleInstanceLock.java` |
| 10 | 恢复保留库 | `<数据目录>\billing.db.replaced_<时间戳>` | 同上 | **高（恢复前旧账本）** | 继承数据目录 ACL | `RestoreService.java:57,173-177` |
| 11 | 备份目录 | `<anchor>\backup` | 自定义 `data.dir` 时在其内 | **高** | 继承 anchor ACL | `AppPaths.java:134` |
| 12 | 备份文件 | `<备份目录>\backup_YYYY-MM-DD_HHMMSS_<TYPE>.db` | 同上 | **高** | 继承备份目录 ACL；文件名校验/真实路径校验仅用于选择 | `BackupService.java:56,149-160` |
| 13 | 导出目录 | `<anchor>\export` | 自定义 `data.dir` 时在其内 | **高（明文）** | 继承 anchor ACL | `AppPaths.java:135` |
| 14 | 账单导出 | `<导出目录>\账单_<时间戳>.csv/.xlsx` | 同上 | **高（明文金额/备注）** | 继承导出目录 ACL | `ExportService` |
| 15 | 报表导出 | `<导出目录>\报表_<时间戳>.csv/.xlsx` | 同上 | **高（明文汇总/明细）** | 继承导出目录 ACL | `ReportExportService` |
| 16 | 日志目录 | `<anchor>\logs` | 自定义 `data.dir` 时在其内 | 中（路径/操作/错误） | 继承 anchor ACL | `AppPaths.java:136` |
| 17 | 应用日志 | `<日志目录>\application.log` + 滚动 `.gz` | 同上 | 中 | 继承日志目录 ACL | `logback.xml` |
| 18 | 错误日志 | `<日志目录>\error.log` + 滚动 `.gz` | 同上 | 中（可能含异常上下文） | 继承日志目录 ACL | `logback.xml` |
| 19 | 审计日志 | `<日志目录>\audit.log` | 同上 | 中（操作/资源 ID） | 继承日志目录 ACL；DB 内 `audit_log` 为权威 | `Logging.audit()` |
| 20 | 写探针 | `<各目录>\.write-probe-*.tmp` | 临时创建后删除 | 否（空文件） | 继承目录 ACL | `AppPaths.java:178` |
| 21 | 备份探针 | `<备份目录>\.backup-probe-*.tmp` | 临时创建后删除 | 否（空文件） | 继承备份目录 ACL | `DbSnapshot.java:109` |
| 22 | 导入源文件 | 用户在 `FileChooser` 中选择 | 任意路径 | 高（用户选择的账单） | 只读；不复制到数据目录 | `ImportWizardDialog.java:352-357` |
| 23 | 打印/PDF | 系统打印对话框/用户选择 | 任意路径 | 高（报表内容） | 由用户/OS 控制，不在 Billing 数据目录内 | JavaFX `PrinterJob` |
| 24 | 更新/卸载 | 无更新器/卸载器 | 无 | — | 仅 app-image 便携目录，无注册表/ProgramData | 打包脚本/文档 |
| 25 | 注册表 | 无 | 无 | — | 未发现 `Preferences`/注册表写入 | 代码检索 |
| 26 | ProgramData | 无 | 无 | — | 未发现 | 代码检索 |
| 27 | 云同步/网络盘 | 无主动写入；`data.dir` 可指向 | 用户配置 | 高 | 仅警告，不阻断 | `AppPaths.detectSyncRisk` |
| 28 | 打包暂存 | `dist\_keep`（打包时） | 脚本临时 | **高（真实账本/备份）** | 打包后移回 `dist/Billing` | `tools/package/package.bat:93-120` |

## 3. 关键路径的创建/权限行为

### 3.1 创建

- `AppPaths.resolve()` 对 config/data/backup/export/logs 调用 `ensureWritableDir()`；后者 `Files.createDirectories()` 并写一个空 `.write-probe-*.tmp`，再删除（`AppPaths.java:176-184`）。
- 创建时不设置 owner、不设置 ACL、不禁用继承；新目录/文件继承父目录 DACL。
- 备份文件由 `DbSnapshot.create()` 在备份目录生成；恢复保留文件由 `Files.move()` 在数据目录生成。
- 导出文件由 `ExportService.uniqueFile()` 在导出目录生成；不覆盖已有文件。
- 日志由 Logback 在日志目录生成/滚动。

### 3.2 读取/校验

- 备份选择：`BackupService` 对候选文件做 `isSymbolicLink`、`isRegularFile(NOFOLLOW_LINKS)`、`toRealPath` 前缀比较、SHA-256 比较（`BackupService.java:149-160`）。
- 恢复回滚来源：`RestoreService` 要求真实路径父目录等于数据目录（`RestoreService.java:422-430`）。
- **数据目录本身没有** `toRealPath`/symlink/junction 检查；`collectEnvironmentWarnings()` 只检查网络/云同步和磁盘空间（`AppPaths.java:186-228`）。
- **数据库/备份没有** owner SID/ledger UUID 检查。

### 3.3 删除/替换

- 恢复：当前库改名为 `.replaced_<时间戳>`，删除 `billing.db-wal`/`billing.db-shm`，再把备份复制/移动为 `billing.db`（`RestoreService.java:173-177`）。
- 回滚：删除新库及侧车，把 `.replaced_` 移回。
- 备份清理：按保留策略删除旧备份；不删除用户手工备份。
- 没有卸载流程，因此没有“卸载时是否删除数据”的策略。

## 4. 路径逃逸/公共目录风险

| 风险 | 现状 |
| --- | --- |
| 程序目录在 `%TEMP%`、桌面、`D:\Billing`、`C:\Users\Public`、共享盘 | 数据/备份/导出/日志全部落在该目录；继承其 ACL |
| `data.dir` 指向公共/共享目录 | 接受；只对网络/云同步警告，不阻断 |
| `data.dir` 指向 UNC/网络盘 | 接受；警告 SQLite 损坏风险，但仍使用 |
| 数据根是 junction/symlink | 无检查；`ensureWritableDir` 会跟随 |
| 配置文件被其他用户修改 | 无校验；`data.dir` 可被重定向 |
| 备份/导出被其他用户读取 | 同目录 ACL 允许即可 |
| 打包把真实数据带入发布包 | `package.bat` 明确保留并搬回 |
| 临时目录泄露账本 | 只有空探针；未发现复制账本到 `%TEMP%` |
| 打印/PDF 到公共路径 | 用户通过系统对话框选择；Billing 不限制 |

## 5. 与“每用户路径”的对照

期望：

```
%LOCALAPPDATA%\Billing\
  data\billing.db
  data\billing.db-wal
  data\billing.db-shm
  backup\
  export\
  logs\
  config\app.properties
```

当前（程序目录可写时）：

```
<程序目录>\
  data\billing.db
  data\billing.db-wal
  data\billing.db-shm
  backup\
  export\
  logs\
  config\app.properties
```

当前（程序目录不可写时）：

```
%LOCALAPPDATA%\Billing\
  data\...
  backup\...
  export\...
  logs\...
  config\...
```

也就是说：**每用户路径是“回退”，不是“默认”**。这正是路径清单层面的核心不合规点。

## 6. 结论

- 没有发现 `ProgramData` 全局库、注册表、云同步、网络上传。
- 没有发现把账本内容写入临时目录的代码。
- 但所有持久数据都锚定在“程序目录或 `data.dir`”，并通过继承 ACL 获得权限；没有按 SID 强制到 `%LOCALAPPDATA%`。
- 在可写共享目录中，DB/WAL/SHM/备份/导出/日志/配置全部可被其他标准用户读取或修改。
- 打包脚本还会把 `dist/Billing` 中的真实数据保留进新包。

**路径隔离评级：FAIL。**
