# Windows SID 与数据库所有权设计（V1.0）

- 日期：2026-11-03
- 结论：SID 来自进程安全令牌（JNA），所有权标记存 `app_setting`，首次初始化与标记同事务；UNKNOWN_OWNER 一律阻断，不自动认领。

---

## 1. SID 来源

| 要求 | 实现 |
| --- | --- |
| 真实 SID，非用户名 | `OpenProcessToken(GetCurrentProcess(), TOKEN_QUERY)` → `GetTokenInformation(TokenUser)` → `ConvertSidToStringSid`（`JnaWindowsSecurity.currentUserSid()`） |
| 不可用用户名/目录名 | 未调用 `user.name`；SID 读取失败抛 `WindowsSecurityException`，启动失败关闭 |
| 依赖评估 | JNA 5.17.0 已在本机 Maven 仓库；只读 API；无网络；native 库解压到 `%LOCALAPPDATA%\Billing\temp`（`jna.tmpdir` 由启动器设置） |
| 失败语义 | `Database.open` 收到空 SID 即拒绝；`WindowsIsolationGuard` 校验 `S-1-` 前缀 |

当前进程实测：`S-1-5-21-2713600493-2359823537-1978580923-1001`（L.L）。

## 2. 所有权标记

存于现有 `app_setting`（无 Schema 变更），键名与语义：

| 键 | 内容 | 校验 |
| --- | --- | --- |
| `security.owner_sid` | 首次初始化时的 Windows SID | 必须等于当前 SID，否则 `OwnershipMismatchException` |
| `security.database_uuid` | `UUID.randomUUID()` | 必须可解析；备份恢复时与当前账本 UUID 比对 |
| `security.created_at` | ISO-8601 UTC | 非空 |
| `security.database_version` | 结构版本 | 不得高于程序支持版本；迁移后自动同步 |

## 3. 写入时机与事务性

- **全新数据库**：`Migrator.migrate()` 判定 `isFreshDatabase()` → `FirstRunInitializer`
  在**同一个事务**内写入默认账户/成员/设置 + 四个所有权键；任一失败全部回滚。
- **受控迁移**：`BillingCli migrate-legacy` 先验证源文件 owner SID == 当前 SID 与源
  ACL，复制后以 `OwnershipPolicy.ADOPT_LEGACY` 打开副本，事务内补写标记。
- **普通启动**：永不自动补写标记；标记缺失 = `UNKNOWN_OWNER`，阻断。

## 4. 启动校验顺序（`Database.open`）

```
连接 → PRAGMA
→ existingVersion > 0 ? 读标记：
     标记存在 && SID 不匹配        → OwnershipMismatchException（迁移前阻断，不产生任何备份）
     标记存在 && version 过高      → 拒绝
     标记缺失 && STRICT            → UnknownOwnerException（迁移前阻断）
→ migrate()
→ fresh ? 事务内首次初始化 + 写标记
       : 标记缺失 ? ADOPT_LEGACY（仅受控迁移） : 校验 SID/UUID
→ 迁移后同步 database_version
```

SID 不匹配在**迁移之前**拒绝，因此不会对他人账本生成迁移前备份，也不会触发任何写入。

## 5. UNKNOWN_OWNER 处理

- 不自动认领、不自动迁移、不写 FAMILY、不改隐私可见性。
- GUI 启动弹出阻断对话框，给出 `migrate-legacy` 指引；CLI `check/initdb` 同样失败。
- 受控迁移要求：源 owner == 当前 SID、源/源目录通过 ACL 与 reparse 校验、确认词
  `迁移`；复制而非移动，源文件保留；失败清理目标副本，源不受影响。
- 无法确认合法所有者（源 ACL 含其他标准用户）时命令拒绝，要求先收紧权限。

## 6. 测试证据

- `LedgerOwnershipTest`：fresh 写标记、重开一致、SID_B 打开被拒、删标记后 STRICT 阻断 / ADOPT_LEGACY 显式认领（新 UUID）。
- `RestoreOwnershipIsolationTest`：owner_sid = 其他用户的备份在关闭连接/写快照之前被拒。
- `WindowsSecurityIntegrationTest`：JNA 取得真实 SID 并通过真实 NTFS 守卫。
