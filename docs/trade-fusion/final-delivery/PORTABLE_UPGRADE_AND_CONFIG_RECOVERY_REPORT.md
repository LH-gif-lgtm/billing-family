# 便携版替换与配置损坏恢复验收报告

日期：2026-11-13  
脚本：`tools/release/Test-RcPortableAcceptance.ps1`（已扩展）  
证据：`evidence/portable-upgrade/PORTABLE_ACCEPTANCE_EXTENDED.txt`  
结果：**`PORTABLE_DEPLOYMENT_VERIFIED`**（扩展场景，exit 0）

## 1. 场景与目的

在原有便携 ZIP 双部署验收（首次登录、145 账单、重启、备份/恢复、A/B 隔离、
真实账本元数据不变）基础上，新增三个真实用户场景：

1. **同版本便携替换（升级形状）**：保留 A 的数据沙箱，把同一 ZIP 解压到新的
   `A2` 程序目录，启动 GUI、体检、读取账单并再备份。验证“替换程序目录不会
   移动或丢失数据”，以及数据仍只位于 `%LOCALAPPDATA%\Billing`。
2. **损坏的实时数据库失败关闭与恢复**：复制一份已知良好账本，篡改主库前
   4096 字节并清理 WAL/SHM，验证 CLI 明确失败、不删除/不修改损坏文件、
   不静默重建；用良好副本恢复后 145 账单可继续读取、体检通过。
3. **配置损坏失败关闭与恢复**：把 `config/app.properties` 的 `data.dir` 改为
   用户数据根外的路径，验证 CLI 以隔离错误退出、不会回退到程序目录、不会在
   外部路径创建数据库；恢复原配置后 145 账单可继续读取。
4. **便携导出冒烟**：使用同一打包 jar 与沙箱账本，调用只读导出服务生成 CSV，
   验证行数、UTF-8 BOM 与表头；不经过 UI，但验证便携包内实际 jar 的导出能力。
   导出授权负例由正式 `ContractPermissionTest`/`VoucherSecurityTest` 覆盖。
5. **ZIP 来源/哈希/版本**：ZIP SHA-256 与字节数必须匹配
   `PORTABLE_STATUS.txt`；包内 `billing.jar` 必须匹配候选
   `build\r12-rc\input\billing.jar` 与 MANIFEST `inputJarSha256`；
   `USER_GUIDE.md` 必须存在。
6. **中文/空格路径**：把 ZIP 解压到含中文与空格的程序目录、数据目录也含中文与
   空格；`seed-demo`、`stats`、`check`、GUI 启动均通过，数据只写沙箱
   `LOCALAPPDATA`。

注意：这不是 2.1.0 → 2.1.1 的真实版本升级验收；MSI 升级/回滚仍需独立
Windows 环境，状态仍为 **NOT_VERIFIED**。

## 2. 实测结果

```text
zipSha256=8f44bbb211b10a06ddd1b0d99eaebd615032b8f28ff3293ca3c9b749825247bc
zipRecordedVersion=2.1.0 zipRecordedBytes=74686778
zipRecordedSha256=8f44bbb211b10a06ddd1b0d99eaebd615032b8f28ff3293ca3c9b749825247bc
candidateJarSha256=f97d886b... packagedJarSha256=f97d886b...
portableUserGuide=True

A.firstLoginWindow=PASS (家庭成员登录)
A.seedExit=0
A.statsAfterSeed=账户数量=4;启用账户=4;分类数量=66;成员数量=3;账单总数=145;其中作废=1
A.checkExit=0
A.restartWindow=PASS
A.statsAfterRestart 与 seed 后一致
A.backupExit=0
A.restoreExit=0
A.statsAfterRestore 与 seed 后一致

A2.replacementWindow=PASS (家庭成员登录)
A2.checkExit=0
A2.statsAfterReplacement=...账单总数=145...
A2.backupExit=0
A2.programDirDatabase=False

A.exportExit=0
A.exportResult=EXPORT_OK rows=144 file=...\export\账单_20261113_195422.csv bytes=13750 bom=true header=true

A.corruptLiveDbExit=2
A.corruptLiveDbMessage=执行失败：无法打开数据库文件...
A.corruptLiveDbSizeBefore=1409024 sizeAfter=1409024
A.recoveredFromCorruptDbCheckExit=0
A.recoveredFromCorruptDbStats=...账单总数=145...

A.badConfigExit=5
A.badConfigMessage=数据隔离检查失败：data.dir 必须位于当前用户数据根内...
A.recoveredExit=0
A.recoveredStats=...账单总数=145...
realLedgerMetadataUnchanged=True
result=PORTABLE_DEPLOYMENT_VERIFIED
```

## 3. 判定与边界

- 便携版替换后 GUI 可启动、体检通过、145 账单保留、可再次备份。
- 便携导出冒烟：同一打包 jar 导出 144 条未作废账单（145 总数含 1 条作废），
  CSV 有 UTF-8 BOM 与中文表头；导出授权负例由正式权限测试覆盖，不在本冒烟中替代。
- ZIP 来源：记录版本/字节/SHA-256 与实际 ZIP 一致；包内 jar 与候选输入 jar
  及 MANIFEST `inputJarSha256` 一致；`USER_GUIDE.md` 存在。
- 中文/空格路径：`PORTABLE_UNICODE_PATH_VERIFIED`；seed 145、check 0、
  GUI“家庭成员登录”通过；程序目录无 `billing.db`。
- 程序目录未出现 `data\billing.db`；数据仍在测试沙箱的
  `%LOCALAPPDATA%\Billing\data`。
- 损坏的实时数据库被失败关闭（exit 2），文件大小/内容未被静默重建；用良好
  副本恢复后 `check` 通过、145 账单可读。**不宣称自动修复损坏数据库**：
  用户仍需从备份或已知良好副本恢复。
- 损坏的 `data.dir` 被失败关闭（exit 5），没有回退到程序目录，也没有在
  外部路径创建数据库；恢复配置后数据可读。
- 真实账本 `%LOCALAPPDATA%\Billing\data\billing.db` 仅比较元数据（时间/长度），
  未读取或写入内容；前后一致。
- 未覆盖：真实 2.1.0→2.1.1 MSI 升级、升级失败回滚、卸载保留、多 Windows
  用户、真实 DPI。这些仍为 **NOT_VERIFIED**。
- 未改产品 Java 源码；只扩展验收脚本并新增证据。

## 4. 复跑

```powershell
powershell -NoProfile -ExecutionPolicy Bypass `
  -File tools/release/Test-RcPortableAcceptance.ps1
```

成功输出 `result=PORTABLE_DEPLOYMENT_VERIFIED` 且 exit 0；失败输出
`PORTABLE_DEPLOYMENT_FAILED` 且 exit 1。
