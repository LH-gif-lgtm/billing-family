# 个人版数据安全验收（PERSONAL DATA SECURITY ACCEPTANCE）

- 日期：2026-11-04
- 结论：**PASS**（当前 Windows 用户 L.L，SID `S-1-5-21-2713600493-2359823537-1978580923-1001`）

---

## 1. 数据根与所有权

| 验证项 | 结果 | 证据 |
| --- | --- | --- |
| 数据根 = `%LOCALAPPDATA%\Billing` | PASS | `C:\Users\L.L\AppData\Local\Billing`（data/backup/export/logs/temp/config/metadata 七目录） |
| owner_sid = 当前 SID | PASS | `security.owner_sid = S-1-5-21-…-1001`（jshell 只读查询 `app_setting`） |
| database_uuid 有效且恢复后不变 | PASS | `61082090-03a4-44f2-8058-f487499416e8`；P4 第 12 步断言恢复前后一致 |
| database_version | PASS | `2`（与 schema v2 一致） |
| 首次初始化同事务写标记 | PASS | `FirstRunInitializer` + `LedgerOwnershipStore.initialize`（同一事务，代码路径） |

## 2. ACL（真实 `icacls` 输出）

```
C:\Users\L.L\AppData\Local\Billing
  NT AUTHORITY\SYSTEM:(I)(OI)(CI)(F)
  BUILTIN\Administrators:(I)(OI)(CI)(F)
  DESKTOP-NCVDQNT\L.L:(I)(OI)(CI)(F)
```

- 无 Everyone / Users / Authenticated Users / `CodexSandboxUsers`；
- 无 DENY ACE；其他普通标准用户（含两个沙箱账户）无任何访问权；
- 与旧工作区/`%TEMP%` 的广 ACL 形成直接对照——隔离架构生效。

## 3. 数据落点（全部用户私有）

| 数据 | 位置 | 验证 |
| --- | --- | --- |
| billing.db / WAL / SHM / .billing.lock | `<root>\data` | P4 实测产生并复检；WAL/SHM 位于私有目录（关闭时 checkpoint 收敛为主文件） |
| 备份 | `<root>\backup` | P4 手动备份 + 恢复前快照均在 |
| 导出 | `<root>\export` | CSV/XLSX 两轮均在 |
| 日志 | `<root>\logs` | application/audit/error |
| 临时 | `<root>\temp` | JNA 本地库（`jna.tmpdir` 显式指向） |
| 配置 | `<root>\config` | 本用户 app.properties；程序目录配置不再被读取 |

## 4. 程序目录不保存个人数据

- 最终候选冒烟（程序目录 = 共享可写 `%TEMP%`）：**0 个** db/WAL/SHM/log/app.properties；
- `release-personal/Billing` 卫生扫描：七数据目录全空；
- 旧 `dist/Billing` 内的家庭账本是**历史遗留布局**（受保护资产，原样保留），
  不属于新版程序的数据目录；新版 exe 从任何位置启动都不会再使用它。

## 5. 启动守卫（每次启动生效）

SID 读取 → 数据根规范 → owner/DACL/reparse 整树校验（≤2 万条目）→ 打开数据库 →
owner_sid/uuid 校验 → DB/WAL/SHM/锁/配置复检。任一失败即阻断并给出可操作指引。
