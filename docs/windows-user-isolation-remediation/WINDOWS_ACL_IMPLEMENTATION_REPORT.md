# Windows ACL 实施报告（V1.0）

- 日期：2026-11-03
- 结论：生产数据根整树 ACL/owner/reparse 校验已实现并在真实 NTFS 上验证；**不修改 ACL、不添加 DENY**，异常时失败关闭。

---

## 1. 策略

| 项 | 策略 |
| --- | --- |
| 允许的 owner | 当前用户 SID、`S-1-5-18`（SYSTEM）、`S-1-5-32-544`（Administrators） |
| 允许的 allow ACE | 仅上述三类 SID；出现任何其他 allow ACE（含 Everyone/Users/Authenticated Users/其他用户 SID）即拒绝 |
| 当前用户权限 | 必须存在包含 `FILE_ALL_ACCESS` 的 allow ACE（完全控制） |
| null DACL | 拒绝（等价于所有人完全控制） |
| DENY | 不添加；已有 DENY 不作为放行依据，判定只看 allow ACE 集合 |
| 继承 | 不要求 `SE_DACL_PROTECTED`；逐条检查实际生效的 ACE（含继承来的），继承自用户 profile 的私有 ACL 天然通过 |
| reparse | symlink/junction/其他 reparse point 一律拒绝；`toRealPath()` 与预期路径不一致即拒绝 |
| 修改 ACL | 从不。守卫只读；修复责任在用户/管理员，错误信息给出可操作指引 |
| 扫描上限 | 20 000 条目；超过即失败关闭，避免异常目录下不可控启动 |

## 2. 覆盖范围

启动时 `WindowsIsolationGuard.enforce(paths)`：

- `userRoot` 必须是 `<LOCALAPPDATA>\Billing`，且不得等于程序目录；
- `dataDir` 必须在 `userRoot` 内；
- 对 `userRoot` **整树**扫描（data/backup/export/logs/temp/config/metadata 及全部文件）。

数据库打开后 `validateLedgerFiles(paths)`：billing.db、-wal、-shm、-journal、
`.billing.lock`、`config/app.properties` 逐个复检（启动时可能尚不存在）。

恢复路径的目录级 ACL 由启动守卫承担；`RestoreService` 另行校验文件 NTFS owner
与备份内部 `owner_sid`/`database_uuid`（见 SID_OWNERSHIP_DESIGN）。

## 3. 实现

`JnaWindowsSecurity`（JNA 5.17.0，只读）：

- `GetNamedSecurityInfo(SE_FILE_OBJECT, OWNER|DACL)` → owner SID + DACL；
- 解析每条 `ACCESS_ALLOWED/DENED(_OBJECT/_CALLBACK(_OBJECT))_ACE` 的 trustee SID、mask、flags；
- 未知 ACE 类型失败关闭；`LocalFree` 释放安全描述符；
- `GetFileAttributes` 检查 `FILE_ATTRIBUTE_REPARSE_POINT`。

## 4. 实测证据

| 场景 | 结果 |
| --- | --- |
| 当前用户 `%LOCALAPPDATA%\Billing-Acceptance-Tests\security-*`（真实私有 ACL） | `enforce` 通过；owner == 当前 SID；存在当前用户 allow ACE |
| `%TEMP%` 测试根（本机含其他标准用户 SID `…-1002` 的 Modify ACE） | 守卫真实拒绝，报出该 SID |
| `mklink /J` junction | `isReparsePoint=true`；`validatePath` 抛 `IsolationException` |
| 合成 ACL 负例（Users SID / null DACL / 他人 owner / 无完全控制 / reparse） | 5 个负例全部按预期拒绝（`WindowsIsolationGuardTest`） |
| 干净候选冒烟（程序在共享可写 `%TEMP%`） | 数据全部落入私有用户根，程序目录 0 数据文件（守卫通过的正面全链证据） |

## 5. 边界与残余风险

- TOCTOU：校验与打开之间存在理论上的路径替换窗口；缓解手段是数据根 DACL 只含
  当前用户/SYSTEM/Administrators（攻击者需已是该用户或管理员）。DB 打开后再次
  校验关键文件。
- FAT32/exFAT/网络盘无 ACL：守卫会因无法读取 owner/DACL 而拒绝——这是刻意的
  失败关闭，网络盘另有云同步告警。
- 用户主动把导出选到公共目录属于用户行为；当前导出固定写用户私有 export 目录，
  PDF 由系统打印对话框落盘（文档已注明）。
