# 用户数据所有权报告 — Billing 2.1.0

- 日期：2026-11-03
- 审计性质：只读。未查询真实账本内容，未修改数据库。
- 代码基线：`909a2dc`
- 结论：**FAIL（只有 NTFS 文件 owner，没有应用级所有权；任何可读该文件的用户都可以打开/复制/恢复）**

---

## 1. 当前存在的“所有权”事实

### 1.1 文件系统层

| 对象 | owner | ACL 继承 | 说明 |
| --- | --- | --- | --- |
| 候选根目录 | `DESKTOP-NCVDQNT\L.L` | 未保护（`AreAccessRulesProtected=False`） | 从 `%TEMP%` 继承 |
| 候选 `data` | `DESKTOP-NCVDQNT\L.L` | 未保护 | 从候选根继承 |
| 候选 `data\billing.db` | `DESKTOP-NCVDQNT\L.L` | 未保护 | 从 `data` 继承 |
| 正式 `dist\Billing` | `DESKTOP-NCVDQNT\L.L` | 未保护 | 从工作区根继承 |
| 正式 `dist\Billing\data` | `DESKTOP-NCVDQNT\L.L` | 未保护 | 从 `dist\Billing` 继承 |

NTFS owner 是“文件属于哪个账户”，不是“Billing 账本属于哪个用户”。它不会阻止：

- 同组/被授权用户读取、复制、替换、删除文件；
- 用户把 DB 复制到另一个目录后由另一个 Windows 用户打开；
- 另一个用户用备份恢复覆盖当前账本；
- 管理员取得所有权后访问。

### 1.2 数据库层

Schema 中与“身份/时间/版本”相关的对象：

| 对象 | 内容 | 能否作为所有权标记 |
| --- | --- | --- |
| `schema_version` | version、description、script_name、checksum、applied_at、app_version、execution_ms | 只能说明 schema 版本/迁移时间；可随 DB 复制 |
| `household` | id、name、created_at | 只是家庭名称与创建时间；可复制，不唯一 |
| `user_identity` | household_id、member_id、role、status、created_at、updated_at | 是 Billing 内部身份，不是 Windows SID |
| `app_setting` | key/value/value_type/updated_at/remark | 可扩展，当前没有 SID/UUID 键 |
| `credential` | identity_id、PIN/密码哈希、salt、迭代次数 | 保护登录，不保护文件；可离线尝试 |

**没有**：

- `security.owner_sid` 或等价的 Windows SID 字段；
- 数据库 UUID / ledger UUID；
- 明确的初始化时间标记（`household.created_at` 可被复制且非唯一）；
- 数据布局版本；
- 启动时的 owner/SID 比对。

### 1.3 启动时读取的所有权信息

`AppPaths` 只读取：

- `jpackage.app-path` 或当前工作目录（程序目录）；
- `LOCALAPPDATA` 环境变量；
- `config/app.properties` 的 `data.dir` / `log.level`；
- 目录可写性、磁盘空间、网络/云同步路径。

不读取：

- `Files.getOwner(dataDir)`；
- DACL；
- 当前 Windows SID；
- 数据库中的 owner 标记；
- 文件是否来自其他用户/机器。

因此，当前“所有权”实际上只由**文件放在哪个文件夹**决定，而不是由 Windows 用户 SID 决定。

## 2. 典型越权/误用场景

### 场景 A：同一台电脑，两个标准用户，程序在共享可写目录

1. A 把 `Billing` 解压到 `C:\Users\Public\Billing` 或 `D:\Billing`（可写）。
2. A 启动，Billing 在 `D:\Billing\data\billing.db` 建库。
3. B 登录 Windows，直接打开 `D:\Billing\data\billing.db`，或复制走。
4. B 也可以启动同一份 `Billing.exe`；如果 A 没运行，B 直接使用 A 的账本；如果 A 在运行，B 被 `.billing.lock` 拒绝（但文件仍可复制）。

**当前结果：B 可以读取/复制/替换 A 的账本；应用不会检测 SID 不匹配。**

### 场景 B：B 把 A 的 DB 复制到自己的数据目录

1. B 从共享目录复制 `billing.db` 到 `%LOCALAPPDATA%\Billing\data\billing.db`。
2. B 启动 Billing。
3. 当前代码只检查文件是否存在、schema 版本、完整性；不检查 owner SID / ledger UUID。
4. B 看到 A 的登录界面；若 B 不知道 A 的 PIN，不能直接进入业务界面，但已经取得完整数据库文件，可离线分析/暴力尝试；若 A 的 PIN 较弱，风险更高。

**当前结果：应用接受外来 DB；没有“这不是你的账本”的阻断。**

### 场景 C：B 用 A 的备份恢复

1. B 在共享 `backup` 目录看到 `backup_*.db`。
2. B 在自己的 Billing 中执行恢复，选择 A 的备份。
3. 当前 `RestoreService` 只校验备份文件合法性、路径、SHA/完整性；不校验备份 owner/SID。
4. 恢复会用 A 的账本替换 B 的账本；B 可能丢失自己的数据，也可能获得 A 的数据文件。

**当前结果：跨用户恢复没有被阻止。**

### 场景 D：B 修改 A 的配置

1. 程序目录可写时，配置在 `<程序目录>\config\app.properties`。
2. B 修改 `data.dir = B 可读的某个目录`，或指向 B 自己的目录。
3. A 下次启动，Billing 信任该配置，把数据写到 B 指定的位置。
4. B 可读取/控制 A 的新数据目录。

**当前结果：配置没有 owner/ACL/完整性校验；`data.dir` 是任意路径。**

### 场景 E：打包/分发把真实账本带出

1. `dist/Billing` 中有真实 `billing.db`、备份、日志。
2. 运行 `tools/package/package.bat` 重新打包；脚本把 `data/backup/config/export/logs` 移到 `_keep`，jpackage 完成后再移回新包。
3. 如果直接把 `dist/Billing` 压缩发给别人，账本、备份、日志一起发出。

**当前结果：发布脚本没有隔离“构建产物”和“用户数据”。**

## 3. 目标所有权模型

### 3.1 标记内容

建议在现有 `app_setting` 表中增加（无需 Schema V3）：

| 键 | 示例 | 说明 |
| --- | --- | --- |
| `security.owner_sid` | `S-1-5-21-...-1001` | 首次初始化时的 Windows 用户 SID |
| `security.ledger_uuid` | `550e8400-e29b-41d4-a716-446655440000` | 首次初始化生成的 UUID |
| `security.initialized_at` | `2026-11-03T12:34:56Z` | 首次初始化时间 |
| `security.layout_version` | `2` | 数据布局/迁移版本 |

这些键不参与业务查询，不在普通设置页展示；只由启动守卫和迁移流程读写。

### 3.2 首次初始化

1. 在 `%LOCALAPPDATA%\Billing\data` 创建新库。
2. 读取当前 Windows 用户 SID（例如 JDK `NTSystem.getUserSID()`，或 Windows API `GetTokenInformation(TokenUser)`）。
3. 生成 UUID。
4. 在同一事务中写入四个 `app_setting` 键。
5. 如果写入失败，删除新建库并报错，不留下“无标记的账本”。

### 3.3 旧库认领

旧版本数据库没有标记。首次用新版本打开时：

1. 读取 DB 文件 owner（`Files.getOwner` / Windows security API）。
2. 读取当前用户 SID。
3. 若 owner SID == 当前 SID：允许认领，写入标记。
4. 若 owner 是 `BUILTIN\Administrators` 且当前进程以管理员运行：允许认领，但记录审计日志。
5. 若 owner 是其他用户：**拒绝启动**，提示“此账本属于其他 Windows 用户”，给出复制/迁移/管理员处理指引。
6. 若 owner 无法判定（FAT32/exFAT/网络盘/无 security descriptor）：拒绝自动认领，要求显式迁移。
7. 认领前必须确认数据目录 ACL 只允许当前用户/SYSTEM/Administrators；否则先修复 ACL 或拒绝。

### 3.4 启动比对

每次启动：

1. 读取 `security.owner_sid`。
2. 与当前 SID 比较。
3. 不一致：阻断启动，不打开数据库，不自动“修复”标记。
4. 一致：继续检查 `ledger_uuid` 是否与备份记录/最近备份一致（可选）。
5. 标记缺失：走 3.3 的旧库认领。
6. 标记格式非法：阻断，提示数据库可能被篡改/损坏。

### 3.5 备份与恢复

- 备份文件名可保持现状；在 `backup_record` 中增加 owner SID/ledger UUID 字段需要 Schema 变更，建议先不改表，改为在备份同目录写一个 sidecar `.meta`（JSON），或把 owner/UUID 写入备份文件名之外的独立索引文件。
- 恢复前校验：
  - 备份文件的 NTFS owner；
  - sidecar 中的 owner SID/ledger UUID（如果存在）；
  - 当前账本标记。
- 跨用户/跨机器恢复：必须显式“导入他人账本”确认，复制而非覆盖，保留原账本。
- 恢复失败仍按现有 `.replaced_` 机制回滚。

### 3.6 导出与日志

- 导出 CSV/XLSX 是明文；文件 owner 为当前用户，但内容可被复制。
- 默认导出到 `%LOCALAPPDATA%\Billing\export`；用户选择公共目录时提示“此文件包含敏感账目，可能被其他用户读取”。
- 日志默认在 `%LOCALAPPDATA%\Billing\logs`；避免记录金额/备注等敏感内容。

## 4. 兼容性与迁移

### 4.1 不破坏现有数据

可行，但需要一次性迁移：

1. 旧数据在 `<程序目录>\data`（当前默认）。
2. 新版本启动时检测旧路径。
3. 复制（不是移动）到 `%LOCALAPPDATA%\Billing\data`。
4. 对副本做 `quick_check`、`foreign_key_check`、schema 版本、余额一致性校验。
5. 写入 owner SID/UUID/时间/布局版本。
6. 旧目录保留为只读备份；不删除。
7. 失败则不切换，继续使用旧路径（但明确提示“未完成隔离迁移”）。

### 4.2 多用户共享旧库的冲突

如果旧 `<程序目录>\data\billing.db` 被多个 Windows 用户使用过：

- 文件 owner 只能指向一个账户；
- 无法从 DB 内部判断“这是谁的账本”；
- 自动迁移可能把账本判给第一个启动迁移的用户。

因此必须：

- 迁移前检测数据目录 ACL 是否包含其他标准用户；
- 若包含，停止自动迁移，要求管理员/用户显式选择归属；
- 或提供“复制一份给当前用户，原库保留”的保守策略，但这会产生两个账本，必须让用户明确知道。

### 4.3 升级结论

- **技术上可行**：使用 `app_setting` 不需要 Schema V3；旧库可通过 owner 认领。
- **当前版本未实现**：没有标记、没有迁移、没有 ACL/owner 校验。
- **不能承诺“无数据损失”**：迁移需要复制+校验+保留原文件；如果旧库 owner 不明确，自动迁移有归属风险。
- **不能把“升级后仍能打开”当成“隔离完成”**：必须验证新路径、ACL、owner、标记、备份恢复全链。

## 5. 结论

| 项目 | 结果 |
| --- | --- |
| NTFS 文件 owner | 存在（L.L） |
| 应用级 owner SID | 不存在 |
| 数据库 UUID | 不存在 |
| 初始化时间标记 | 只有可复制的 `household.created_at` / `schema_version.applied_at` |
| 启动 SID 比对 | 不存在 |
| 旧库认领 | 不存在 |
| 跨用户 DB 拒绝 | 不存在 |
| 跨用户备份恢复拒绝 | 不存在 |
| 迁移方案 | 可设计，未实现 |

**评级：FAIL。** 当前只能依赖“文件放在哪个目录 + 操作系统 ACL”来间接决定所有权；应用本身不识别“这个账本属于哪个 Windows 用户”。
