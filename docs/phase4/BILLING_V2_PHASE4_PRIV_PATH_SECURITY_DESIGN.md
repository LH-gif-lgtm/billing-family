# Billing V2.0 — PRIV-PATH-SECURITY-01 备份/恢复路径安全设计

- 设计时间：2026-10-31
- 性质：**只读设计审查**（未修改任何 Java 产品代码、测试、Schema、数据库、发行包；未提交 Git；未执行真实恢复/删除）
- 授权：用户 2026-10-31「第四阶段备份/恢复路径安全专项任务书 V1.0」（PRIV-PATH-SECURITY-01，仅处理 R-P2-3 与 R-P2-5）
- 上游文档：`BILLING_V2_PHASE4_PRIVILEGED_BACKUP_SECURITY_REVIEW.md`（风险清单）、`BILLING_V2_PHASE4_PRIVILEGED_P1_FIX_ACCEPTANCE.md`（R-P1-1/2 已归档）

---

## 1. Git 基线与授权边界

实测核对（2026-10-31）：

- 分支 `phase4-local-intelligence`，HEAD `fa96e43`，工作区干净（0 条目）
- 提交链：`fa96e43`（P1 修复验收文档）← `b536c1b`（R-P1-1/2 修复）← `102aa2a`（SQL 换行）← `1584b2c`（P1 文档）← `c9566a1`（P1 代码）← `4187f3e`（P0 归档）
- 标签 `billing-phase4-complete` → `92f4f0d` 未动
- `dist/Billing/app/billing.jar` SHA-256 前缀 `2045df44` 未动
- 真实账本与正式备份保护边界：真实账本位于用户数据目录（`AppPaths` 运行期解析），本轮全部路径分析基于代码与隔离测试设计，不读写任何真实文件

授权边界：仅设计。不实施修复、不做破坏性验证、不处理 R-P2-4/6/8、不启动第五阶段。

## 2. R-P2-3 与 R-P2-5 的现状

**R-P2-3（adoptOrphan 缺路径校验）**：`BackupService.adoptOrphan(Path file, BackupType type)` 对文件只做 `DbSnapshot.verify`（内容校验），**无目录包含校验**。上游 `DataSafetyViewModel:191` 以 `backupDir.resolve(fileName)` 构造路径——`Path.resolve` 对**绝对路径参数原样返回**，对含 `..` 的相对路径**不规范化**，两者都可越出备份目录。`PrivilegedOperationsService.adoptBackup` 通过 `authorize()` 守卫后直接透传该路径。

**R-P2-5（restore 缺来源校验）**：`RestoreService.restore` 经 `requireValidRecord(recordId)` 取 `backup_records.filePath()`（**库内持久化的绝对路径**），仅检查 `canRestore()` 与 `Files.isRegularFile`——**无 canonical/real-path 目录约束**。`deleteManually` 的注释已明确承认威胁模型："记录里的路径是可以被改的（数据库文件本身也可能被编辑）"——delete 有双保护，restore 没有。

**现状的安全兜底**（为什么两项只是 P2 而非 P0/P1）：restore 复制来源文件到库位后执行 `quick_check` + schema 版本 + 余额一致性核对，任一失败自动回滚（T-Rst-02 已覆盖）——篡改路径只能造成"安全失败"；adoptOrphan 拒绝非 Billing 库文件。缺口在于**"另一份内部一致的合法 Billing 库"会被接受**，以及"任意文件复制覆盖库位后再回滚"这一非必要暴露面。

## 3. 完整调用链（路径视角）

```
[认领] DataSafetyController（孤儿表选择项 → 危险确认对话框）
  → DataSafetyViewModel.adoptOrphan(fileName: String)        ← 唯一以"文件名字符串"为输入的入口
    → backupDir.resolve(fileName)                            ← 绝对路径/.. 可穿透
    → PrivilegedOperationsService.adoptBackup(actor, file)   ← authorize() 守卫
      → BackupService.adoptOrphan(file, type)                ← 仅内容校验

[恢复] DataSafetyController → DataSafetyViewModel.restore(recordId, confirmation)
  → PrivilegedOperationsService.restore(actor, recordId)     ← authorize() 守卫
    → RestoreService.restore
      → backups.requireValidRecord(recordId)                 ← canRestore + 文件存在，无目录校验
      → backups.backup(actor, PRE_RESTORE, ...)              ← 快照（写 backupDir ✓）
      → Files.move/copy（以记录路径为源）                      ← R-P2-5 缺口
      → verify + 余额核对 → writeRestoreAudit(actor, ...)     ← R-P1-2 已修复

[回滚] DataSafetyController → VM.rollbackToReplaced(fileName: String)
  → PrivilegedOperationsService.rollbackRestore(actor, ...)
    → RestoreService.rollbackToReplaced
      → findReplacedResidue()                                ← 数据目录 + replaced_ 前缀过滤 ✓
      → backups.adoptOrphan(source, PRE_RESTORE)             ← 注意：来源在数据目录而非备份目录
      → restore(actor, adopted.id(), confirmation)           ← 复用恢复流程

[读取侧] BackupService.list()：Path.of(record.filePath()) 现场核对存在性，缺失标 MISSING（无文件操作，安全）
[系统侧] BackupService.runStartupBackupIfNeeded：仅写 backupDir（DbSnapshot.create 构造路径）✓
```

## 4. 路径来源与合法目录模型（检查点 B/C）

### 4.1 逐方法测绘（10 问）

| 方法 | 输入路径来源 | 绝对路径可能 | 接受 `..` | normalize/toRealPath | 所属目录检查 | symlink/junction | 持久化记录影响 | 文件不存在 | 校验时机 | 多入口差异 |
|---|---|---|---|---|---|---|---|---|---|---|
| `BackupService.adoptOrphan` | VM `resolve(fileName)`；rollback 传 `.replaced_` 路径 | **是** | **是** | ✗ | **✗（R-P2-3）** | 未防护 | 间接（rollback 残留） | verify 返回失败 ✓ | 内容校验在登记**前**；无路径校验 | 双入口：UI 认领 / rollback 内部——**规则却相同**（这正是问题） |
| `BackupService.deleteManually` | 记录 filePath | 是（但被拦） | 是（但被拦） | ✓ canonical | **✓ 双保护** | canonical 解析后比较 ✓ | 是（记录可被篡改——已防） | 允许删记录 | 路径校验在删除**前** ✓ | 与 cleanup 同规则 |
| `BackupService.cleanup` | 记录 filePath | 同上 | 同上 | ✓ | ✓（条件 4） | ✓ | 是（已防） | 删记录本身 | 删除**前** ✓ | — |
| `BackupService.list` | 记录 filePath | 是 | 是 | ✗ | ✗ | 不涉及 | 是 | 标 MISSING（无文件操作）✓ | — | 只读，安全 |
| `RestoreService.restore` | 记录 filePath | **是（R-P2-5）** | **是** | ✗ | **✗** | 未防护 | **是（主缺口）** | requireValidRecord 拒绝 ✓ | 内容校验在复制**后**；路径校验缺位 | 与 rollback 共用同一入口 |
| `RestoreService.requireValidRecord` | recordId → filePath | 是 | 是 | ✗ | ✗ | — | 是 | BusinessException ✓ | — | — |
| `RestoreService.rollbackToReplaced` | `findReplacedResidue()` 结果 | 数据目录内 ✓ | ✗（列表过滤） | ✗（前缀+目录过滤） | ✓（数据目录 + 前缀） | 未防护 | 否（文件系统扫描） | orElseThrow ✓ | 内容校验在文件操作**前**（经 adoptOrphan） | 来源目录与 restore 不同 |
| `PrivilegedOperationsService.adoptBackup/restore/rollbackRestore` | 透传 | — | — | — | —（守卫只管身份） | — | — | — | authorize 在最前 ✓ | — |
| `DataSafetyViewModel.adoptOrphan` | 孤儿表选择项（String） | **是（resolve 语义）** | **是** | ✗ | ✗ | — | — | — | — | UI 来源受限于孤儿列表，但 VM 层不设防 |
| `DbSnapshot.verify` | 任意 Path | — | — | — | — | 跟随打开 | — | 返回失败 ✓ | 只读检查 ✓ | — |

### 4.2 三类合法来源（检查点 C）

**C1 正式登记的备份**：登记行存 `fileName` + `filePath`（绝对路径，`BackupRecord.valid` 于创建时写入）。程序语义上备份文件只存在于 `backupDir`（`requireValidRecord` 的提示语"把文件放回备份目录"即为佐证）。**记录与文件的对应关系应以"登记名 + 备份目录"为准，而非盲信存储的绝对路径。**

**C2 孤立备份**：`orphanFiles()` 扫描边界 = `backupDir` 内 `.db` 结尾且未登记 ✓。认领前内容校验 ✓；认领后 `reverify` 会再校验 ✓；**校验与登记之间存在 TOCTOU 窗口**（verify 与 `sha256Of(file)` 两次读取之间文件可被替换——本地单用户威胁模型下接受为残余风险，见 §5）。当前实现允许软链接/junction 指向目录外文件被认领（无 real-path 检查）。

**C3 `.replaced_` 回滚残留**：识别规则 = 数据目录 + `REPLACED_PREFIX` 前缀 + 精确文件名匹配；来源**严格限于** `findReplacedResidue()` 的扫描结果（程序自己产生的残留）✓；**当前实现没有显式的"来源类型"**——回滚借用 `adoptOrphan`+`restore(recordId)` 通道，这正是"不能简单规定所有恢复来源必须位于 backupDir"的原因：**回滚来源合法地位于数据目录**。伪造 `.replaced_` 文件名 today 的防线 = 内容校验（非 Billing 库被拒）。

**设计原则（任务书要求）**：三类来源路径规则可以不同，但每一种必须有**明确且独立的服务层验证**——当前 C1/C2 共用一条无校验通道、C3 借道 C2，均不满足。

## 5. 绝对路径、穿越、软链接、junction、TOCTOU 风险分析

1. **绝对路径**：`backupDir.resolve("C:\\x\\y.db")` 返回绝对路径——VM 层即可注入；服务层无第二道防线。
2. **`..` 穿越**：`backupDir.resolve("..\\data\\billing.db")` 不规范化 → 越出备份目录。
3. **软链接/junction**：Windows 上 junction 无需特权即可创建；`Files.move/copy` 跟随链接。delete/cleanup 因 `toRealPath` 比较而免疫；adopt/restore 无此防护。**缓解事实**：restore 的目标是"把来源内容复制到库位"，链接指向的若是合法 Billing 库，后果等同恢复那份库；若非合法库，校验拒绝。
4. **TOCTOU**：canonical 校验与 `Files.copy` 之间存在窗口；adoptOrphan 的 verify 与 sha256 之间亦然。本地单用户威胁模型（同一 OS 用户才有权限替换文件）下，攻击者本可直接改库——TOCTOU 不构成提权。**设计决定：接受为显式残余风险，不在本轮引入 open-by-handle 重构**；post-copy 校验 + 自动回滚保留为运行期防线。
5. **持久化记录篡改**：主缺口。`deleteManually` 已证明"记录可被编辑"是真实威胁模型；restore 读取同一条记录却无防线——**这是 R-P2-5 的核心**。

## 6. 普通恢复与 `.replaced_` 回滚的兼容性分析

`rollbackToReplaced` 当前借道 `adoptOrphan`（登记临时记录）→ `restore(adopted.id())` → finally 删临时登记。若简单给 `requireValidRecord`/`restore` 加"必须在 backupDir"校验，回滚来源（数据目录）会被拒——**既有 E-32 功能破坏**（任务书特别警告的场景，已确认成立）。

因此修复必须**拆开两条通道**：普通恢复只信备份目录内的登记备份；回滚保留数据目录残留通道但独立验证。拆除借道后还有一处简化收益：`finally { deleteManually(临时登记) }` 的清理逻辑（及其"恢复后连接已关闭"的容错分支）可整体移除。

## 7. 候选修复方案比较（检查点 E）

**方案 A：分入口执行路径校验**（各入口在自己的语义范围内做 canonical 包含校验）

**方案 B：引入显式恢复来源类型**（以类型区分"登记备份恢复"与"回滚残留恢复"，恢复核心流程按来源类型取源）

| 维度 | 方案 A（分入口校验） | 方案 B（显式来源类型） |
|---|---|---|
| 安全边界 | 三类来源各自独立校验 ✓ | 同 ✓，且"来源类型"成为类型系统事实，杜绝借道 |
| 侵入程度 | 小：`adoptOrphan` +1 校验；`restore` +1 校验；`rollbackToReplaced` 改调内部重载（复用同一流程体） | 中：需重构 restore 的取源方式（recordId → source file），公开 API 形态变化 |
| 历史记录兼容 | ✓（现有记录路径均在 backupDir 内） | ✓ |
| Schema 变更 | **无** | **无**（来源类型是内存内枚举/参数，不落库） |
| 恢复流程影响 | 流程体不动 | 流程体不动，但入口签名变化 |
| 审计归属影响 | 无（R-P1-2 的 actor 传递保持） | 无 |
| 测试影响 | 新增负例即可；既有 T-Rst 系列不变 | 同 + 需覆盖新签名 |
| Windows 兼容 | canonical 用 `toRealPath`（junction 解析后比较）✓ | 同 |

**推荐：方案 A（分入口校验）+ 一处结构内聚化**：

1. `adoptOrphan`：入口处 `canonical(file).getParent().equals(canonical(backupDir))` 不符即拒（与 `deleteManually` 同款，语义改为"只认领备份目录内的孤儿"）。
2. `RestoreService.restore(actor, recordId, confirmation)`：`requireValidRecord` 增加 canonical 包含校验（记录路径必须在 `backupDir` 内）——堵 R-P2-5。
3. `rollbackToReplaced`：不再借道 adoptOrphan+recordId，改为调用**包内私有的 `restoreFromFile(actor, Path residueFile, confirmation)`**——把现有十步流程体原样抽取为该私有方法（唯一变化：源文件路径由调用方传入）；`restore(recordId)` 校验后同样委托它。回滚入口自己的验证 = 数据目录 + 前缀 + **预校验（DbSnapshot.verify，保持现行"坏残留先拒绝"行为）**。
4. 收益：`finally` 临时登记清理逻辑删除；三类来源各自有明确、独立的服务层验证；**无 Schema 变更、无恢复架构变化、审计归属不变（R-P1-2 actor 贯穿保持）**。

**待用户确认的设计决定**：
- D1：restore 取源是否进一步收紧为"忽略记录中的绝对路径、一律以 `backupDir.resolve(record.fileName())` 解析"（更强，彻底消除记录篡改向量；行为变化：记录路径字段退化为展示用途）——推荐**下一轮评估**，本轮先做 canonical 校验（最小）。
- D2：`adoptOrphan` 是否顺带下传 actor 并新增 ADOPT 审计动作（R-P2-3 的审计缺口）——本轮任务书明确"先确定路径安全解决方案，不自动扩展审计功能"，故**不包含在本轮推荐范围**，列为独立决定。

**预计修改文件清单**（实施轮，未实施）：`BackupService.java`（adoptOrphan +1 校验）、`RestoreService.java`（restore/requireValidRecord +1 校验、restoreFromFile 抽取、rollbackToReplaced 改造）、`BackupRestoreTest.java`（新增负例/兼容用例）、可能 `DataSafetyViewModel`（绝对路径/`..` 的 UI 层提前拒绝，可选）。

## 8. 自动化测试矩阵（检查点 D/F）

状态标记：〔已覆盖〕= 既有测试；〔新增〕= 实施轮需新增；〔Windows 实测〕= 需实机验证；〔无法验证〕= 本环境不可行。

| 场景 | 覆盖对象 | 预期 | 状态 |
|---|---|---|---|
| 备份目录内合法文件 | adopt/restore | 正常处理 | 〔已覆盖〕T-Bak-01/T-Rst-01 |
| 普通相对路径 | VM resolve | 只在允许目录内解析 | 〔新增〕（服务层 canonical 后等效覆盖） |
| `../` 目录穿越 | adopt/restore | 拒绝 | 〔新增〕红测→修复→绿测 |
| 绝对路径指向目录外 | adopt | 拒绝 | 〔新增〕 |
| 目录外有效 SQLite 库 | adopt/restore | **不得仅凭完整性接受**（restore 复制后核对仍为最后防线） | 〔新增〕 |
| 符号链接指向目录外 | adopt | 拒绝（canonical 后比较） | 〔Windows 实测〕（`Files.createSymbolicLink` 需开发者模式/特权，测试内创建受限） |
| Windows junction 指向目录外 | adopt/restore | 拒绝或明确安全限制 | 〔Windows 实测〕 |
| 路径不存在 | adopt/restore | 安全失败 | 〔已覆盖〕T-Bak-03b/T-Rst-02b |
| 备份记录路径被篡改 | restore | 安全失败（拒绝，不做文件操作） | 〔新增〕 |
| 文件在校验后被替换 | restore/adopt | TOCTOU 分析；post-copy 校验+回滚兜底 | 〔已覆盖〕运行期防线 + 文档化残余风险 |
| 合法 `.replaced_` 回滚来源 | rollback | **保持可用**（兼容性门槛） | 〔已覆盖〕T-Rst-03 + 〔新增〕改造后回归 |
| 伪造 `.replaced_` 文件名 | rollback | 内容预校验拒绝，不得直接信任 | 〔新增〕 |
| 文件损坏 | adopt/restore | 安全失败 | 〔已覆盖〕T-Bak-03/T-Bak-04b/T-Rst-02 |
| 恢复失败 | restore | 原账本可恢复且无虚假成功审计 | 〔已覆盖〕T-Rst-02 + RestoreAuditAttributionTest |

**开发流程（实施轮）**：先写负例红测（穿越/绝对路径/篡改记录三组）→ 实施方案 A → 全绿 → `mvn -B clean verify` 全量回归（当前基线 843，实施后按新增用例实测）。全程 `@TempDir` 合成账本；junction/symlink 用例以 `Files.createSymbolicLink`/`createLink` 探测可用性，环境不支持则标记〔Windows 实测〕并保留手工验收清单。

## 9. Windows 实机验证计划

1. junction 指向目录外：`mklink /J` 创建 → 认领/恢复 → 预期拒绝（若测试环境无法创建，转手工清单）。
2. 符号链接：`mklink`（需特权）→ 同上。
3. 大小写不敏感路径（Windows 特性）：`BACKUP~1`/大小写混写的记录路径 → canonical 后应视为目录内 ✓（验证不误伤）。
4. 长路径与含空格/中文的备份目录名 → 校验不误伤。
5. 备份目录整体迁移（整树搬移）后恢复/回滚仍可用（两侧 canonical 同步解析）。

## 10. 停止条件与回滚方案

- **停止条件**：实施中发现 canonical 校验与既有记录不兼容（如存在备份目录外合法记录的真实场景）、需要改 Schema、需要动恢复架构、出现新的高危路径 → 立即暂停报告。
- **回滚方案**：实施轮为普通工作区提交（未做前），`git revert`/工作区还原即可；无数据迁移、无 Schema 变更，回滚零残留。

## 11. 待用户确认事项汇总

1. 采纳推荐方案 A（分入口校验 + restoreFromFile 内聚化）？
2. 设计决定 D1（restore 取源是否忽略记录绝对路径）——本轮推荐不做，留待评估？
3. 设计决定 D2（adoptOrphan 的 actor 下传与 ADOPT 审计）——独立授权？
4. Windows 实机验证项（junction/symlink/大小写/长路径）是否纳入实施轮验收门槛？
