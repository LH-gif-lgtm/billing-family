# 多用户测试矩阵 — Billing 2.1.0

- 日期：2026-11-03
- 性质：只读审计 + 隔离副本路径测试；未修改产品代码、候选、正式 dist、真实账本。
- 账户：`DESKTOP-NCVDQNT\L.L`（A，当前用户）；`CodexSandboxOffline` / `CodexSandboxOnline`（B/C，本机标准用户）
- 结论：**FAIL（架构/ACL）；实际双账户登录读取 BLOCKED**

---

## 1. 测试环境

| 项目 | 值 |
| --- | --- |
| 候选 | `%TEMP%\Billing-2.1.0-Final-909a2dc\Billing` |
| 正式 dist | `dist/Billing`（Phase 4，未覆盖） |
| 当前用户 | `DESKTOP-NCVDQNT\L.L` |
| 对照标准用户 | `CodexSandboxOffline`、`CodexSandboxOnline` |
| 对照账户状态 | 两者 Enabled=True；Offline 最近登录 2026-11-01 10:27:27 |
| 对照账户密码 | 未知；本轮不重置、不猜测 |
| 测试副本 | `%TEMP%\Billing-Path-Audit\Billing` |
| 正式 dist 数据 | 存在 `billing.db`、WAL/SHM、8 个备份、7 个日志 |
| 候选数据 | `data/backup/export/logs/config` 为空 |

## 2. 测试矩阵

图例：

- **PASS**：本轮有直接证据，结果符合要求。
- **FAIL**：本轮有直接证据，结果不符合要求。
- **PARTIAL**：部分符合，存在条件/缺口。
- **BLOCKED**：需要另一 Windows 账户登录或系统变更，本轮无法执行。
- **NOT RUN**：本轮未执行，且没有足够代码证据下结论。

### A. 账本归属与路径

| ID | 测试 | 预期 | 实际 | 判定 |
| --- | --- | --- | --- | --- |
| M01 | A 在隔离副本首次启动，观察 DB 路径 | DB 在 `%LOCALAPPDATA%\Billing\data` | DB 建在 `<副本>\Billing\data\billing.db`；`%LOCALAPPDATA%\Billing` 不存在 | **FAIL** |
| M02 | 检查默认数据路径是否由 Windows SID 决定 | 是 | 由“程序目录是否可写”决定（`AppPaths.java:105-139`） | **FAIL** |
| M03 | 检查是否可用 `data.dir` 指向任意共享目录 | 应拒绝/阻断公共目录 | 任意路径可写即接受；只对网络/云同步警告 | **FAIL** |
| M04 | 检查数据根是否在 `%LOCALAPPDATA%` 下 | 是 | 程序目录优先；LocalAppData 仅回退 | **FAIL** |
| M05 | 检查 `%LOCALAPPDATA%\Billing` 是否存在 | 应存在 | 不存在 | **FAIL** |
| M06 | 检查 `ProgramData` / 公共目录硬编码 DB | 不应存在 | 未发现 `ProgramData` / `Public` 写入 | **PASS** |
| M07 | 检查数据根是否检查 reparse/junction | 应检查 | 无检查；当前样本 `Attributes=Directory`、无 LinkType | **FAIL** |

### B. ACL / SID / owner

| ID | 测试 | 预期 | 实际 | 判定 |
| --- | --- | --- | --- | --- |
| M08 | 数据目录 owner = 当前用户 | 是 | owner=`L.L`，但启动不校验 | **PARTIAL** |
| M09 | 数据目录 ACL 禁用继承 | 是 | `AreAccessRulesProtected=False`，继承父目录 | **FAIL** |
| M10 | ACL 只允许当前用户/SYSTEM/Administrators | 是 | `CodexSandboxUsers:(I)(OI)(CI)(M)` 额外存在 | **FAIL** |
| M11 | 不使用 DENY ACE | 是 | 未发现 DENY | **PASS** |
| M12 | 检查其他标准用户是否被授予读/写 | 不应授予 | 组内两个启用标准用户拥有 Modify | **FAIL** |
| M13 | 检查应用是否自己设置 ACL/owner | 应显式设置或校验 | 没有 `icacls`/ACL API 调用；仅创建目录 | **FAIL** |
| M14 | 检查 DB 文件 ACL | 应只允许当前用户/SYSTEM/Administrators | `CodexSandboxUsers:(I)(M)` | **FAIL** |

### C. 跨用户数据库访问

| ID | 测试 | 预期 | 实际 | 判定 |
| --- | --- | --- | --- | --- |
| M15 | B 登录后读取 A 的 `billing.db` | 应拒绝 | ACL 授予组 Modify；实际登录 **BLOCKED**（无密码） | **FAIL（ACL）/ BLOCKED（实测）** |
| M16 | B 复制 A 的 `billing.db` | 应拒绝 | ACL 允许读；实际复制 **BLOCKED** | **FAIL（ACL）/ BLOCKED（实测）** |
| M17 | B 替换/删除 A 的 `billing.db` | 应拒绝 | ACL 允许 Modify/Delete | **FAIL（ACL）** |
| M18 | B 将 A 的 DB 放入自己的数据目录并启动 | 应识别 SID 不匹配并拒绝 | 无 SID/UUID 标记；代码路径会正常打开 | **FAIL（代码）/ BLOCKED（实测）** |
| M19 | 启动时比对 `security.owner_sid` | 应存在 | 无该标记、无比对 | **FAIL** |
| M20 | 启动时比对数据库 UUID | 应存在 | 无 UUID | **FAIL** |
| M21 | 启动时检测外来 WAL/SHM | 应检测 | 无检测；恢复时删除侧车 | **FAIL** |
| M22 | 启动时检测数据库文件 owner | 应检测 | 不读取 owner | **FAIL** |

### D. 备份 / 导出 / 日志 / 配置

| ID | 测试 | 预期 | 实际 | 判定 |
| --- | --- | --- | --- | --- |
| M23 | B 读取 A 的备份 | 应拒绝 | `dist/Billing/backup` 8 个文件继承组 Modify；实际登录 BLOCKED | **FAIL（ACL）/ BLOCKED（实测）** |
| M24 | B 恢复 A 的备份 | 应拒绝 | `RestoreService` 只校验文件合法/路径/SHA，不校验 owner SID | **FAIL（代码）/ BLOCKED（实测）** |
| M25 | B 读取 A 的导出 CSV/XLSX | 应拒绝 | 导出目录与数据同锚点，继承同一 ACL；CSV/XLSX 明文 | **FAIL（ACL）** |
| M26 | B 读取 A 的日志 | 应拒绝 | `logs` 同锚点，7 个文件在 dist 中继承组 Modify | **FAIL（ACL）** |
| M27 | B 修改 A 的 `config/app.properties` | 应拒绝 | 配置在程序目录时可被组 Modify；`data.dir` 可被重定向 | **FAIL（ACL）** |
| M28 | 临时文件是否泄露账本内容 | 不应 | 只有 `.write-probe-*` / `.backup-probe-*` 空探针 | **PASS** |
| M29 | 导出/日志是否提示敏感 | 应提示 | 未发现导出前的敏感提示；日志按路径/操作记录 | **PARTIAL** |

### E. 单实例与并发

| ID | 测试 | 预期 | 实际 | 判定 |
| --- | --- | --- | --- | --- |
| M30 | 同一 SID、同一数据目录，第二个 GUI 实例 | 拒绝 | `SingleInstanceLock.tryLock()`；拿不到锁提示退出；本轮未重跑双开 GUI | **PARTIAL（代码路径）** |
| M31 | 同一 SID、不同数据目录，两个实例 | 应视为同一用户多账本并拒绝？ | 允许；锁按 dataDir，不按 SID | **FAIL** |
| M32 | 不同 SID、各自独立数据目录，同时运行 | 允许 | 无全局锁；理论上允许；实际双登录 BLOCKED | **PARTIAL（代码）/ BLOCKED（实测）** |
| M33 | 不同 SID、同一数据目录，同时运行 | 不允许共享账本 | 第二个被 `.billing.lock` 拒绝；但数据仍共享 | **PARTIAL** |
| M34 | 全局跨用户锁 | 不应存在 | 未发现全局 mutex/命名对象 | **PASS** |
| M35 | CLI 写操作与 GUI 并发 | 应被锁保护 | `BillingCli` 不获取单实例锁；`restore`/`seed-demo` 不受锁保护，可能并发写/恢复（未实测成功） | **FAIL** |

### F. 打包 / 升级 / 发布

| ID | 测试 | 预期 | 实际 | 判定 |
| --- | --- | --- | --- | --- |
| M36 | `package.bat` 是否把用户数据带入新包 | 不应 | `data/backup/config/export/logs` 移到 `_keep` 后移回新包 | **FAIL** |
| M37 | 正式 `dist/Billing` 是否含真实数据 | 发布目录不应含 | 含 `billing.db`、8 个备份、7 个日志 | **FAIL** |
| M38 | 是否有旧布局到每用户布局的迁移 | 应有 | 无 | **FAIL** |
| M39 | 升级是否可能丢失数据 | 应可验证/回滚 | 当前没有迁移；直接切换会“新目录空库”，旧库留在程序目录 | **FAIL** |
| M40 | 内部 Billing 权限是否保持 | 不得削弱 | 本审计未改代码；既有 970 测试与权限链证据仍在 | **PASS** |

## 3. 实际双账户测试记录

| 测试 | 状态 | 原因 |
| --- | --- | --- |
| 以 `CodexSandboxOffline` 登录 | **BLOCKED** | 密码未知；未重置 |
| 以 `CodexSandboxOnline` 登录 | **BLOCKED** | 密码未知；未重置 |
| B 读取 A 的 DB | **BLOCKED** | 无法登录 B |
| B 读取 A 的备份 | **BLOCKED** | 无法登录 B |
| B 读取 A 的导出 | **BLOCKED** | 无法登录 B |
| A/B 同时运行各自副本 | **BLOCKED** | 无法登录 B |
| A/B 同时运行同一副本 | **BLOCKED** | 无法登录 B |
| B 恢复 A 的备份 | **BLOCKED** | 无法登录 B |

未执行的原因不是“测试设计省略”，而是凭据不可用。本轮没有：

- 重置 `CodexSandboxOffline` / `CodexSandboxOnline` 密码；
- 创建新本地用户；
- 修改组策略/安全策略；
- 使用管理员权限绕过登录。

## 4. 统计

| 判定 | 数量 |
| --- | --- |
| PASS | 5（M06、M11、M28、M34、M40） |
| FAIL | 30 |
| PARTIAL | 5（M08、M29、M30、M32、M33） |
| BLOCKED（实测） | 8 类（§3 的 8 行；与 FAIL/PARTIAL 行重叠，不重复计数） |
| 总体 | **FAIL** |

> 注：同一行可能同时有“ACL FAIL / 实测 BLOCKED”，统计按主判定计入 FAIL，实测单列在 §3。

## 5. 解释

1. **ACL 证据足以判定 B/C 的访问能力。** NTFS 的允许 ACE 是实际授权；`CodexSandboxUsers` 含两个启用标准用户，且对候选/发行数据目录有 Modify。实际登录只是“再确认一次”，不是判定 FAIL 的必要条件。
2. **不能把 BLOCKED 写成 PASS。** 本轮没有真实双账户读取证据；报告必须保留这个缺口。
3. **也不能把 BLOCKED 当成“访问被阻止”。** 当前阻断来自“我们没登录”，不是来自 Billing 的隔离机制。
4. **在典型 Program Files 安装中，结果可能不同。** 标准用户通常不能写 Program Files，Billing 会回退到 `%LOCALAPPDATA%`，此时 ACL 私有；但这是环境偶然，不是产品保证。便携目录/可写目录是产品明确支持的形态，因此必须按最不利形态评估。
5. **内部权限不能替代文件隔离。** 即使 B 不知道 A 的 PIN，B 仍可复制 DB/备份/导出，进行离线分析或暴力尝试；内部角色/PIN 不是文件级加密。

## 6. 结论

- 架构/ACL：**FAIL**。
- 实际双账户登录读取：**BLOCKED**（凭据不可用）。
- 总体：**FAIL**；不能声称“已实现一机一用户一账本”，也不能声称“双账户隔离已实测通过”。
