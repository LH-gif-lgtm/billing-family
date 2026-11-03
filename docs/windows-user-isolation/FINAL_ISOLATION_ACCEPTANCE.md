# 最终隔离验收 — Billing 2.1.0 Windows 用户隔离

- 日期：2026-11-03
- 审计性质：只读。未修改产品代码、候选、正式 dist、真实账本、数据库、ACL 或系统账户。
- 代码基线：`909a2dc`；文档 HEAD `95a5e67`
- 最终评级：**FAIL**
- 实际双账户读取测试：**BLOCKED**（测试账户密码不可用；未重置密码）

---

## 1. 最终结论

**当前版本没有实现“一机一用户一账本”。**

当前实现是：

> 一个可写的程序目录 = 一个账本；账本内部再用 Billing 的 PIN/角色/FAMILY/PERSONAL/PRIVATE/TXN 授权做二次保护。

它不是：

> 一个 Windows 用户 = 一个由 NTFS ACL + Windows SID + Billing 内部权限共同保护的独立账本。

关键事实：

1. 数据默认在 `<程序目录>\data`，`%LOCALAPPDATA%\Billing` 只是回退（`AppPaths.java:105-139`）。
2. 数据目录 ACL 未硬化，继承父目录；候选和 `dist` 数据目录对 `CodexSandboxUsers` 授予 Modify，该组含两个启用的标准用户。
3. 数据库没有 Windows SID / DB UUID / 所有权标记；启动不校验 owner/SID/ACL/reparse/侧车文件。
4. 备份、导出、日志、配置与数据同锚点，继承同一 ACL；导出的 CSV/XLSX 是明文。
5. 打包脚本会把 `dist/Billing` 的真实数据/备份/日志搬回新包；当前 `dist/Billing` 就含真实 `billing.db`、8 个备份、7 个日志。
6. 实际双账户登录读取测试未执行（BLOCKED），但 ACL 允许项已足以判定“存在跨用户读取/修改条件”。

## 2. A–G 逐项回答

### A. 当前版本是否已实现一机一用户一账本？

**否。**

- 数据根由“程序目录是否可写”决定，不由 Windows SID 决定。
- `%LOCALAPPDATA%\Billing` 是回退，不是默认。
- 没有 SID/UUID 标记，无法判断账本属于哪个 Windows 用户。
- 同一程序目录可被多个 Windows 用户共用；默认就是同一账本。

### B. 不同 Windows 标准用户能否访问彼此数据库？

**能（按当前 ACL 授权）；实际登录读取 BLOCKED。**

- 候选 `data`：`CodexSandboxUsers:(I)(OI)(CI)(M)`。
- 候选 `data\billing.db`：`CodexSandboxUsers:(I)(M)`。
- `CodexSandboxUsers` 含 `CodexSandboxOffline`、`CodexSandboxOnline`，二者 Enabled=True；Offline 有近期登录记录。
- 没有 DENY ACE；没有 ACL 校验；没有 SID 标记。
- 因此 B 在 NTFS 层面可读/复制/替换/删除 A 的 DB。
- 实际 B 登录读取未执行：密码未知，未重置。**不能写成“已实测读取成功”，也不能写成“访问被阻止”。**

补充：如果程序安装在 `C:\Program Files`，标准用户通常不能写程序目录，Billing 会回退到 `%LOCALAPPDATA%\Billing`，此时 ACL 私有。但这是环境偶然，不是产品保证；便携目录/可写目录是产品明确支持的形态。

### C. 不同 Windows 标准用户能否访问彼此备份和导出？

**能（在共享锚点/共享 ACL 下）；实际登录读取 BLOCKED。**

- 备份：`<anchor>\backup`；`dist/Billing/backup` 有 8 个 `backup_*.db`，继承组 Modify。
- 导出：`<anchor>\export`；CSV/XLSX 明文，继承同一 ACL。
- 日志：`<anchor>\logs`；`dist` 有 7 个日志文件，继承同一 ACL。
- 恢复：`RestoreService` 不校验备份 owner SID；B 可选择 A 的备份恢复。
- 实际 B 登录读取/恢复未执行（BLOCKED）。

### D. 不同用户能否同时运行各自 Billing？

**分情况：**

- **各自独立数据目录**：可以。锁是 `<dataDir>\.billing.lock`，不是全局锁；不同 dataDir 互不阻塞。
- **同一程序目录/同一默认数据目录**：不可以同时运行。第二个实例拿不到锁，会提示“已有实例在运行”后退出；但这不是隔离，因为二者本来就在共用同一账本。
- **同一 SID、不同数据目录**：可以开多个实例/多个账本；没有“每用户唯一账本”的检查。
- **CLI**：不获取 GUI 单实例锁；GUI 运行时 CLI 的 `restore`、`seed-demo` 等写命令不受锁保护，可能并发写/恢复（可能因文件锁失败，但风险未消除）。
- 实际双账户同时运行：BLOCKED（无法登录 B）。

### E. 数据是否可能意外进入公共目录？

**是，可能。**

- 程序目录可写时，数据/备份/导出/日志/配置全部落在程序目录。
- 程序目录可能是 `%TEMP%`、桌面、`D:\Billing`、`C:\Users\Public`、共享盘。
- `data.dir` 可指向任意路径；只对网络/云同步警告，不阻断公共目录。
- 用户手册明确写“数据默认保存在程序目录”；README 让用户把整个 `data\billing.db` 拷走。
- 打包脚本会把真实数据保留进 `dist/Billing`；直接压缩分发即泄露。
- 临时文件本身只有空探针，未发现账本内容进入 `%TEMP%`。

### F. 现有代码需要修改多少？

**中等规模，不是改一个常量。**

必须改：

| 区域 | 工作 |
| --- | --- |
| 路径解析 | `AppPaths` 改为 `%LOCALAPPDATA%\Billing` 主根；程序目录只读；拒绝公共/共享/UNC；配置移到用户目录 |
| Windows 安全适配 | 新增 owner SID / DACL 读取与校验；ACL 硬化（禁用继承，仅当前用户/SYSTEM/Administrators，无 DENY） |
| 所有权标记 | `app_setting` 增加 owner SID / ledger UUID / 初始化时间 / 布局版本；旧库认领 |
| 启动守卫 | SID 比对、路径、reparse/junction、侧车文件、外来数据；失败关闭 |
| 单实例/CLI | 锁按用户数据根；CLI 写命令取锁 |
| 备份/恢复 | 校验备份 owner/UUID；跨用户恢复显式确认；保留 `.replaced_` |
| 导出/日志 | 默认用户目录；敏感提示；避免日志金额/备注 |
| 迁移 | 旧 `<程序目录>\data` → `%LOCALAPPDATA%\Billing\data`，复制+校验+保留旧库 |
| 打包 | `package.bat` 干净 staging；发布前扫描无 DB/备份/导出/日志/配置 |
| 测试 | 路径/ACL/SID/USB/迁移/双账户/并发/恢复隔离 |

粗略估算（不是承诺）：

- 生产代码：约 10–15 个文件，800–1500 行量级（含新增 Windows 安全适配器/守卫，不含测试）；
- 新增 Windows 安全适配器/守卫：约 250–400 行；
- 迁移与测试：约 300–600 行；
- 不需要 Schema V3（用现有 `app_setting` 可存标记）；
- 需要一次真实双账户验收和一次全量回归。

### G. 是否可以在不破坏现有数据的前提下完成升级？

**可以设计实现，但当前版本没有实现，不能直接承诺“升级不丢数据”。**

可行的迁移：

1. 检测旧 `<程序目录>\data\billing.db`；
2. 复制（不是移动）到 `%LOCALAPPDATA%\Billing\data`；
3. 对副本做 `quick_check`、`foreign_key_check`、schema 版本、余额一致性校验；
4. 写入 owner SID/UUID/初始化时间；
5. 旧目录保留为只读备份，不删除；
6. 失败则保留旧库、继续旧路径，并明确提示“未完成隔离迁移”。

风险：

- 旧库 owner 只能指向一个 Windows 账户；多用户共用过的旧库无法自动判断归属；
- 若旧目录 ACL 含其他标准用户，必须先让管理员/用户显式选择归属；
- 直接切换而只改路径会创建“空的新库”，用户会以为数据丢了（旧库还在程序目录，但界面看不到）。
- 因此：**技术上可行，但必须做迁移 + 冲突处理 + 回滚；当前版本未实现，不能把“能打开旧库”当成“升级完成”。**

## 3. 验收清单

| 验收项 | 结果 |
| --- | --- |
| 数据根在 `%LOCALAPPDATA%\Billing` | FAIL |
| 程序目录不含账本/备份/导出/日志/配置 | FAIL |
| 数据目录 owner = 当前 Windows SID | PARTIAL（owner 是 L.L，但无校验） |
| 启动校验 SID | FAIL |
| 启动校验 DB UUID/初始化标记 | FAIL |
| 启动校验 ACL | FAIL |
| ACL 禁用继承、仅当前用户/SYSTEM/Administrators | FAIL |
| 不使用 DENY ACE | PASS |
| 拒绝公共/共享/UNC 数据目录 | FAIL |
| 拒绝 reparse/junction 数据根 | FAIL |
| 拒绝外来 DB/侧车文件 | FAIL |
| 备份/导出/日志按用户隔离 | FAIL |
| 备份/恢复校验 owner | FAIL |
| 同 SID 单实例 | PARTIAL（GUI 有锁；CLI 无锁；本轮未重跑双开 GUI） |
| 不同 SID 各自运行 | PARTIAL（代码允许；实测 BLOCKED） |
| 无全局跨用户锁 | PASS |
| 无 `ProgramData`/注册表/云同步 | PASS |
| 临时文件不泄露账本 | PASS |
| 内部角色/隐私/TXN 授权未削弱 | PASS（本轮未改代码；既有 970 测试） |
| 旧布局迁移 | FAIL（未实现） |
| 打包不带用户数据 | FAIL |
| 实际双账户读取测试 | BLOCKED |
| 实际双账户并发测试 | BLOCKED |
| 实际跨用户恢复测试 | BLOCKED |

## 4. 评级说明

按本次任务定义：

- **PASS**：真实双用户隔离全部通过；
- **PARTIAL**：架构基础具备，但真实 Windows 验证不完整；
- **FAIL**：存在跨用户数据库/备份/隐私泄露。

本轮为 **FAIL**，原因不是“测试没做完”，而是：

- 架构本身不是每用户隔离（数据根由程序目录决定）；
- ACL 明确把数据/备份/导出/日志的 Modify 授予两个启用的标准用户；
- 没有 SID/UUID/ACL/owner 启动校验；
- 打包会把真实数据带入发布目录。

实际双账户读取测试 BLOCKED 是**证据缺口**，不是“访问被阻止”。即使补测，按当前 ACL 预期会读到；补测只是确认，不改变架构判定。

## 5. 发布影响

- 不得对外宣称“Billing 2.1.0 已实现 Windows 用户隔离/一机一用户一账本”。
- 不得把当前 `dist/Billing` 直接压缩作为发布包：其中含真实 `billing.db`、8 个备份、7 个日志。
- 不得把“PIN/角色/PRIVATE”宣传为“跨 Windows 用户隔离”；它们只保护账本内部。
- 本轮**未**执行：正式发布、覆盖 `dist/Billing`、打 Tag、Push、修改候选、修改真实账本、删除备份。
- 若用户仍要分发当前版本，必须明确标注：
  - 这是“便携单账本”形态；
  - 同一程序目录/同一数据目录会被同一台机器的多个 Windows 用户共用；
  - 每个 Windows 用户应使用独立程序副本/独立数据目录，或等待隔离修复版；
  - 不要把 `dist/Billing` 连同数据一起分发。

## 6. 转为 PASS 的最低条件

1. **P0**：数据根固定 `%LOCALAPPDATA%\Billing`；ACL 硬化；SID/UUID 所有权标记 + 启动阻断。
2. **P1**：配置移到用户目录；reparse/junction 检查；备份/恢复 owner 校验；打包干净 staging。
3. **P2**：CLI 写锁；导出/日志敏感提示；旧布局迁移；`LOCALAPPDATA` ACL 校验。
4. **验证**：用两个可登录的标准用户完成：
   - A 建账本，B 不能读/复制/替换 A 的 DB；
   - B 不能读/恢复 A 的备份；
   - B 不能读 A 的导出/日志；
   - A/B 各自独立目录可同时运行；
   - 同一目录第二实例被拒绝；
   - 旧库迁移后 `check --full` 通过且旧库保留；
   - 打包产物无用户数据。
5. 重新出具本目录七份文档，全部以本轮实测证据为准，不复制历史 PASS。

## 7. 证据索引

| 证据 | 位置/结果 |
| --- | --- |
| 代码基线 | `95a5e67`（代码 `909a2dc`） |
| 候选 | `%TEMP%\Billing-2.1.0-Final-909a2dc\Billing`；187 文件、31 JAR、186 SHA 全 OK |
| 候选 JAR | `fff521697b0e8d0ed8a8153f0856bb24aac1d1a87e56d7c32fe666993569994d` |
| 候选 EXE | `0bb30c472bf8db9820c1c17515f22c9da354f07d76228af210a322505efeaf91` |
| 路径测试 | `%TEMP%\Billing-Path-Audit\Billing\data\billing.db`；`%LOCALAPPDATA%\Billing` 不存在 |
| 候选 data ACL | `CodexSandboxUsers:(I)(OI)(CI)(M)` |
| 候选 DB ACL | `CodexSandboxUsers:(I)(M)` |
| 组员 | `CodexSandboxOffline` / `CodexSandboxOnline`，均 Enabled |
| 正式 dist 数据 | `billing.db`、8 个备份、7 个日志；ACL 继承组 Modify |
| 无 DENY | `icacls` 未发现 DENY |
| 无 ProgramData/注册表 | 代码检索无结果 |
| 双账户实测 | BLOCKED（密码不可用；未重置） |

## 8. 最终声明

本轮只做只读审计和文档输出：

- 未修改产品代码；
- 未修改候选；
- 未覆盖正式 `dist/Billing`；
- 未修改真实账本/数据库/备份；
- 未重置系统账户密码；
- 未打 Tag、未 Push、未发布。

**最终评级：FAIL。**
