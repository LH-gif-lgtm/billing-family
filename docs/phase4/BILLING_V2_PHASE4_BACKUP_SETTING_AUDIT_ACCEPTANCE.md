# Billing V2.0 — AUDIT-BACKUP-SETTING-P2 实施验收记录

- 实施时间：2026-10-31
- 授权：用户「AUDIT-BACKUP-SETTING-P2 受控实施任务书」（R-P2-4 审计归属 + 发现 B 守卫绕过，A→B→C→D→E）
- 基线实测：分支 `phase4-local-intelligence`，HEAD `5930421`，工作区仅含未提交设计文档（未覆盖），标签 `92f4f0d`、发行包 `2045df44…` 未动
- 设计文档：`BILLING_V2_PHASE4_BACKUP_SETTING_AUDIT_DESIGN.md`
- 红线遵守：未改 Schema、未动历史标签、未触碰真实账本/备份/PIN/P0 现场/私人截图、未提交 Git

---

## 1. Git 基线

实测核对通过（见上）。全部改动未提交，等待归档授权。

## 2. 两个 UI 入口的真实调用链（实测）

| 入口 | 链路 | 守卫（修复前） | 审计（修复前） |
|---|---|---|---|
| 设置页（SettingsController:238 changeDailyBackup） | reverify → adoptReverified → `privilegedOperations.setDailyBackupEnabled` | admin + 二次验证 ✓ | operator=`local`（actor 在 SettingService 边界丢失） |
| 数据安全页（DataSafetyController:137 → DataSafetyViewModel:261） | **VM 直接 `settings.setBoolean`** | **零守卫**（UI 层 managementAllowed 按 ADMIN 禁用复选框，服务层无防线） | operator=`local` |

两入口写同一个键 `backup.daily.enabled`；`SettingService.set` 的 upsert 与审计同事务（BR-1010 风格）；`setBoolean` 全仓恰两个调用方；`managementAllowed` 在 `onShow` 按 `role == ADMIN` 更新（UI 门控有效，但属便利层）。

## 3. 修复前红测证据（BackupSettingAuditTest，12 项中 7 项红）

| # | 用例 | 修复前实际行为 |
|---|---|---|
| B1-① | A 经特权服务开启开关 | **operator = `local`**（`expected: <identity:1> but was: <local>`） |
| B1-② | A 经特权服务关闭开关 | **operator = `local`** |
| B1-③ | A 经数据安全页 VM 写入 | **operator = `local`** |
| B2-④ | 成员 B 经 VM 修改 | **成功（绕过）**——`nothing was thrown`，设置值被改写 |
| B2-⑤ | 访客 D 经 VM 修改 | **成功（绕过）** |
| B2-⑥ | 二次验证过期（>6 分钟）管理员经 VM 修改 | **成功（绕过）** |
| B2-⑦ | 会话被吊销后经 VM 修改 | **成功（绕过）**——修复前 VM 路径连会话检查都没有 |

5 项兼容绿测修复前即通过：外观键 local、保留份数 local、错误编号无审计行、无变化写入无条件审计、启动备份系统路径 local。

**检查点 A 关键确认**：① 生产装配中 `privilegedOperations` 恒非空（AppServices:254 无条件构造 + 控制器多参注入，P1 双重证据）——遗留 null 分支仅测试可达；② **数据安全页修复前不存在再验证交互**（监听器直调 VM，异常仅弹错误、复选框不回滚）——按授权完成最小 Controller 修改（见 §4）。

## 4. 修改文件清单（4 个）

| 文件 | 改动 |
|---|---|
| `service/SettingService.java` | 新增 `set(AccessContext actor, ...)` 与 `setBoolean(AccessContext actor, ...)` 重载；旧签名委托 null（系统内部与兼容调用保持 local）；upsert + 审计同事务、before/after 语义、无条件写行均不变 |
| `service/PrivilegedOperationsService.java` | `setDailyBackupEnabled` 将已过 `authorize()` 的同一 actor 传入 `settings.setBoolean(actor, ...)`（不从会话重新推断） |
| `ui/viewmodel/DataSafetyViewModel.java` | `setDailyBackupEnabled` 改道三元模式：家庭分支 → `privilegedOperations.setDailyBackupEnabled(session.requireCurrent(), enabled)`（强制 admin + 二次验证 + 归属）；遗留分支（仅测试可达）→ 旧签名 `local` |
| `ui/security/DataSafetyController.java` | **最小 Controller 修改（按授权 A.8/C4 报告范围）**：监听器加 `syncing` 防重入标志 + `restoreDailyBackupSelection` 恢复助手 + 条件化再验证（`needsRecentVerification` 为真时弹 `MemberLoginDialog` → `adoptReverified`；取消/失败恢复复选框原状态并显示错误）。修改动机：改道后授权失败需要真实的再验证交互链路，且修复前"失败后复选框不回滚"的 UI/DB 不一致必须消除 |

**D1/D2 类比项**：无 Schema、无 AuditAction 变更、无变化写入语义保持。

## 5. 生产装配中遗留分支是否可达

**不可达**（双重证据，与 P1 验收一致）：`AppServices.create` 无条件构造 `PrivilegedOperationsService`；两个控制器一律以多参构造器注入。遗留分支仅供单元测试的两参/少参构造器使用，其审计行为 = `local`（测试专用语义，非正式业务入口）。

## 6. 两个页面的再次验证交互

- **设置页**：既有完整链路（reverify → adoptReverified → 特权入口），本轮未改动 ✓
- **数据安全页**：本轮补齐——`needsRecentVerification` 为真（>5 分钟）时弹出 `MemberLoginDialog`；取消 → 复选框恢复原状态、设置不变；验证成功 → `adoptReverified` 后写入；后端拒绝（如会话吊销）→ 恢复复选框 + `UiErrors` 显示。**服务层单测通过 ≠ JavaFX 桌面交互已验收**：该交互链路的桌面端人工验收仍待专项（见 §8）

## 7. 自动化测试与全量回归（Surefire XML 实测）

- 修复前红测：12 项中 **7 失败 0 错误**（B1×3 + B2×4，精确复现）
- 修复后定向：`BackupSettingAuditTest` **12/12**（7 红转绿 + 5 兼容保持）
- 守卫回归：`FamilySecurityTest` 13/13、`AuditIdentityTest` 8/8、`PathBoundarySecurityTest` 10/10、`RestoreAuditAttributionTest` 4/4、`RoleChangeSessionSecurityTest` 9/9
- 全量 `mvn -B clean verify`：**BUILD SUCCESS**；Surefire XML 实测 **89 套件 / 865 tests / 0 失败 / 0 错误 / 0 跳过**（= 853 基线 + 12 项新增，逐套件解析）

## 8. 未完成的桌面验收事项

A/B/D 三身份对**两个页面**开关的 JavaFX 桌面人工验收（含再验证弹窗交互、取消恢复、B/D 禁用态视觉）未执行——服务层与 VM 逻辑已由自动化覆盖，桌面交互链路待专项。Mimosa `scanner_enobufs` 扫描覆盖缺口持续存在。

## 9. 剩余安全风险

1. `managementAllowed` 为 UI 便利层（onShow 角色快照）——服务层防线已由本轮改道补齐；UI 门控缺陷（若有）不再构成安全边界问题。
2. 无变化写入仍无条件审计（现状语义保持，变更检测属可选优化）。
3. 外观键/保留份数/错误编号保持 `local` 归属（非特权或系统内部写入，设计如此）。
4. R-P2-6（授权竞态）、R-P2-8（守卫负例补全）仍待办。

## 10. 结论

**建议关闭 R-P2-4 与发现 B**：红测 7 项精确复现（含守卫绕过）→ 最小修复 4 文件 → 定向 12/12 + 相关套件全绿 + 全量 865/0/0/0 → 双入口归属统一 + 服务层守卫补齐 → 无 Schema/架构变更。本轮全部改动**未提交 Git**，待用户最终验收与归档授权。
