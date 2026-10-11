# 防呆与异常规则落地对照表

> 阶段 14 的交付物：`SAFETY_RULES.md` 里的每条规则，在代码里的落地点与验证方式。
> **每一行都必须指向一个具体的测试、一段代码，或一条明确的人工验证记录**——
> 不允许出现"已实现"这种没有凭据的结论。
>
> 最后更新：2026-09-24（阶段 14）

约定：**验证方式**列中，`T-xxx` 是自动化测试用例名，`人工` 表示需要人手走一遍（阶段 15 的界面走查会集中做）。

---

## 1. 金额防呆（G-01 ~ G-06）

| 编号 | 落地点 | 验证方式 |
| --- | --- | --- |
| G-01 金额必填且 > 0 | `service/validation/Validators.amount` + `Money.requirePositive` + DB CHECK | **T-Money-01**、`TransactionServiceTest`（金额为 0 被拒） |
| G-02 单笔上限 | `Money.MAX_TXN_MINOR` + `requireWithinTxnLimit` + DB CHECK | **T-Money-02**（含"两个上限都有可达的触发路径"） |
| G-03 两位小数不静默舍入 | `Money.ofYuan` 的 scale 校验 | **T-Money-03**（1.234 报错且带原值） |
| G-04 输入清洗 | `Money.parse` + `ui/control/MoneyInput` | **T-Money-04**、`MoneyInputTest` 7 项（全角、千分位、`¥`/`元`、括号负数、无法识别时带原文） |
| G-05 展示与输入一致 | `MoneyField.normalizeOnBlur` + `Money.format` | **T-Money-05** |
| G-06 金额运算无浮点 | 架构测试 | **T-Arch-01**（阶段 11 还拦下过一处 `double` 图表转换，改为把 `BigDecimal` 交给 JavaFX） |

## 2. 重复与并发防呆（G-07 ~ G-11）

| 编号 | 落地点 | 验证方式 |
| --- | --- | --- |
| G-07 保存幂等 | `TransactionService.create` 先查 `submit_token` + DB 唯一索引 | **T-Txn-08**、**T-UI-08**（"双击保存只产生一笔"，断言数据库里真的只有一笔） |
| G-08 防重复点击 | `TxnEditController` 提交期间禁用按钮并显示"保存中…" | **T-UI-08**（断言的是结果而不是按钮状态：即使守卫被绕过也只产生一笔） |
| G-09 疑似重复提示 | `TransactionService.findDuplicate` + `remarkSimilarity` + `SaveConfirmDialog` | `TransactionServiceTest`（重复检测）、**T-UI-10**（先不写库，确认后才写） |
| G-10 导入重复 | `ImportService.detectDuplicates`（文件内 + 与库中） | **T-Imp-04b / T-Imp-04c** |
| G-11 异常金额确认 | `TransactionService.abnormalAmount`（阈值 + 同分类均值倍数） | **T-Txn-09**、`ErrorCodesAndSettingsTest`（阈值可配置） |

## 3. 时间防呆（G-12 ~ G-14）

| 编号 | 落地点 | 验证方式 |
| --- | --- | --- |
| G-12 异常日期确认 | `TransactionService.abnormalDate` | **T-Txn-10**（2099 年触发确认） |
| G-13 时间格式统一 | `infra/Formatters` + DB GLOB CHECK + `Validators.txnTime` | **T-DB-08**（时间格式非法被 GLOB 拒绝） |
| G-14 系统时间异常 | `BackupService.detectClockSkew` + 启动提示 | **T-Bak-06**（回拨告警，且仍正常备份） |

## 4. 余额与账户防呆（G-15 ~ G-19）

| 编号 | 落地点 | 验证方式 |
| --- | --- | --- |
| G-15 余额不可直接编辑 | `AccountService.UpdateCommand` 不含余额字段 | **T-Acc-01**（API 层面即无法改余额） |
| G-16 初始余额修改受限 | `AccountService.update` 检查账单引用 | **T-Acc-02**（拒绝并引导用「余额调整」） |
| G-17 余额转负确认 | `TransactionService.negativeBalance` | **T-Txn-11**（确认后允许，余额为负） |
| G-18 余额一致性检测与修复 | `IntegrityChecker` 余额重算 + `AccountService.verifyBalances/recalculateBalances` | **T-Acc-04**（篡改后报出差异、修复后为 0 且不产生账单） |
| G-19 余额变更唯一入口 | `LedgerEffects` + `AccountRepository.applyBalanceDelta` | **T-Arch-02**、**T-Arch-09**（元↔分只在 Money 与 repository） |

## 5. 删除与引用保护（G-20 ~ G-27）

| 编号 | 落地点 | 验证方式 |
| --- | --- | --- |
| G-20 账单禁止物理删除 | DB 触发器 ABORT + 界面只提供"作废" | `DbConstraintsTest`（删除账单被拒）、**T-Txn-05**（作废后账单仍在） |
| G-21 作废必须填原因 | `TransactionService.voidTxn` 校验 + `VoidReasonDialog` | `TransactionServiceTest`（空白原因抛 `ValidationException`） |
| G-22 分类有引用只能停用 | `CategoryService.deleteIfUnused` / `deactivate` | **T-Cat-03 / T-Cat-05**、`CategoryAndMemberServiceTest` |
| G-23 账户有引用只能停用 | `AccountService.deleteIfEmpty` | **T-Acc-07** |
| G-24 成员有引用只能停用 | `MemberService.deactivate` | **T-Mem-02**、`CategoryAndMemberServiceTest` |
| G-25 停用对象不可用于新记账 | `isSelectable()` + Service 校验 | **T-Txn-15**、`TransactionServiceTest`（停用账户/分类/成员被拒） |
| G-26 系统分类保护 | `Category.isLocked()` + Service 与 DB 双重拒绝 | **T-Cat-04** |
| G-27 保底结构不可破坏 | DB 触发器 + Service（最后一个账户、默认成员） | **T-Acc-06**、**T-Mem-02** |

## 6. 事务与批量（G-28 ~ G-31）

| 编号 | 落地点 | 验证方式 |
| --- | --- | --- |
| G-28 转账原子 | `TxManager` 单事务 + `LedgerEffects` | **T-Txn-01**（用真实 CHECK 失败注入，断言两账户余额与账单全部回滚） |
| G-29 修改账单原子 | 同上（差值算法） | **T-Txn-02 / T-Txn-03 / T-Txn-04** |
| G-30 导入单事务零写入 | `ImportService.execute` 单事务 + 失败登记 | **T-Imp-05**（320 行里第 300 行失败 → 数据库零新增） |
| G-31 批量操作影响面确认 | `TxnListViewModel.describeSelection` + `voidBatch` 事前快照 | **T-UI-14**（影响面逐笔统计、跨分页不少报——BUG-023 的回归） |

## 7. 备份与恢复（G-32 ~ G-36）

| 编号 | 落地点 | 验证方式 |
| --- | --- | --- |
| G-32 危险操作前快照 | `SafetySnapshotService.beforeOperation`（批量作废 / 导入 / 余额重算 / 恢复） | **T-Bak-01**、`ImportExportServiceTest`（导入前自动生成快照） |
| G-33 恢复三重保护 | `RestoreService`（预快照 + 手输「恢复」 + 失败自动回滚） | **T-Rst-01 / T-Rst-01b / T-Rst-02**（含失败注入后断言数据库仍是操作前那一份） |
| G-34 备份清理六条件 | `BackupService.cleanup` | **T-Bak-02**（越界路径不删、手工与升级前备份不删、当前库不删） |
| G-35 备份必须校验 | `DbSnapshot.verify` + `BackupService.reverify` | **T-Bak-03**（人为改坏 → CORRUPT 且不可恢复） |
| G-36 数据库异常不静默继续 | `Launcher` 阻断式启动 + `StartupNotices` | `IntegrityCheckerTest`、`MigratorTest`；启动链路人工复验（阶段 13 门） |

## 8. 运行环境（G-37 ~ G-41）

| 编号 | 落地点 | 验证方式 |
| --- | --- | --- |
| G-37 单实例锁 | `SingleInstanceLock` | `SingleInstanceLockTest` 4 项（含"第二个实例被拦截"） |
| G-38 云同步/网络盘警告 | `AppPaths.detectRisks` + `StartupNotices` | `AppPathsTest` 10 项、启动提示人工复验 |
| G-39 只读目录回退（必须显式提示） | `AppPaths` 三级解析 + `StartupNotices.showFallbackNotice`（阻断式对话框）+ 状态栏长期显示数据位置 | `AppPathsTest`、**人工**（阶段 4 走查记录） |
| G-40 磁盘空间检查 | `AppPaths` 低空间警告 + `BackupService.requireSpace`（备份前 < 3 倍即中止） | `AppPathsTest`；`BackupRestoreTest`（备份目录不可用时明确报错） |
| G-41 拒绝降级打开 | `Migrator` 版本检查 | `MigratorTest`（schema 高于程序支持版本时拒绝启动） |

## 9. 交互与文案（G-42 ~ G-48）

| 编号 | 落地点 | 验证方式 |
| --- | --- | --- |
| G-42 未保存修改离开提示 | `PageController.canLeave()`（新协议）+ `TxnEditViewModel.hasUnsavedChanges()` + `ShellController.select` 拦住切换并退回导航高亮 | **阶段 14 新增**：`SafetyRulesUiTest` 5 项（空白表单不算脏、填了算脏、改回原样不算脏、保存后不算脏、编辑既有账单改一个字段算脏） |
| G-43 危险操作视觉区分 | `ConfirmDialogs.confirmDangerous`：危险按钮加 `danger-button` 样式、**取消按钮为默认按钮且获得焦点**、危险按钮不与主按钮相邻 | **阶段 14 修正**（原代码取了取消按钮却从未使用，回车会命中危险按钮）；**人工**走查确认视觉 |
| G-44 禁止成功弹窗轰炸 | 成功走 `ToastCenter`（2 秒）；模态框只用于危险操作与失败 | **人工**（阶段 15 走查）；代码约定写在 `ToastCenter` 类注释里 |
| G-45 错误文案说人话 | `UiErrors` 四段式（发生了什么/为什么/建议/错误编号） | **T-Err-01**（`UiErrorsTest` 断言不含类名、SQL、堆栈关键字） |
| G-46 输入长度限制 | `Validators.name/remark`（30 / 200 字）+ DB CHECK | `Validators` 相关用例、`DbConstraintsTest`（备注超长被拒） |
| G-47 表单键盘可用 | `Ctrl+N` / `Esc` / `Tab` 顺序 | ⚠️ **未实现**（当前 Enter 保存可用，快捷键未接线）→ **阶段 15** |
| G-48 日期选择器防呆 | `ui/control/DateInput`（严格解析）+ `DateField`（非法输入清空值并标红，**不静默沿用旧值**） | **阶段 14 新增**：`DateInputTest` 7 项（不存在的日期被拒、闰年、五种写法、空文本、提示带原文） |

---

## 10. 异常场景（E-01 ~ E-32）

| 编号 | 场景 | 落地点 | 验证方式 |
| --- | --- | --- | --- |
| E-01 | 金额为空 | `Validators.amount` | **T-Money-01** |
| E-02 | 金额 0 / 负数 | 同上 | **T-Money-01** |
| E-03 | 金额超大 | `Money.requireWithinTxnLimit` | **T-Money-02** |
| E-04 | 三位小数 | `Money.ofYuan` | **T-Money-03** |
| E-05 | 非法字符 | `Money.parse` | **T-Money-04**（带出原文） |
| E-06 | 备注超长 | `Validators.remark` + DB CHECK | `DbConstraintsTest` |
| E-07 | 未选分类 | `TransactionService.validate` | `TransactionServiceTest` |
| E-08 | 选了停用对象 | `isSelectable()` | `TransactionServiceTest`（停用账户/分类被拒） |
| E-09 | 转账同账户 | `validate` | `TransactionServiceTest` |
| E-10 | 转账缺转入 | `validate` | `TransactionServiceTest` |
| E-11 | 分类类型不符 | `validate` + DB 触发器 | `TransactionServiceTest`、`DbConstraintsTest` |
| E-12 | 已作废账单被修改 | `TransactionService.update` | `TransactionServiceTest`（"修改已作废的账单被拒绝，并指引先撤销作废"） |
| E-13 | 并发作废 | `markVoid` 影响行数 0 → 明确报错 | **T-Txn-07** |
| E-14 | 删除仍被引用的对象 | 各 Service 的删除保护 | **T-Acc-07 / T-Cat-05 / T-Mem-02** |
| E-15 | 首次运行建库 | `Migrator` + `FirstRunInitializer` | `MigratorTest`、`SeedDataTest` |
| E-16 | 数据库被占用 | `busy_timeout=5000` + `DbException` 友好文案 | `ConnectionManagerTest`；**人工**（用外部工具独占文件后重试） |
| E-17 | 数据库损坏 | `quick_check` → G-36 阻断 | `IntegrityCheckerTest` |
| E-18 | 目录只读 | `AppPaths` 回退 + 提示（G-39） | `AppPathsTest` |
| E-19 | 写入时磁盘满 | 事务回滚 + 明确报错 | ⚠️ **人工**（无法在自动化环境可靠制造；阶段 16 的崩溃测试会用磁盘配额尝试） |
| E-20 | WAL/-shm 残留 | SQLite 自身恢复 + `IntegrityChecker` | `ConnectionManagerTest`（WAL 模式与 checkpoint） |
| E-21 | 文件被外部替换/版本不匹配 | G-41 | `MigratorTest` |
| E-22 | 备份目录不可写 | `DbSnapshot.requireWritable` + `BackupService.requireSpace` | `BackupRestoreTest`（备份目录不可用时明确报错并登记 FAILED） |
| E-23 | 文件类型不支持 | `TabularReaders` + 文件选择器过滤 | `ImporterParserTest.rejectsUnknownFormat` |
| E-24 | 文件加密/损坏 | `ExcelParser` / `CsvParser` 的兜底报错 | **阶段 14 新增**：`ImporterParserTest.brokenExcelFileGivesReadableError`（报错里不出现异常类名，并建议另存为） |
| E-25 | 表头不匹配/缺列 | 向导的映射步骤 + `suggestMapping` 猜不出来就不猜 | `ImportExportUiTest.doesNotGuessUnknownColumns` |
| E-26 | 部分行非法 | `ImportPreview` 逐行错误 + 有错误行禁止导入 | **T-Imp-04 / T-Imp-10** |
| E-27 | 超大文件（> 10 万行） | 当前：> 64MB 明确拒绝并建议拆分；**无分块进度条与取消** | ⚠️ **部分实现** → 阶段 15（见下"尚未落地的三项"） |
| E-28 | 导入中途取消 | **未实现**（没有取消按钮；事务设计保证"不取消也不会写一半"） | ⚠️ **未实现** → 阶段 15 |
| E-29 | 记账瞬间被杀 | WAL + `synchronous=FULL` + 单事务 | ⚠️ **未实现（自动化）** → 阶段 16 的 fork JVM 强杀测试 |
| E-30 | 转账/修改瞬间被杀 | 同上 | ⚠️ 同上 → 阶段 16 |
| E-31 | 导入瞬间被杀 | 单事务 → 整批不存在；`import_batch` 连 RUNNING 记录都不会留下（**比设计更好**：没有需要清理的残留） | ⚠️ → 阶段 16；这条差异已记录在下方 |
| E-32 | 恢复/备份瞬间被杀 | 恢复：`.replaced_` 残留检测已实现（`detectResidueNotice` + 界面回滚入口）；备份：半成品文件会出现在"未纳入管理的文件"里，用户可体检后决定 | ✅ 一半已实现（`BackupRestoreTest`）；⚠️ fork JVM 版本的强杀验证 → 阶段 16 |

---

## 11. 尚未落地的三项（明确记录，不留含糊）

| 规则 | 现状 | 计划 | 为什么现在不做 |
| --- | --- | --- | --- |
| **G-47 快捷键** | Enter 保存可用；`Ctrl+N` / `Esc` / `Tab` 顺序未接 | 阶段 15（UI 优化） | 快捷键的验收标准是"键盘全流程记账"，它需要与焦点顺序、缩放一起走查，单独做一遍会返工 |
| **E-27 大文件进度与取消** | > 64MB 明确拒绝；10 万行可解析但无进度条、不可取消 | 阶段 15 | 家庭账单文件通常几百行；先保证"不崩、不猜、报错清楚"，再优化交互 |
| **E-28 导入取消** | 未实现 | 阶段 15（与 E-27 一起做） | 没有取消按钮也不会写坏数据（单事务），因此优先级低于"进度可见" |

**关于 E-29 ~ E-32 的说明**：这四条都要求"进程被强杀"的场景，必须用独立 JVM 才能真实复现（在主测试进程里 `halt()` 会把整个测试跑挂）。它们在 `TEST_PLAN.md` 里属于 T-Crash 系列，归入阶段 16 的测试强化。

**E-31 的一处设计差异**：设计稿预期"导入中被杀 → `import_batch` 停在 `RUNNING`，重启后提示可清理"。实际实现里批次记录与账单在<b>同一个事务</b>内写入，因此进程被杀时连批次记录都不会留下——没有需要清理的残留，比设计预期更干净。这条差异是刻意的（单事务是 G-30 的要求），记录在此以免日后被误认为是缺陷。

---

## 12. 本阶段（14）实际动过的东西

| 规则 | 改了什么 | 为什么原来的不算数 |
| --- | --- | --- |
| G-42 | 新增 `PageController.canLeave()` 协议、`TxnEditViewModel.hasUnsavedChanges()`（与打开时的命令快照比较）、`ShellController` 在切换前询问并在用户取消时退回导航高亮 | 原来根本没有"离开前确认"这条路：填了一半的账单切页就没了 |
| G-43 | `ConfirmDialogs.confirmDangerous` 把取消按钮设为默认按钮并请求焦点、危险按钮显式 `setDefaultButton(false)` | 原代码取了取消按钮却从未使用，注释写着"默认焦点落在取消上"而实际回车命中的是危险按钮——**注释与行为不一致比没有注释更危险** |
| G-48 | 新增 `DateInput`（严格解析，含闰年与月长判断）与 `DateField`（非法输入清空值并标红），替换全部 6 处 `DatePicker` | JavaFX 的 `DatePicker` 在输入无法解析时会**保留旧值**：用户改了日期却按旧日期保存，属于静默错误 |
| E-24 | 补一条损坏 Excel 的用例 | 原来没有验证"坏文件是否给出可读报错" |
