# Billing V2.0 — PRIV-GUARD-NEGATIVE-01 守卫负例矩阵实施验收记录

- 实施时间：2026-11-01
- 授权：用户「PRIV-GUARD-NEGATIVE-01 正式测试实施任务书」（R-P2-8 负例矩阵实施；不修生产代码；S10 移交 R-P2-6）
- 基线实测：分支 `phase4-local-intelligence`，HEAD `4a124af`，工作区仅设计文档（未提交），标签 `92f4f0d`、发行包 `2045df44…` 未动；回归基线 865 项全绿
- 设计文档：`BILLING_V2_PHASE4_PRIV_GUARD_NEGATIVE_TEST_DESIGN.md`（2026-11-01 统计复核修订版：16 已有 / 74 新增 / 10 移交）
- 红线遵守：**生产代码零改动**、零 Schema、未触碰真实账本/备份/PIN/P0 现场/私人截图、未提交 Git

---

## 1. Git 基线

实测核对通过（见上）。本轮唯一产品相关产物 = 新测试文件；**生产代码零改动**。

## 2. 最终 100 格矩阵

| 状态 | 覆盖 |
|---|---|
| S1 正向控制 × 10 | 已有覆盖（BackupRestoreTest / ImportExportServiceTest / FamilySecurityTest 等，本轮复用未重写） |
| S2–S9 负例 × 80 | **本轮全部自动化**（新增 `PrivilegedGuardNegativeTest`，80/80 通过） |
| S10 切换后旧上下文 × 10 | 移交 R-P2-6（未执行，如实标注未完成） |

**100 格 = 16 已有（10 正向 + 6 既有负例）+ 74 新增负例格（本轮自动化，含对既有 6 格的副作用补强）+ 10 S10（R-P2-6）。** 无未执行矩阵格被写成通过。

## 3. S2–S9 实际执行的 80 格

`PrivilegedGuardNegativeTest` 十个测试方法各循环 S2–S9 八状态：

- **拒绝断言**：S2 = `BusinessException`（二次验证提示）；S3/S4/S5/S6/S7/S8/S9 = `AccessDeniedException`——80/80 格按预期类型拒绝
- **定位**：每格断言消息含 `操作名 / 状态编号`（如 `deleteBackup / S5`），失败可单格定位
- **例外**：无（80 格全部一次通过；无"未拒绝"、无副作用漂移、无未解释回归）

## 4. 74 个新增覆盖格的测试证据

80 格中 74 格为本轮新增覆盖（6 格为既有覆盖的副作用补强）。代表性证据（全部 80 格同构，逐格见 Surefire 报告 `com.billing.security.PrivilegedGuardNegativeTest`）：

- 未授权上下文（B/D/null/过期/吊销/停用/降级）调用任一特权操作 → `AccessDeniedException`，异常消息含操作名与状态编号
- 二次验证过期管理员 → `BusinessException`（"这项重要操作需要再次验证身份"语义）
- 每格六类副作用快照 before/after **完全相等**（见 §5）

## 5. 原有 6 格的副作用补强 + 六类副作用断言结果

既有 6 格负例（createBackup S2/S9、setDailyBackupEnabled S2/S3/S4/S7）原本仅有拒绝断言；本轮矩阵对全部 80 格（含该 6 格）统一执行六类副作用断言：

| 断言 | 结果 |
|---|---|
| 账单记录数不变 | 80/80 通过 |
| 备份登记行数不变 | 80/80 通过 |
| 备份目录文件清单不变 | 80/80 通过 |
| 导入批次行数不变 | 80/80 通过 |
| 每日备份开关值不变 | 80/80 通过 |
| SUCCESS 审计计数不变 | 80/80 通过 |

**480 项副作用比对全部零差异**——"未授权调用拒绝后不改变业务数据、不创建/删除/覆盖备份、不产生虚假成功审计"逐格实证。

## 6. auditLogs 独立测试结果

管理员正向读取可用 ✓；S3（成员）/S4（访客）/S5（无会话）/S6（过期）/S7（吊销）全部 `AccessDeniedException` ✓。二次验证要求遵循现有设计（只读不做二次验证，未擅自提升）。

## 7. 定向测试结果

`PrivilegedGuardNegativeTest`：**12 个测试方法 / 12 通过 / 0 失败 / 0 错误 / 0 跳过**（80 格矩阵 + auditLogs 独立 + 正向冒烟 + 每方法矩阵后管理员恢复冒烟）。

**实施过程中的测试夹具修正（如实记录，非产品缺陷）**：初版 `prepare(S8/S9)` 对已失效上下文调用 `switchTo`（其内部会话校验必然拒绝）导致 10 个 ERROR——修正为直接以失效上下文作为探针参数（这正是被测拒绝路径本身）。该修正在断言运行之前，不涉及任何生产语义。

## 8. Maven 全量回归结果

最终回归（夹具修复后，2026-11-01 运行）：`mvn -B clean verify` **BUILD SUCCESS**；Surefire XML 实测 **90 套件 / 877 tests / 0 失败 / 0 错误 / 0 跳过**（= 865 基线 + 12 项新增，逐套件解析；整个运行发生在 11 月 1 日——恰为原缺陷的月边界当日，实测通过）。

### 8.1 事件记录 REG-DATE-BOUNDARY-01（先存的月边界测试夹具缺陷，与 R-P2-8 产品逻辑无关）

1. **发现时间**：2026-11-01（跨月后的第一轮全量回归；此前 2026-10-31 23:03 的 865 全绿轮未触发）。
2. **原始失败测试**：`com.billing.ui.TxnListInteractionTest#reportDrilldownAppliesExistingAuthorizedFilters`（`expected: <3> but was: <1>`）。
3. **月边界根因**：夹具 `seed()` 以 `LocalDate.now()` 生成"今天/昨天/前天"三笔买菜支出（TxnListInteractionTest:236–247），钻取按 `YearMonth.from(LocalDate.now())`（当前月）过滤——每月 1–3 日三笔跨月，当月只剩 1 笔。
4. **单独复现证据**：隔离单测复跑（排除执行顺序/其他测试影响）同样 `1 失败`。
5. **实际修改内容**：仅 `TxnListInteractionTest.java`——新增 `FIXTURE_DAY = 2026-10-31` 常量；`seed()` 三笔+工资账单锚定该日；钻取月改 `YearMonth.from(FIXTURE_DAY)`；日期选择器断言改 `FIXTURE_DAY.withDayOfMonth(1)`。**产品代码、其他测试、Schema 零改动**；三笔数据的金额/分类/备注/身份/可见性与断言强度全部保持。
6. **修复后单测**：失败用例单独运行 **1/0/0/0 通过**；全类 **4/4 通过**。
7. **修复后全量回归**：**90 套件 / 877 / 0 / 0 / 0**（见上）——且运行日为 11 月 1 日本身，验证月边界不再触发。
8. **与 R-P2-8 无关的证明**：修改文件仅为该测试夹具；R-P2-8 的 12 项新增测试与 80 格矩阵未受影响（修复前后均 12/12）；失败先于本专项实施存在（10-31 全绿后跨月即失败，与本轮零生产改动无因果）。
9. **初月/月末模拟说明**：固定基准日方案下夹具与查询月份完全脱钩于系统时间，测试不再存在可漂移的日期依赖——无需额外 Clock 模拟即可在任意日期稳定运行。

（注：本事件为测试稳定性修复，**不与 R-P2-8 的权限矩阵混记**——两者是独立事项。）

## 9. 修改文件清单

| 文件 | 改动 |
|---|---|
| `src/test/java/com/billing/security/PrivilegedGuardNegativeTest.java` | 新增（12 方法：80 格矩阵 + auditLogs 独立 + 正向冒烟 ×2） |
| `src/test/java/com/billing/ui/TxnListInteractionTest.java` | REG-DATE-BOUNDARY-01 夹具修复（固定基准日，见 §8.1；与 R-P2-8 权限矩阵分开记录） |
| `docs/phase4/BILLING_V2_PHASE4_PRIV_GUARD_NEGATIVE_TEST_DESIGN.md` | 实现状态标注（§9 后追加实施记录节） |
| `docs/phase4/BILLING_V2_PHASE4_PRIV_GUARD_NEGATIVE_ACCEPTANCE.md` | 本文档（新增） |
| 生产代码 | **零改动** |

## 10. 未解决风险与结论

- **未完成**：S10 十格（R-P2-6 竞态评估）、文件符号链接等 Windows 人工实机清单、两页面 JavaFX 桌面人工验收、Mimosa `scanner_enobufs` 完整扫描。（REG-DATE-BOUNDARY-01 已修复并全绿验证，移出未完成清单。）
- **结论：建议关闭 R-P2-8**——十个特权操作 × S2–S9 的 80 格负例全部自动化通过（含修复后全量回归 877 全绿），既有 6 格完成副作用补强，auditLogs 独立核查通过，生产代码零改动。
- **归档状态：等待授权**——全量回归已恢复全绿；本轮全部改动（R-P2-8 矩阵测试 + 夹具稳定性修复 + 两份文档）**未提交 Git**，待用户单独批准 Git 归档。
