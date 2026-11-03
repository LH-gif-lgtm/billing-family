# Windows ACL 合规报告 — Billing 2.1.0

- 日期：2026-11-03
- 审计性质：只读。未修改 ACL、未修改文件、未登录其他账户、未重置任何账户密码。
- 代码基线：`909a2dc`；文档 HEAD `95a5e67`
- 结论：**FAIL（ACL 未硬化，候选/发行目录对其他标准用户授予 Modify）**

---

## 1. 审计方法

本轮使用以下只读命令：

| 目的 | 命令 |
| --- | --- |
| 查看 DACL | `icacls <path>` |
| 查看 owner / 继承标志 | `Get-Acl <path> \| Format-List Owner,Group,AreAccessRulesProtected` |
| 解析组员 | `Get-LocalGroupMember -Group CodexSandboxUsers` |
| 查看账户状态 | `Get-LocalUser -Name CodexSandboxOffline,CodexSandboxOnline` |
| 查看 reparse 属性 | `Get-Item <path> \| Select Attributes,LinkType,Target` |
| 解析 SID | `SecurityIdentifier.Translate(NTAccount)` |

未执行：

- 未用 `CodexSandboxOffline` / `CodexSandboxOnline` 登录；
- 未重置或猜测这两个账户的密码；
- 未创建新的 Windows 用户；
- 未修改任何 ACL（没有 `icacls /grant`、`/deny`、`/setowner`、`/inheritance`）；
- 未读取 `dist/Billing/data/billing.db` 的内容。

## 2. 账户与组

`CodexSandboxUsers` 是本机本地组，成员如下：

| 成员 | 类型 | SID | 状态 |
| --- | --- | --- | --- |
| `DESKTOP-NCVDQNT\CodexSandboxOffline` | 本地用户 | `S-1-5-21-2713600493-2359823537-1978580923-1003` | Enabled=True；LastLogon=2026-11-01 10:27:27 |
| `DESKTOP-NCVDQNT\CodexSandboxOnline` | 本地用户 | `S-1-5-21-2713600493-2359823537-1978580923-1004` | Enabled=True |

这两个账户是标准用户（非 Administrators），且至少 `CodexSandboxOffline` 有近期登录记录，说明账户可用。它们不是 Billing 内部成员，而是 Windows 本机账户。

候选 ACL 中另有几个原始 SID：

- `S-1-5-21-3715385839-1749508039-1907058631-814147285`
- `S-1-5-21-687398207-3628091376-1685434485-2121870016`
- `S-1-5-21-278692277-2519626437-1123952269-613316245`

三者均无法 `Translate` 为当前机器上的账户/组（`IdentityNotMappedException`），属于孤立 SID 或来自其他机器/模板的 SID。**本报告的跨用户结论不以这三个孤立 SID 为依据**，只以可解析、且包含两个启用标准用户的 `CodexSandboxUsers` 为依据。

## 3. 实际 ACL

### 3.1 最终候选

路径：`C:\Users\L.L\AppData\Local\Temp\Billing-2.1.0-Final-909a2dc\Billing`

```
DESKTOP-NCVDQNT\CodexSandboxUsers:(I)(OI)(CI)(M)
S-1-5-21-3715385839-1749508039-1907058631-814147285:(I)(OI)(CI)(M)
NT AUTHORITY\SYSTEM:(I)(OI)(CI)(F)
BUILTIN\Administrators:(I)(OI)(CI)(F)
DESKTOP-NCVDQNT\L.L:(I)(OI)(CI)(F)
```

候选 `data`：

```
DESKTOP-NCVDQNT\CodexSandboxUsers:(I)(OI)(CI)(M)
S-1-5-21-3715385839-1749508039-1907058631-814147285:(I)(OI)(CI)(M)
NT AUTHORITY\SYSTEM:(I)(OI)(CI)(F)
BUILTIN\Administrators:(I)(OI)(CI)(F)
DESKTOP-NCVDQNT\L.L:(I)(OI)(CI)(F)
```

路径审计副本：`C:\Users\L.L\AppData\Local\Temp\Billing-Path-Audit\Billing\data\billing.db`

```
DESKTOP-NCVDQNT\CodexSandboxUsers:(I)(M)
S-1-5-21-3715385839-1749508039-1907058631-814147285:(I)(M)
NT AUTHORITY\SYSTEM:(I)(F)
BUILTIN\Administrators:(I)(F)
DESKTOP-NCVDQNT\L.L:(I)(F)
```

owner：

```
Owner                   : DESKTOP-NCVDQNT\L.L
Group                   : DESKTOP-NCVDQNT\None
AreAccessRulesProtected : False
```

`data` 的 reparse 属性：

```
Attributes : Directory
LinkType   :
Target     : {}
```

即：当前候选 `data` 不是 symlink/junction；但这只是“当前样本没有”，不是启动时检查。

### 3.2 正式 dist

路径：`C:\Users\L.L\Desktop\billing\dist\Billing`

```
S-1-5-21-687398207-3628091376-1685434485-2121870016:(I)(OI)(CI)(M)
DESKTOP-NCVDQNT\CodexSandboxUsers:(I)(OI)(CI)(M)
S-1-5-21-278692277-2519626437-1123952269-613316245:(I)(OI)(CI)(M)
NT AUTHORITY\SYSTEM:(I)(OI)(CI)(F)
BUILTIN\Administrators:(I)(OI)(CI)(F)
DESKTOP-NCVDQNT\L.L:(I)(OI)(CI)(F)
```

`dist\Billing\data` 具有同样的继承 ACE；`data` 中实际存在：

```
.billing.lock
billing.db
billing.db-shm
billing.db-wal
```

`dist\Billing\backup` 中有 8 个 `backup_*.db`；`dist\Billing\logs` 中有 7 个日志文件；`dist\Billing\config\app.properties` 存在。它们都位于同一继承 ACL 下。

owner：

```
Owner                   : DESKTOP-NCVDQNT\L.L
AreAccessRulesProtected : False
```

### 3.3 父目录对比

| 路径 | 关键 ACE | 说明 |
| --- | --- | --- |
| `C:\Users\L.L` | SYSTEM(F)、Administrators(F)、L.L(F)、一个 capability SID `(S,X)` | 用户 profile 根，默认私有 |
| `C:\Users\L.L\AppData\Local` | SYSTEM(F)、Administrators(F)、L.L(F)，均为继承 | **没有 CodexSandboxUsers** |
| `C:\Users\L.L\AppData\Local\Temp` | `CodexSandboxUsers:(OI)(CI)(M)`、SYSTEM(F)、Administrators(F)、L.L(F) | 沙箱环境额外授予组 Modify；候选从此继承 |
| `C:\Users\L.L\Desktop` | `CodexSandboxUsers:(OI)(CI)(RX)`、SYSTEM(F)、Administrators(F)、L.L(F) | Desktop 只给组读/执行 |
| `C:\Users\L.L\Desktop\billing` | `CodexSandboxUsers:(OI)(CI)(M)` 及两个原始 SID `(M)`、SYSTEM(F)、Administrators(F)、L.L(F) | 工作区根额外授予组 Modify；`dist` 从此继承 |

关键对比：

- **`%LOCALAPPDATA%` 本身没有 `CodexSandboxUsers` ACE**，只有 SYSTEM / Administrators / 当前用户。
- 如果 Billing 真正使用 `%LOCALAPPDATA%\Billing`，在本机上会得到私有的父目录 ACL。
- 但 Billing 默认使用程序目录；候选在 `%TEMP%`，正式 dist 在工作区，二者都继承了“组 Modify”。这正是“程序目录优先”策略的后果。

### 3.4 DENY ACE

所有被检查的 ACL 中**没有 DENY ACE**。这与要求“不得使用 DENY”一致，但也意味着没有任何 ACL 机制阻止 `CodexSandboxUsers` 的 Modify。

## 4. 权限解释

`icacls` 的 `(M)` 是 Modify，包含（取决于对象类型）：

- 读数据 / 列目录；
- 写数据 / 追加数据；
- 删除；
- 修改属性；
- 删除子项；
- 对目录的继承权限。

`(OI)(CI)` 表示对象继承/容器继承；`(I)` 表示该 ACE 是继承来的。候选 `data` 目录上的 `CodexSandboxUsers:(I)(OI)(CI)(M)` 会继续继承到 `data` 下新建的 `billing.db`、`billing.db-wal`、`billing.db-shm`、`.billing.lock`，以及 `backup`、`export`、`logs` 下的文件（如果这些目录也在同一祖先下）。

因此，`CodexSandboxUsers` 的成员（两个已启用的标准用户）在 NTFS 层面具备：

- 打开并复制 `billing.db`；
- 读取 WAL/SHM；
- 读取、复制、替换、删除备份文件；
- 读取导出 CSV/XLSX；
- 读取日志；
- 修改 `config/app.properties`（如果 config 目录在同一祖先下）；
- 在数据目录中创建/删除文件。

这不是“理论上的可能性”，而是 DACL 明确授予的访问权。除非存在以下额外控制，否则标准用户即可访问：

- 文件被其他进程以独占方式锁定（只影响运行中的部分文件，不影响复制已关闭的 DB/备份）；
- 文件加密（EFS）或 SQLCipher（当前均未使用）；
- 更上层的 DENY（本轮未发现）；
- AppContainer/完整性级别限制（当前是普通桌面进程，未使用）。

## 5. 合规矩阵

| 要求 | 实际 | 结论 |
| --- | --- | --- |
| 数据目录 owner = 当前用户 SID | owner 是 L.L，但未在启动时校验 | PARTIAL |
| ACL 禁用继承并只保留当前用户/SYSTEM/Administrators | `AreAccessRulesProtected=False`，继承父目录 | FAIL |
| 不授予 Everyone/Users/Authenticated Users | 未发现这些内置组；但授予了 `CodexSandboxUsers` | FAIL |
| 不使用 DENY ACE | 未发现 DENY | PASS |
| 其他标准用户无读/写权限 | `CodexSandboxUsers` 有 Modify；组内两个账户启用 | FAIL |
| 数据目录位于 `%LOCALAPPDATA%` | 默认在程序目录；LocalAppData 仅回退 | FAIL |
| 无公共/ProgramData 数据库 | 未发现 `ProgramData` 写入 | PASS |
| 数据根 reparse 检查 | 无启动检查；当前样本不是 reparse | FAIL |
| ACL 异常时失败关闭 | 无 ACL 校验 | FAIL |

## 6. 实际双账户测试状态

**BLOCKED。** 原因：

- `CodexSandboxOffline` / `CodexSandboxOnline` 的密码未知；
- 本轮不重置密码、不创建新账户、不修改系统账户策略；
- 因此没有执行“以 B 登录后读取 A 的 DB/备份/导出”的真实交互测试。

但需要区分：

1. **架构/ACL 合规判定**：不需要双账户登录即可判定。DACL 已明确授予两个启用的标准用户 Modify；NTFS 会在登录后按该 DACL 放行。故 B/C 的“能否访问”结论为 **能（按 ACL 授权）**。
2. **实际读取证据**：未执行，标记 BLOCKED；不能写成“已实测读取成功”，也不能因为未实测就写成 PASS。

## 7. 环境说明与限制

- 本机的 `%TEMP%` 和工作区根被沙箱工具额外授予了 `CodexSandboxUsers` Modify；这属于当前测试环境配置，不是 Billing 自己写入的 ACE。Billing 没有调用 `icacls` 或设置 ACL。
- 但 Billing 的缺陷恰恰是：**它在可写程序目录中创建数据/备份/导出/日志，并让它们继承父目录 ACL**。父目录一旦是共享可写目录（`%TEMP%`、桌面、`D:\Billing`、`C:\Users\Public`、共享盘），数据就随之共享。当前环境只是把这个后果直接展示出来。
- 在典型的 `C:\Program Files\Billing` 安装中，标准用户通常不能写程序目录，Billing 会回退到 `%LOCALAPPDATA%\Billing`，此时 ACL 恰好是私有的。但这是**偶然的 ACL 结果**，不是 Billing 的强制架构；程序被复制到任何可写目录时即失效。
- `dist/Billing` 当前包含真实 `billing.db`、8 个备份、7 个日志；如果直接压缩分发，这些文件会进入发布包。这属于发布卫生问题，已在 `SECURITY_GAP_REGISTER.md` 单列。

## 8. 结论

**FAIL。**

- 不是“没有 ACL”：ACL 存在，但它是从父目录继承的，未按“每用户账本”硬化。
- 不是“所有用户都能访问”：SYSTEM/Administrators 本来就有 FullControl；问题是 `CodexSandboxUsers` 这个包含两个启用标准用户的组也拿到了 Modify。
- 不是“只有理论风险”：DACL 是明确的允许授权；实际双账户读取测试只是未执行（BLOCKED），不是访问被阻止。

要转为 PASS，至少需要：数据根固定在 `%LOCALAPPDATA%\Billing`；禁用继承并只保留当前用户/SYSTEM/Administrators；启动时校验 owner 与 DACL；不使用 DENY；并对共享目录/可写程序目录失败关闭。
