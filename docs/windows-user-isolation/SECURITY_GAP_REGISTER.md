# 安全差距登记 — Billing 2.1.0 Windows 用户隔离

- 日期：2026-11-03
- 性质：只读审计登记；未修复、未改代码。
- 代码基线：`909a2dc`
- 总体：**FAIL**
- 说明：本文件的 P0/P1 是“Windows 用户隔离合规”的阻断级别，不等同于此前金额/隐私审计的 P0 定义。

---

## 1. 差距清单

### ISO-01 — 数据默认落在程序目录，而不是每用户 LocalAppData

- **级别**：P0（隔离合规阻断）
- **证据**：
  - `AppPaths.java:123-125`：`installDir/data` 可写时直接使用；
  - `AppPaths.java:127-131`：`%LOCALAPPDATA%` 只是不可写时的回退；
  - `config/app.properties:10`：注释明确“留空表示 `<程序目录>/data`”；
  - `docs/Billing_2.1.0_User_Manual.md:17`、`README.md:123` 同样把程序目录作为默认数据位置。
- **影响**：
  - 程序放在 `%TEMP%`、桌面、`D:\Billing`、`C:\Users\Public`、共享盘时，账本就在那里；
  - 两台 Windows 用户共用同一程序目录时，默认共用同一账本；
  - 与“一机一用户一账本”直接冲突。
- **修复要求**：
  - 主数据根固定为 `%LOCALAPPDATA%\Billing`；
  - 程序目录只读，不存放数据/备份/导出/日志/配置；
  - 如支持便携模式，必须显式选择，并仍写入当前用户目录或给出强警告。
- **验收**：
  - 在可写共享目录启动，DB 仍创建在 `%LOCALAPPDATA%\Billing\data`；
  - `%LOCALAPPDATA%\Billing` 不存在时自动创建；
  - 程序目录下不再出现 `billing.db`。

### ISO-02 — 数据/备份/导出/日志 ACL 未硬化，继承父目录权限

- **级别**：P0（隔离合规阻断）
- **证据**：
  - 候选 `data` ACL：`CodexSandboxUsers:(I)(OI)(CI)(M)`；
  - `data\billing.db`：`CodexSandboxUsers:(I)(M)`；
  - `dist\Billing\data`、`backup`、`logs` 同样继承；
  - `AreAccessRulesProtected=False`；
  - 代码没有 `icacls`/ACL API 调用，只 `Files.createDirectories()`（`AppPaths.java:176-184`）。
- **影响**：
  - `CodexSandboxUsers` 组内两个启用标准用户拥有 Modify；
  - 可读/复制/替换/删除 DB、备份、导出、日志；
  - 无 DENY 可阻止。
- **修复要求**：
  - 数据根禁用继承，只保留当前用户 SID、SYSTEM、Administrators 的 FullControl；
  - 不授予 Everyone/Users/Authenticated Users；
  - 不使用 DENY；
  - 启动时读取 DACL 并校验，异常则失败关闭。
- **验收**：
  - `icacls` 只显示当前用户/SYSTEM/Administrators；
  - 标准用户 B 的 `icacls` 有效访问不含读/写；
  - 实际双账户读取失败。

### ISO-03 — 没有 Windows SID / DB UUID 所有权标记，外来数据库可被直接打开

- **级别**：P0（隔离合规阻断）
- **证据**：
  - `app_setting` 表存在，但没有 `security.owner_sid` / `security.ledger_uuid`；
  - `schema_version`、`household.created_at` 可随 DB 复制；
  - 启动代码不读取 `Files.getOwner()`，不比较 SID；
  - 没有“旧库认领”逻辑。
- **影响**：
  - B 复制 A 的 `billing.db` 到自己目录后，Billing 正常打开；
  - B 恢复 A 的备份时，不检查备份属于谁；
  - 无法区分“我的账本”和“别人的账本”；
  - 只能靠 PIN 保护登录，但文件已被 B 持有。
- **修复要求**：
  - 首次初始化写入 `security.owner_sid`、`security.ledger_uuid`、`security.initialized_at`、`security.layout_version`；
  - 启动比对 SID；不匹配则阻断；
  - 旧库按文件 owner SID 认领；
  - 备份/恢复校验 owner/UUID。
- **验收**：
  - 把 A 的 DB 放入 B 的目录，B 启动被拒绝；
  - 旧库由 owner 认领成功，非 owner 被拒绝；
  - 备份跨用户恢复被拒绝。

### ISO-04 — 配置文件在程序目录，可被其他用户改写并重定向 `data.dir`

- **级别**：P1
- **证据**：
  - `AppPaths.java:90-103`：程序目录可写时配置在 `<程序目录>\config`；
  - `AppConfig` 直接读取 `data.dir`；
  - 配置无 owner/ACL/完整性校验；
  - 候选/发行 config 继承组 Modify。
- **影响**：
  - B 可把 A 的 `data.dir` 改到 B 可读目录；
  - A 下次启动把新账本写到 B 控制的位置；
  - B 也可通过配置制造启动失败/路径混乱。
- **修复要求**：
  - 配置固定在 `%LOCALAPPDATA%\Billing\config`；
  - 不读取程序目录配置（或仅在只读安装且 ACL 合规时读取）；
  - 配置写入前校验 owner/ACL；
  - `data.dir` 只允许当前用户目录，拒绝公共/共享/UNC。
- **验收**：
  - 其他用户无法修改配置；
  - 篡改 `data.dir` 被拒绝或忽略并告警。

### ISO-05 — 数据根没有 reparse point / junction / symlink 检查

- **级别**：P1
- **证据**：
  - `AppPaths.collectEnvironmentWarnings()` 只检查网络/云同步与磁盘空间（`AppPaths.java:186-228`）；
  - 没有 `Files.isSymbolicLink(dataDir)`、`toRealPath()` 比较、reparse 属性检查；
  - 备份/回滚来源有真实路径检查，但数据根没有。
- **影响**：
  - 有程序目录写权限的用户可把 `data` 替换为 junction，指向自己的目录或公共目录；
  - Billing 会跟随链接读写，不报错；
  - 备份/导出/日志也会落在链接目标。
- **修复要求**：
  - 启动时检查数据根及父级不是 reparse point；
  - 用 `toRealPath()` 验证真实路径仍在预期根下；
  - 发现链接时阻断，不自动修复。
- **验收**：
  - 构造 junction 数据目录，启动被拒绝；
  - 正常目录启动不受影响。

### ISO-06 — 备份/恢复没有 owner/SID 校验

- **级别**：P1
- **证据**：
  - `BackupService` 只校验文件名、symlink、真实路径、SHA（`BackupService.java:149-160`）；
  - `RestoreService` 只校验路径、完整性、schema、确认词（`RestoreService.java:414-438`）；
  - 没有 owner SID、ledger UUID、来源用户检查。
- **影响**：
  - B 可恢复 A 的备份，覆盖自己的账本或获取 A 的数据；
  - B 可把 A 的 DB 伪装成备份；
  - 跨机器迁移没有显式确认流程。
- **修复要求**：
  - 备份写入 owner SID/ledger UUID（sidecar 或记录）；
  - 恢复前校验；
  - 跨用户/跨机器恢复必须显式“导入他人账本”确认，复制而非覆盖；
  - 保留 `.replaced_` 回滚。
- **验收**：
  - 跨用户备份恢复被拒绝；
  - 同用户正常恢复成功；
  - 失败回滚仍有效。

### ISO-07 — 打包脚本把真实数据保留进发布目录

- **级别**：P1（发布卫生/数据泄露）
- **证据**：
  - `tools/package/package.bat:93-120`：`data/backup/config/export/logs` 移到 `dist/_keep`，jpackage 后移回；
  - 脚本明确打印“existing ledger found — it will be restored unchanged”；
  - 当前 `dist/Billing` 含 `billing.db`、8 个备份、7 个日志。
- **影响**：
  - 直接压缩 `dist/Billing` 分发会把真实账本/备份/日志带出；
  - 打包机上的用户数据进入发布物；
  - 与“发布包不得含用户数据”冲突。
- **修复要求**：
  - 打包使用干净 staging 目录；
  - 不把旧 `dist/Billing` 的数据搬入新包；
  - 发布前扫描并拒绝 `*.db`、`*.db-wal`、`*.db-shm`、`*.csv`、`*.xlsx`、`logs/*`、`config/app.properties`；
  - 用户数据迁移由应用内流程处理。
- **验收**：
  - 打包产物中无 DB/备份/导出/日志/配置；
  - 打包后 SHA 清单不含用户数据。

### ISO-08 — 单实例锁按数据目录，CLI 绕过锁，同一 SID 可多账本

- **级别**：P2
- **证据**：
  - `SingleInstanceLock` 锁 `<dataDir>\.billing.lock`（`SingleInstanceLock.java:39-59`）；
  - GUI 取锁（`Launcher.java:73-80`）；
  - `BillingCli.main()` 不取锁（`BillingCli.java:58-73`）；
  - 锁不含 SID。
- **影响**：
  - 同一 SID 使用不同数据目录可开多个实例/多个账本；
  - GUI 运行时 CLI `restore`/`seed-demo` 不受单实例锁保护，可能并发写/恢复（可能因文件锁失败，但风险未消除）；
  - 不同 SID 共享同一数据目录时，第二个被锁拒绝，但数据仍共享（不是隔离）。
- **修复要求**：
  - 数据目录按用户隔离后，锁自然按用户分离；
  - CLI 写命令获取同一把锁或独立写锁；
  - 不引入全局跨用户锁；
  - 如需“每用户唯一账本”，在启动时检查当前 SID 是否已有其他数据根。
- **验收**：
  - 同 SID 第二实例被拒绝；
  - CLI 写操作与 GUI 不并发；
  - 不同 SID 各自运行互不阻塞。

### ISO-09 — 导出/日志为明文，位于共享锚点，缺少敏感提示

- **级别**：P2
- **证据**：
  - 导出固定写 `paths.exportDir()`（`ImportExportController.java:235-240`、`ReportsController.java:308-310`）；
  - CSV/XLSX 明文；
  - 日志写 `paths.logDir()`（`logback.xml:15-16`）；
  - 导出前未发现“文件含敏感账目”的提示。
- **影响**：
  - 共享目录中其他用户可直接读金额/备注；
  - 用户可能把导出文件留在公共目录；
  - 日志泄露操作/路径信息。
- **修复要求**：
  - 默认导出到 `%LOCALAPPDATA%\Billing\export`；
  - 导出前提示敏感；
  - 用户选择公共目录时警告；
  - 日志避免金额/备注；
  - 可选：导出文件 ACL 仅当前用户。
- **验收**：
  - 默认导出路径在用户目录；
  - 公共目录导出有警告；
  - 其他标准用户无法读默认导出。

### ISO-10 — 没有旧布局到每用户布局的迁移

- **级别**：P2
- **证据**：
  - 没有迁移代码/文档；
  - `package.bat` 只保留旧数据，不迁移；
  - 当前默认仍是程序目录。
- **影响**：
  - 直接升级不会自动把旧账本移到 `%LOCALAPPDATA%`；
  - 用户可能认为“升级后隔离了”，实际仍在旧目录；
  - 多用户共享旧库时无法判断归属。
- **修复要求**：
  - 一次性复制+校验+保留旧库；
  - 写 owner/UUID/布局版本；
  - owner 不明确时停止自动迁移；
  - 失败保留旧库，不删除。
- **验收**：
  - 旧库迁移后 `check --full` 通过；
  - 旧库保留；
  - 双用户冲突场景被阻断。

### ISO-11 — 无安装器/卸载器/更新器，缺少卸载数据策略

- **级别**：P3
- **证据**：
  - 仅 jpackage app-image；
  - 无 MSI/安装向导/卸载器；
  - 文档说明“仅 app-image 便携目录”。
- **影响**：
  - 用户删除程序目录可能误删账本；
  - 没有“卸载时保留/删除数据”的标准流程；
  - 不符合企业软件的用户隔离预期（但不是当前核心阻断）。
- **修复要求**：
  - 明确“卸载不删除 `%LOCALAPPDATA%\Billing`”；
  - 或提供安装器并设置 per-user 安装/数据目录；
  - 文档写清备份/迁移步骤。
- **验收**：
  - 卸载/删除程序目录后数据仍在；
  - 重装可恢复。

### ISO-12 — 实际双标准用户测试 BLOCKED

- **级别**：P3（验证缺口，不是产品缺陷）
- **证据**：
  - `CodexSandboxOffline` / `CodexSandboxOnline` 密码未知；
  - 未重置密码、未创建新用户；
  - 未执行 B 登录读取 A 的 DB/备份/导出。
- **影响**：
  - 缺少“实际登录读取”的最终证据；
  - 但 ACL 授权已足以判定存在跨用户访问条件。
- **修复要求**：
  - 由用户提供可登录的测试账户，或授权创建一次性标准用户；
  - 在隔离副本上执行读取/复制/恢复/并发测试；
  - 测试后删除测试账户（如创建）。
- **验收**：
  - 双账户矩阵全部有实测结果；
  - 不再以 ACL 推断代替实测。

### ISO-13 — `%LOCALAPPDATA%` 回退路径本身未校验 ACL/owner

- **级别**：P2
- **证据**：
  - `defaultFallbackBase()` 只读环境变量（`AppPaths.java:160-167`）；
  - 回退目录创建后不校验 owner/DACL；
  - 只检查可写性。
- **影响**：
  - 若 `LOCALAPPDATA` 被重定向到共享目录/漫游配置，回退也不安全；
  - 企业环境可能把用户配置目录放在网络位置。
- **修复要求**：
  - 校验 `%LOCALAPPDATA%` 的真实路径、owner、ACL；
  - 拒绝网络/共享/非当前用户 owner；
  - 校验失败则阻断，不回退到 `user.home` 静默使用。
- **验收**：
  - 伪造 `LOCALAPPDATA` 指向共享目录，启动被拒绝；
  - 正常用户目录通过。

## 2. 非差距/正向发现

| 项目 | 证据 | 结论 |
| --- | --- | --- |
| 无 `ProgramData` 全局库 | 代码检索无 `ProgramData` | PASS |
| 无注册表写入 | 无 `Preferences`/注册表 API | PASS |
| 无全局跨用户锁 | 锁在 dataDir，无 `Global\` 命名对象 | PASS |
| 无 DENY ACE | `icacls` 未发现 DENY | PASS |
| 临时文件不含账本 | 只有空 `.write-probe-*`/`.backup-probe-*` | PASS |
| 备份文件路径校验 | symlink/真实路径/SHA（`BackupService.java:149-160`） | PASS（仅备份文件） |
| 恢复回滚 | `.replaced_` + 失败回滚 | PASS（功能层） |
| 内部权限模型 | 本轮未改代码；既有 970 测试与权限链 | PASS（未削弱） |
| 导出不覆盖已有文件 | `ExportService.uniqueFile` | PASS |

## 3. 修复优先级建议

1. **P0（必须先做）**：ISO-01 + ISO-02 + ISO-03。
   - 没有这三项，不能声称“一机一用户一账本”。
2. **P1（发布前）**：ISO-04、ISO-05、ISO-06、ISO-07。
   - 配置篡改、junction、跨用户恢复、打包泄露。
3. **P2（紧随其后）**：ISO-08、ISO-09、ISO-10、ISO-13。
   - 单实例/CLI、导出日志、迁移、LocalAppData 校验。
4. **P3（交付/验证）**：ISO-11、ISO-12。
   - 安装/卸载策略、双账户实测。

## 4. 结论

- 当前不是“某个小 bug”，而是**数据根与所有权模型**与目标基线不一致。
- 只改一个路径常量不够：还需要 ACL 校验、owner/SID 标记、启动守卫、备份恢复校验、迁移、打包卫生。
- 在上述 P0/P1 关闭前，不应把当前版本宣称为“Windows 用户隔离合规”，也不应把 `dist/Billing` 直接作为发布包分发。
