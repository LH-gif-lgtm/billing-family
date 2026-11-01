# Billing V2.0 — F-4 备份路径迁移兼容性验收

日期：2026-11-01  
分支：`phase4-local-intelligence`  
授权基线：`fb9e15d0d803a6e6c5b135352089a0242d1fd1ef`  
性质：最小范围生产代码修复 + 测试加固 + 定向/全量/克隆验收  
状态：**F-4 归档记录；T12-A/T12-B 按 PHASE4-F4-ARCHIVE-01 任务书明确采用 NOT TESTED 残余口径**

---

## 1. Git 基线

| 项 | 实测 |
|---|---|
| 分支 | `phase4-local-intelligence` |
| HEAD | `fb9e15d0d803a6e6c5b135352089a0242d1fd1ef` |
| 工作区起始 | 干净 |
| 暂存区起始 | 空 |
| 旧标签 | `billing-phase4-complete` → `92f4f0d` |
| 旧发行包 SHA-256 | `2045df44a0b842f43ce512061e0133a94f306a7488a69b0bf8cb2688a6b6cfb5` |
| Schema | V2，零修改 |
| RestoreService | 零修改 |
| 正式发行包 | 未修改 |

## 2. 第一手源码审查

- `BackupService.backup()` 以 `file.toAbsolutePath().toString()` 写入 `BackupRecord.filePath`。
- `BackupRecord` 的 `filePath` 是普通字符串；`backup_record.file_path` 为 `TEXT NOT NULL`。
- `BackupService.list()` 用 `Path.of(record.filePath())` 判断文件是否存在；旧路径缺失时标记 `MISSING`。
- `BackupService.requireValidRecord()` 要求 canonical 旧路径位于当前 `backupDir` 内，并验证普通文件。
- `RestoreService.restore()` 直接使用 `Path.of(record.filePath())`。
- `BackupService.orphanFiles()` 以 `fileName` 判断“已登记”，迁移后的同名文件因此不会出现在孤儿列表。
- `adoptOrphan()` 只接受当前备份目录内的文件；`deleteManually()` 对旧路径直接拒绝。
- `AppPaths` 在 `data.dir` 变化后重新计算 `backupDir`；`AppServices.create` 在 JavaFX 启动前、登录前完成服务装配。

**缺陷结论：** 迁移后旧记录仍在，但恢复被路径边界拒绝；同名新文件不会出现在孤儿列表，旧记录也无法通过 UI 删除，因此没有受支持的重新登记路径。

## 3. 原始缺陷复现（红测）

新增 `BackupPathMigrationReconciliationTest`，修复前运行：

- 17 项中 **4 failures + 3 errors**；全部正路径迁移场景以业务异常失败：
  `BusinessException: 这条记录的路径不在备份目录内（…旧绝对路径…），拒绝恢复。`
- 负例（候选缺失、SHA 不匹配、SHA 缺失/非法、路径穿越、目录候选、同名歧义）通过。

这证明修复前不是编译失败，而是真实的迁移恢复失败。

## 4. 修复方案与最终实现

在 `AppServices.create` 构造 `BackupService` 后调用一次：

`BackupService.reconcileMigratedBackupPaths()`

规则：

1. 旧路径仍位于当前 `backupDir` → 不处理。
2. 旧路径不在当前 `backupDir`：
   - `fileName` 必须是单一安全文件名，拒绝 `.`、`..`、`/`、`\`、绝对路径、盘符相对路径；
   - 当前 `backupDir.resolve(fileName)` 必须是普通文件，拒绝符号链接与目录；
   - canonical 候选必须位于当前 `backupDir`，且父目录等于备份目录；
   - 记录 `sha256` 必须存在且匹配 `^[0-9a-fA-F]{64}$`；
   - 候选文件 SHA-256 必须与记录指纹一致（大小写不敏感比较）；
   - 只有全部通过才更新 `backup_record.file_path`；文件名、指纹、类型、创建时间等不变。
3. 候选缺失、SHA 不匹配、文件名非法、路径越界、信息不完整 → 保留原记录，仅记日志。
4. 同名记录多于一条 → 跳过全部，不任意选择。
5. 旧状态为 `MISSING` 时，路径更新后重新校验，恢复可用状态。
6. 所有异常按记录捕获并记日志，不阻塞启动。

**生命周期：** `AppServices.create` 在 Launcher 主线程、JavaFX 未启动、登录未发生时执行；只读取备份记录/本地文件并更新路径元数据，不恢复/删除/读取账本，不需要用户身份，不阻塞 FX 线程。正常启动旧路径已在当前备份目录内，零工作。

## 5. 实际修改文件清单

生产代码（4）：

- `src/main/java/com/billing/app/AppServices.java`
- `src/main/java/com/billing/backup/BackupService.java`
- `src/main/java/com/billing/domain/BackupRecord.java`
- `src/main/java/com/billing/repository/BackupRecordRepository.java`

测试（1）：

- `src/test/java/com/billing/backup/BackupPathMigrationReconciliationTest.java`

零修改：

- `RestoreService.java`
- Schema/Migrator/V1__init.sql/V2__family_security.sql
- `pom.xml`
- 正式发行包、标签、历史文档

## 6. 路径安全验证

- 拒绝 `../evil.db`、`..\evil.db`、绝对路径、目录候选。
- `canonical` 必须位于当前备份目录。
- 候选父目录必须等于 canonical 备份目录（避免字符串前缀 `backup` / `backup-evil`）。
- `Files.isSymbolicLink` + `Files.isRegularFile(..., NOFOLLOW_LINKS)` 拒绝符号链接/目录。
- 未放宽 `requireValidRecord()`；未修改 RestoreService 核心流程。

## 7. SHA-256 验证

- 复用 `BackupService.sha256Of`（与创建备份同一算法）。
- 记录 SHA 必须为 64 位十六进制；缺失/非法直接拒绝。
- 候选 SHA 必须与记录值一致，允许大小写差异，不改变哈希内容。
- 不凭文件名、文件大小或旧路径建立信任。

## 8. 数据库更新一致性

`BackupRecordRepository.updateFilePath(id, expectedOldPath, newPath)`：

- SQL 参数绑定；
- 只更新 `file_path`；
- 带旧路径条件，避免并发覆盖；
- 返回是否恰好更新一行；失败仅记日志，原记录保持。

## 9. 幂等性验证

T15 连续启动：第一次旧路径→新路径；第二次、第三次路径不变，记录数不变，无重复记录/重复成功审计。正常启动不产生写入。

## 10. 测试矩阵

| 编号 | 场景 | 状态 |
|---|---|---|
| T01 | 未迁移不改路径 | PASS |
| T02 | 旧路径不存在，SHA 匹配重定位 | PASS |
| T02b | 旧状态 MISSING，重定位后重新校验 | PASS |
| T03 | 旧路径仍存在，仍识别当前副本 | PASS |
| T04 | 候选不存在，保持记录 | PASS |
| T05/T13 | SHA 不匹配/同名不同内容拒绝 | PASS |
| T06 | SHA 缺失拒绝 | PASS |
| T07 | SHA 格式非法拒绝 | PASS |
| T08 | `../` 文件名拒绝 | PASS |
| T09 | `..\` 文件名拒绝 | PASS |
| T10 | 绝对路径文件名拒绝 | PASS |
| T11 | 候选为目录拒绝 | PASS |
| T12-A | 外部符号链接（SHA 匹配） | **NOT TESTED**（当前 Windows 进程无 `SeCreateSymbolicLinkPrivilege`，`Files.createSymbolicLink` 抛出“客户端没有所需的特权”；测试通过 Assumptions 明确跳过，不是 PASS） |
| T12-B | 内部符号链接（SHA 匹配） | **NOT TESTED**（同上；源码有 `isSymbolicLink`/NOFOLLOW 拒绝逻辑，但没有实际执行证据） |
| T14 | 同名记录歧义不任意选择 | PASS（两条记录路径/元数据均不变） |
| T15 | 连续启动幂等 | PASS |
| T16 | 更新数据库失败 | PASS（SQLite 触发器 ABORT；原记录完整保留） |
| T16-B | 单条失败隔离 | PASS（一条保持旧路径，另一条成功重定位） |
| T17 | 重定位后恢复 | PASS |
| T18 | 重定位后手工删除 | PASS |
| T19 | 重定位后自动清理 | PASS |
| T20 | PRE_RESTORE 记录 | PASS |
| T21 | 不重复登记 | PASS（三次重启后 ID/文件名/路径不变，记录数 1） |
| T22 | 迁移后新备份共存 | PASS |

## 11. 红绿测试证据

- 红：`mvn -B -Dtest=BackupPathMigrationReconciliationTest test` 修复前 17 项：4 failures + 3 errors，全部为旧路径边界拒绝。
- 绿（实施轮）：修复后 19/19 通过（新增 T02b/T19）。
- 加固轮：新增 T12-A/T12-B、T16-A/T16-B、T21，共 **24 项**；实际执行 **22 PASS / 2 SKIPPED**，0 failures/errors。
- 定向（9 类）：**125 tests / 0 failures / 0 errors / 2 skipped**。

## 12. 定向测试结果

```
BackupPathMigrationReconciliationTest 24 (22 pass, 2 skipped: T12-A/T12-B)
BackupRestoreTest 19/19
RestoreAuditAttributionTest 4/4
PathBoundarySecurityTest 10/10
BackupSettingAuditTest 12/12
PrivilegedGuardNegativeTest 12/12
SessionRaceSecurityTest 11/11
ImportExportServiceTest 23/23
ExportActorBindingTest 10/10
总 125 tests，0 failures/errors，2 skipped
```

T16-A/T16-B 均通过；T12-A/T12-B 未执行。

## 13. 全量测试结果

`mvn -B clean verify`：

- **93 suites / 922 tests / 0 failures / 0 errors / 2 skipped**
- `BUILD SUCCESS`
- 历史基线 917 + 加固新增 5 = 922；未删除/禁用/弱化既有测试。
- 2 skipped 仅为 T12-A/T12-B，未计入 PASS。

## 14. 克隆验收

工作区快照克隆（HEAD `fb9e15d`，复制 4 个生产文件 + 最终测试文件；验收文档不参与编译）：

- 代码/测试文件 SHA-256 5/5 一致；
- 克隆内 `mvn -B clean verify`：**BUILD SUCCESS**；
- Surefire XML：**93 suites / 922 tests / 0 failures / 0 errors / 2 skipped**；
- 克隆 HEAD 与授权基线一致；
- 原工作区未发生额外变化。

## 15. Diff 审查

- `git diff --check` = 0。
- 生产改动仅 4 文件；无 Schema/Migrator/SQL/pom/RestoreService 改动。
- 无 ThreadLocal 身份、静态可变身份、字符串前缀路径判断、未绑定 SQL、忽略 SHA、静默吞异常、调试代码、临时文件或无关格式化。
- 新增测试全部使用 `@TempDir`、临时数据库、合成备份，不接触真实账本。

## 16. Schema 与 RestoreService 影响

- `SCHEMA_VERSION` 仍为 2；V1/V2 迁移未变。
- `RestoreService` 零改动；恢复仍先经过 `requireValidRecord()`，仍使用当前合法路径。
- 修复只改变备份记录路径元数据，不改变备份文件、账本、恢复算法或审计语义。

## 17. 剩余风险

1. **T12-A/T12-B 未执行**：当前 Windows 进程无 `SeCreateSymbolicLinkPrivilege`，`Files.createSymbolicLink` 抛出“客户端没有所需的特权”；测试通过 Assumptions 明确跳过。源码存在 `isSymbolicLink`/NOFOLLOW 拒绝逻辑，但没有实际执行证据。按 PHASE4-F4-ARCHIVE-01 任务书，作为明确接受的 NOT TESTED 残余。
2. **T16 已验证**：SQLite 触发器 ABORT 与单条失败隔离均通过，不属于残余。
3. 迁移后首次启动会对候选备份做 SHA-256；备份很多/很大时启动可能变慢。只在旧路径不在当前备份目录时触发，正常启动零工作；无 FX 线程阻塞。
4. 该修复只处理“同名且 SHA 完全一致”的迁移；其他情况保留原记录，仍需用户手工处理。

## 18. 是否建议关闭 F-4

**建议关闭 F-4 的实现与自动化验收部分。**

依据：

- 原始迁移缺陷真实复现；
- 24 项专项中 22 PASS、T16 失败注入与单条隔离 PASS、2 项 T12 为 NOT TESTED；
- 125 项定向、93/922 全量、5/5 克隆文件一致且克隆 922（2 skipped）通过；
- 路径边界、SHA、数据库条件更新、幂等性、恢复/删除/清理/PRE_RESTORE 均覆盖；
- Schema、RestoreService、正式发行包与标签零修改。

**残余接受：** PHASE4-F4-ARCHIVE-01 任务书明确采用 T12-A/T12-B = NOT TESTED 的归档口径；本文件如实记录，不将 SKIPPED 写成 PASS。

**后续仍需用户决定：**

- 是否在具备 `SeCreateSymbolicLinkPrivilege` 的 Windows 环境补测 T12-A/T12-B；
- 是否重新构建候选包、替换 `dist` 与创建最终标签；
- 是否启动第五阶段（需单独授权）。
