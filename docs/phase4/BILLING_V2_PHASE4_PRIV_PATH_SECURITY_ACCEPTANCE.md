# Billing V2.0 — PRIV-PATH-SECURITY-01 路径安全实施验收记录

- 实施时间：2026-10-31
- 授权：用户「PRIV-PATH-SECURITY-01 受控实施任务书」（批准方案 A：分入口路径校验 + 最小必要恢复流程内聚化；D1 暂缓、D2 暂缓）
- 基线：HEAD `fa96e43`（实施前实测核对通过；标签 `92f4f0d` 与发行包 `2045df44…` 未动）
- 设计文档：`BILLING_V2_PHASE4_PRIV_PATH_SECURITY_DESIGN.md`
- 红线遵守：未改 Schema、未动恢复核心架构、未触碰真实账本/备份/PIN/P0 现场/私人截图、未提交 Git

---

## 1. 修复前红测证据（PathBoundarySecurityTest，9 项中 7 项红）

全部 7 项边界违规场景在修复前**被接受**（`Expected BusinessException to be thrown, but nothing was thrown`）：

| # | 场景 | 修复前实际行为 |
|---|---|---|
| ① | 认领备份目录外绝对路径（合法备份副本） | 成功登记进备份台账 |
| ② | 认领 `..` 穿越路径（`backup\..\..\outside`） | 成功登记 |
| ③ | 认领目录外**合法 Billing 库**（独立完整账本） | 成功登记（内容校验通过即收） |
| ④ | 恢复被篡改为目录外绝对路径的记录 | 通过 requireValidRecord（canRestore + 文件存在） |
| ⑤ | 恢复包含 `..` 穿越的记录路径 | 同上 |
| ⑥ | 恢复目录外**内容完整且余额一致**的合法 Billing 库 | 复制到库位并通过全部校验（越界接受） |
| ⑦ | 认领经**目录 junction**（`mklink /J`，无需特权）指向目录外的合法库 | 成功登记（内容校验经 junction 通过） |

2 项绿基线修复前后均通过：目录内合法孤儿认领 ✓、记录路径大小写变体不误伤 ✓。

**测试夹具备注**：所有越界来源均为隔离合成产物（`@TempDir` 内复制/建库/直接 UPDATE `backup_record.file_path`）；威胁模型与 `deleteManually` 注释一致（"记录里的路径是可以被改的"）。

## 2. 最终代码修改文件（3 个，均为最小改动）

| 文件 | 改动 |
|---|---|
| `BackupService.java` | ① `adoptOrphan` 入口加真实路径包含校验（canonical 后必须位于备份目录内，拒绝消息带业务出路）；② `requireValidRecord` 在 canRestore 之后、文件存在检查之前加同款校验（R-P2-5）；③ 新增 `appVersion()` 只读访问器（回滚来源元数据构造用，语义逐字段保持） |
| `RestoreService.java` | ③ 恢复流程体抽取为私有 `restoreFromFile(actor, backupFile, record, sourceAppVersion)`（十步流程、PRE_RESTORE、余额核对、失败自动回滚**逐行保持**）；`restore(actor, recordId, confirmation)` = 强确认 + requireValidRecord（含新校验）+ 委托；`rollbackToReplaced` 改为：残留匹配（数据目录 + 前缀 + 精确名）→ **真实路径边界校验（复核补充：toRealPath 父目录必须等于数据目录）** → **内容预校验（保持"坏残留先拒绝"）** → 强确认 → **内存内来源元数据**（不登记）→ `restoreFromFile`；`writeRestoreAudit` 增加 `sourceAppVersion` 参数（登记路径=备份时版本、回滚路径=当前版本——与改造前 adoptOrphan 构造的临时记录逐字段一致）；新增私有 `canonical()` 助手 |
| 无其他生产文件改动 | ViewModel 层未改（服务层校验成立后 UI 来源不再是安全边界）；`DataSafetyViewModel` 的遗留分支维持 P1 验收时"测试可达、应用内不可达"的结论 |

**D1 暂缓执行**：记录绝对路径仍是取源依据，仅新增真实目录边界校验（授权口径）。**D2 暂缓执行**：`adoptOrphan` 的 actor 下传与 ADOPT 审计未实施。

## 3. 路径安全边界（实施后）

| 入口 | 服务层验证（全部在文件操作之前） |
|---|---|
| 认领 `adoptOrphan` | 真实路径（`toRealPath`，junction/symlink 解析后）父目录必须等于备份目录；绝对路径/`..`/链接逃逸 → `BusinessException("…不在备份目录内…")` |
| 普通恢复 `restore(recordId)` | 强确认词 → `requireValidRecord`（canRestore + 真实路径必须位于备份目录内 + 文件存在）→ 委托流程体 |
| 回滚 `rollbackToReplaced(fileName)` | 残留列表匹配（数据目录 + `replaced_` 前缀 + 精确名）→ 内容预校验（坏残留先拒绝）→ 强确认词 → 委托流程体 |
| 清理/手动删除 | 既有六条件与双保护不变（本轮回归确认未回归） |

## 4. 普通恢复与回滚兼容证明

- `BackupRestoreTest` 19 项全绿：**T-Rst-03（合法 `.replaced_` 回滚）在重构后保持通过**；T-Rst-01/01b/02/02b/04（恢复往返、确认词、失败自动回滚、不可用拒绝、版本记录）全部不回归
- `RestoreAuditAttributionTest` 4 项全绿：R-P1-2 的 RESTORE 归属（登记恢复与回滚恢复两条路径）在改造后保持 `identity:<adminId>`
- 行为对照（抽取前后）：十步流程逐行保持；唯一差异 = 回滚不再产生临时 `backup_record` 行及其配套"临时登记"BACKUP_DELETE 审计行（该行仅描述临时登记自身生命周期；回滚本体审计 = PRE_RESTORE 行 + RESTORE 行，均保留）；校验顺序微调 = 回滚的内容预校验先于强确认检查（与改造前 adoptOrphan→confirmation 的顺序一致，两者都在任何文件操作之前）

## 5. 定向测试与全量回归

- 修复前红测：**7 失败 / 2 通过**（7 项越界全被接受）
- 修复后定向：`PathBoundarySecurityTest` **10/10**、`BackupRestoreTest` 19/19、`RestoreAuditAttributionTest` 4/4、`RoleChangeSessionSecurityTest` 9/9（**42/42**）
- 全量 `mvn -B clean verify`：**BUILD SUCCESS**；Surefire XML 实测 **88 套件 / 853 tests / 0 失败 / 0 错误 / 0 跳过**（= 843 基线 + 10 项新增，逐套件解析）

## 6. Windows 实机验证结果（检查点 E）

| 场景 | 结果 |
|---|---|
| 目录 junction 指向目录外（`mklink /J`，无需特权） | **实测通过**：认领被目录校验拒绝，零登记 |
| 记录路径大小写变体 | **实测通过**：canonical 归一后不误伤（同目录同文件仍可恢复） |
| 文件符号链接（需特权） | **环境不支持**（本环境 `createSymbolicLink` 被拒、文件 junction 不可行）→ 转人工实机验收清单（目录 junction 已实测，防护机制同源：`toRealPath`） |
| 路径含空格/中文 | **未实测**（TempDir 名称为随机 ASCII；业务校验基于 canonical 比较，理论无影响）→ 列入人工清单 |
| 超长路径（>260 字符） | **未实测** → 列入人工清单 |
| 合法备份目录整体迁移 | **未实测**（canonical 两侧运行期同步解析，设计上兼容）→ 列入人工清单 |
| 合法数据目录残留回滚 | **实测通过**（T-Rst-03） |

## 7. 未解决的残余风险

1. **TOCTOU**：canonical 校验与 `Files.copy` 之间的替换窗口——本地单用户威胁模型下不构成提权；post-copy 校验 + 自动回滚为运行期防线。已文档化，接受。
2. **D1 暂缓**：记录绝对路径仍为取源依据（已有 canonical 校验拦截越界）；"忽略记录路径、按登记名解析"的更强形态留待评估。
3. **D2 暂缓**：adoptOrphan 仍无 actor 下传与 ADOPT 审计（操作不可追溯，但入口有 authorize 守卫 + 拒绝有业务消息）。
4. **人工实机清单**：文件符号链接、空格/中文路径、超长路径、目录整体迁移。

## 8. 结论

**建议关闭 R-P2-3 与 R-P2-5**：红测 7 项精确复现 → 分入口最小修复（3 文件）→ 9/9 定向绿 + 41/41 相关全绿 + 全量 852/0/0/0 → 合法恢复与回滚兼容性证明完整 → 无 Schema/架构变更。剩余 P2（R-P2-4/6/8）与桌面专项验收维持待办。

本轮全部改动**未提交 Git**，待用户最终验收与归档授权。
