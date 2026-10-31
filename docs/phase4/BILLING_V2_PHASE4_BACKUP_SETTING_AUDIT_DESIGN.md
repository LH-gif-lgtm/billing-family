# Billing V2.0 — AUDIT-BACKUP-SETTING-P2 每日备份开关审计归属设计审查

- 设计时间：2026-10-31
- 性质：**只读设计审查**（未修改任何代码/测试/Schema；未运行破坏性操作；未提交 Git）
- 专项编号：AUDIT-BACKUP-SETTING-P2（对应特权安全审查报告 R-P2-4）
- 基线实测：分支 `phase4-local-intelligence`，HEAD `5930421`，工作区干净（0 条目），标签 `billing-phase4-complete` → `92f4f0d`，发行包 SHA-256 前缀 `2045df44` 未动；完整回归 853 项通过（上一轮实测记录）

---

## 1. 完整调用链（实测）

### 1.1 每日备份开关有**两个 UI 入口**，现状不对称

**入口一：设置页（SettingsController）——正确实现（参考实现）**

```
SettingsController:166 dailyBackupCheck 监听
  → changeDailyBackup(previous, enabled)                          [:238]
    → MemberLoginDialog.reverify(requireCurrent())                ← 二次验证 ✓
    → securitySession.adoptReverified(verified)                   ← 5 分钟窗口刷新 ✓
    → privilegedOperations().setDailyBackupEnabled(requireCurrent, enabled)
      → authorize()：requireActiveSession + requireAdmin + requireRecentVerification  ← 守卫 ✓
      → settings.setBoolean("backup.daily.enabled", enabled)      ← **actor 在此丢失（R-P2-4）**
        → SettingService.set → audit.success(SETTING_UPDATE)      ← 旧签名 → operator = local
```

**入口二：数据安全页（DataSafetyController）——绕过守卫（本轮新发现）**

```
DataSafetyController:137 dailyBackupCheck 监听（UI 门控：managementAllowed，onShow 时按 role==ADMIN 设置 ✓）
  → DataSafetyViewModel.setDailyBackupEnabled(enabled)            [:260]
    → settings.setBoolean("backup.daily.enabled", enabled)        ← **直接写，完全绕过特权入口**
      → audit.success(SETTING_UPDATE)                             ← operator = local
```

对比同页其他三个管理操作（backupNow / verifyAll / cleanup）：它们在 VM 中走 `privilegedOperations == null ? ... : privilegedOperations.xxx(session.requireCurrent(), ...)` 模式——**唯独开关不走**。

### 1.2 守卫现状

- `PrivilegedOperationsService.setDailyBackupEnabled`：`authorize()` 三连（activeSession + admin + 5 分钟二次验证）✓——`FamilySecurityTest.highRiskOperationsRequireAdminAndRecentVerification` 已覆盖该入口（A 通过 + 超 6 分钟拒绝）。
- `DataSafetyViewModel.setDailyBackupEnabled`：**零守卫**。UI 层 `managementAllowed`（onShow 时 `role == ADMIN`）禁用复选框——R-P1-1 修复后角色快照可靠，UI 门控对 B/D 有效；但这是 UI 便利层，不是服务层不变量（项目既定哲学：守卫必须在服务层，P0/P1 均如此）。
- 启动系统路径：`runStartupBackupIfNeeded` 仅 `settings.getBoolean`（只读，无审计）→ 其备份动作 `backup(null, …)` 为已归档的合法 `local` 双路径。**系统行为不存在被错误归属给管理员的路径**。

### 1.3 SettingService 写路径与审计语义（实测）

- `set(key, value, valueType, remark)`：唯一写方法；`upsert` 与 `audit.success(SETTING_UPDATE, TargetType.SETTING, null, before={key,oldValue}, after={key,newValue})` 在**同一事务**（BR-1010 风格）；**无条件审计**（值未变化也写行，before/after 相同可见）。
- `setBoolean` / `setInt` 委托 `set`。
- `setBoolean` 全部调用方（全仓枚举）：`PrivilegedOperationsService:84`（守卫后）与 `DataSafetyViewModel:261`（绕过）——**恰好两个**。
- 其余 `set/setInt` 调用方：外观键（ui.theme/ui.font.scale，设置页）、备份保留份数（`backup.keep.*`，BackupService.cleanup）、错误编号高水位（`saveSequence`，独立事务无审计）——保持 `local` 是合理的（非特权或系统内部写入）。

## 2. 七个设计问题解答

| # | 问题 | 解答 |
|---|---|---|
| 1 | 哪一层丢失 actor？ | `PrivilegedOperationsService.setDailyBackupEnabled:84` → `settings.setBoolean(...)`：actor 到达特权入口后**未传入 SettingService**；`SettingService.set` 本身无 actor 参数。**另**：入口二整条链路连守卫都没有（超出归属问题，见 §3 发现 B） |
| 2 | 最小修改是否只需 actor 重载？ | 是——`SettingService` 增加 `set(actor, ...)` / `setBoolean(actor, ...)` 重载，旧签名委托 null（= 现状 local，兼容外观键/保留份数/错误编号）。**但仅此不够**：入口二绕过特权入口，必须同时改道（见 §3） |
| 3 | 启动任务 actor=null 是否合法系统场景？ | 是且已正确定型：启动自动备份 `backup(null, …)` → `local`（P1 归档的双路径）；`getBoolean` 只读无审计。**无需任何改动** |
| 4 | 其他调用方兼容？ | 旧签名保留并委托 null：外观键、`backup.keep.*`、`saveSequence` 行为不变（审计行仍为 local，与现状一致）。`ErrorCodes.SequenceStore` 接口不变 |
| 5 | 成功/失败/无变化如何审计？ | **成功**：与现状一致——同事务 SETTING_UPDATE 行，before/after 入 payload，operator 修复后 = `identity:<adminId>`；**失败**：`authorize()` 在任何写之前抛出 → 无审计行（与全部特权入口一致）；**无变化**：现状为无条件写行（before=after 可见）——**保持现状**（最小改动；变更检测属可选优化，不纳入本轮） |
| 6 | 是否改 AuditAction 或 Schema？ | **均不需要**。保留 `SETTING_UPDATE`（payload 已含 key 可区分）；`app_setting` 表结构不变 |
| 7 | 如何避免系统行为误归属管理员？ | actor 只从特权写入口传入；读取路径与启动路径无 actor、无审计——系统行为天然归 `local`。入口二改道后其 null 分支（遗留测试）也归 `local`，语义一致 |
| 8 | 如何确保 B/D 不能修改开关？ | **双层**：① 服务层——入口二改道 `privilegedOperations.setDailyBackupEnabled` 后，`authorize()` 的 `requireAdmin` 对 B/D 拒绝（当前该路径无守卫，是本轮必须补的缺口）；② UI 层——`managementAllowed`（onShow 按 ADMIN）已禁用复选框，保持不变 |

## 3. 本轮新发现（设计审查必须报告）

**发现 B（新，定级 P2+）：数据安全页开关绕过特权入口。** `DataSafetyViewModel.setDailyBackupEnabled` 直接调用 `settings.setBoolean`，使 `PrivilegedOperationsService.setDailyBackupEnabled` 的 admin+二次验证守卫在该页面**形同虚设**（该入口仅被设置页与单元测试触达）。UI 门控（`managementAllowed`，onShow 按 ADMIN 设置）对 B/D 有效，但服务层不变量被破坏——与 P0/P1 确立的"守卫在服务层"哲学不一致。**修复归属（R-P2-4）与修复绕过（改道）必须同轮实施**：只修归属会把审计修在一条被绕过的路径上。

**发现 C（记录性，不改行为）**：`managementAllowed` 在 `onShow` 按 `role == ADMIN` 更新——UI 门控有效；其依据是会话上下文角色快照（R-P1-1 修复后降级即吊销，快照可靠）。保持现状。

## 4. 最小修复方案（实施轮，待批准）

1. **`SettingService`**：新增 actor 重载
   - `set(AccessContext actor, String key, String value, String valueType, String remark)` → 审计 `audit.success(actor, SETTING_UPDATE, ...)`（null → `local`，即旧行为）
   - `setBoolean(AccessContext actor, String key, boolean value)` → 委托新 `set`
   - 旧签名保留并委托 null——外观键、`backup.keep.*`、错误编号等调用方零改动
2. **`PrivilegedOperationsService.setDailyBackupEnabled`**：`settings.setBoolean(actor, "backup.daily.enabled", enabled)` → 两条 UI 入口的审计归一为 `identity:<adminId>`
3. **`DataSafetyViewModel.setDailyBackupEnabled`**：改道为与同页兄弟方法一致的三元模式
   - `privilegedOperations == null ? settings.setBoolean(null, key, enabled) : privilegedOperations.setDailyBackupEnabled(session.requireCurrent(), enabled)`
   - 效果：家庭模式强制 admin + 二次验证 + 归属；遗留分支（仅测试可达）= `local`
4. **不改**：`AuditAction`、Schema、启动路径、`getBoolean` 读取、`ErrorCodes.SequenceStore`、无变化写入语义

**行为变化提示（有意为之）**：数据安全页开关此前**无二次验证提示**；改道后与管理员设置页行为统一（>5 分钟未验证会弹 PIN 再验证）。这是与特权入口语义对齐的必然结果，报告中明示。

## 5. 拟修改文件清单（实施轮）

| 文件 | 改动 |
|---|---|
| `service/SettingService.java` | +2 个 actor 重载（旧签名委托 null） |
| `service/PrivilegedOperationsService.java` | 1 行：`setBoolean(actor, ...)` |
| `ui/viewmodel/DataSafetyViewModel.java` | 1 行：改道特权入口（三元模式） |
| 新测试（建议 `security/BackupSettingAuditTest.java`） | §6 矩阵约 8 项 |

## 6. 测试矩阵（实施轮红→绿）

| # | 用例 | 修复前 | 修复后 |
|---|---|---|---|
| 1 | A 经 `PrivilegedOperationsService` 开启开关 | 红：operator=local | operator=`identity:<A>` |
| 2 | A 经同入口关闭开关 | 红：local | `identity:<A>` |
| 3 | A 经 `DataSafetyViewModel` 开关（家庭模式装配） | 红：local 且无守卫 | `identity:<A>` 且需过 authorize |
| 4 | B、D 经 VM 路径修改 | 红：**成功（绕过）** | `AccessDeniedException`（requireAdmin） |
| 5 | A 超 6 分钟未二次验证经特权入口 | 绿（既有） | 保持拒绝（BusinessException 二次验证提示） |
| 6 | 会话吊销/过期/无会话 | 绿（既有 authorize 语义） | 保持拒绝 |
| 7 | 外观键（settings.set 旧签名，如 ui.theme） | 绿：local | **保持 local**（旧签名委托，兼容不回归） |
| 8 | `backup.keep.*`（setInt 旧签名） | 绿：local | 保持 local |
| 9 | 历史审计行 | 绿：不动 | 不修改任何既有行 |
| 10 | 启动自动备份逻辑（`runStartupBackupIfNeeded`） | 绿 | 不回归（读取路径零改动） |
| 11 | 错误编号高水位（saveSequence） | 绿：无审计行 | 保持 |

实施流程：先红（1–4）→ 最小修复 → 全绿 → `mvn -B clean verify` 全量回归（当前基线 853，新增后按实测）→ Surefire XML 逐套件解析。合成账本 `@TempDir` + A/B/D 随机凭据，与既有特权测试同一夹具风格。

## 7. 兼容性影响与风险评估

| 维度 | 评估 |
|---|---|
| 兼容性 | 旧签名委托 null，外观键/保留份数/错误编号行为逐字节不变；`ErrorCodes.SequenceStore` 接口不变 |
| Schema | 无 |
| 审计语义 | 仅新写入行的 operator 取值变化（local → identity，仅特权路径）；历史行不动；无变化写入仍无条件审计（现状保持） |
| UX | 数据安全页开关在 >5 分钟未验证时将出现 PIN 再验证提示（与设置页统一——一致性改进，报告中明示） |
| 风险 | 低。最大风险点 = VM 改道后 B/D 在数据安全页会收到拒绝提示（此前 UI 已禁用复选框，正常操作不可达；仅程序化触发可见）——属预期强化 |
| 遗留 | `managementAllowed` 保持 UI 便利层定位；R-P2-6（授权竞态）、R-P2-8（守卫负例补全）不在本轮 |

## 8. 待用户确认事项

1. 批准本最小修复方案（含入口二改道——超出纯归属修复的最小面，但为归属修复生效的必要条件）？
2. 数据安全页开关出现二次验证提示（与设置页统一）是否接受？
3. "无变化写入仍无条件审计"保持现状是否认可？
4. 测试放置位置（新建 `BackupSettingAuditTest` vs 扩展 `FamilySecurityTest`）——设计推荐新建。
