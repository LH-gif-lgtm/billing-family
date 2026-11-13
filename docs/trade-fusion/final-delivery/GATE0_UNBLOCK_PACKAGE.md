# Gate 0 人工解阻包与解阻后恢复协议

日期：2026-11-13
基线：`e3b3088`（分支 `feature/trade-fusion-p4-r1-closure`）
状态：**Gate 0 = BLOCKED；产品 = INCOMPLETE。** 本包只做核查、准备和安全独立工作，
不把任何补偿或候选验收写成 Gate 0 PASS，也不接真实敏感数据。

> 2026-11-13 V7.2 更新：Git Hook 已由新 `BillingSecurityGate` 替换（旧 Mimosa Hook 双备份，可回滚）；G0-1 仍按历史记录 **BLOCKED**。
>
> 2026-11-13 更新：**新安全验收方案提案**见 `GATE0_SECURITY_ACCEPTANCE_REFACTOR_PROPOSAL.md`；`SECURITY_ACCEPTANCE_VERIFIED`（现代 22 + 正式 119；Hook 已按 V7.2 替换），但 **G0-1 仍 BLOCKED**，旧历史阻断记录保留。
>
> 2026-11-13 更新：**G0-2 已 PASS**。管理员真实执行两条符号链接测试
> `2 tests / 0 skipped / 0 failures / 0 errors`，`Accept-G02Evidence.ps1`
> 复核原始 Surefire + 助手摘要 + Maven 日志 → `G02_PASS`；证据
> `evidence/gate0/g02-pass-20261113-1907/`。**Gate 0 仍 BLOCKED**，剩余为
> G0-1（A OPEN / B BLOCKED）与 D-05～D-11 政策。

## 0. 本次独立完成并已验证

| 项 | 结果 | 证据 |
|---|---|---|
| Gate 0 证据采集器 | 新增 `tools/trade/Collect-Gate0Evidence.ps1`，只读采集，不修改 hook/测试/账本 | `build/gate0-evidence/20261113-145815/` |
| G0-2 管理员助手 | 新增 `tools/trade/Invoke-G02SymlinkTests.ps1`，默认 dry-run，不自提权；非管理员运行会拒绝 | 本次 dry-run：`elevated=False`，`SeCreateSymbolicLinkPrivilege=False`，exit 0 |
| G0-2 非管理员复跑 | 两条测试 2 run / 0 fail / 0 error / **2 skipped** / BUILD SUCCESS | `evidence/gate0/.../g02-surefire.txt` |
| G0-1 补偿门禁复跑 | 14 项 SQL 控制组 + 故障注入组全部通过；3MB stdout/2MB stderr 完整 | `evidence/gate0/.../r7-gate-controls.txt` |
| G0-1 当前状态采集 | 3 open findings；ledger partial；Semgrep/MCP/PyCG 不可用 | 同目录 `mimosa-*` |

## 1. G0-1：scanner_enobufs 与 Mimosa 跨文件缺口

### 1.1 原始证据（本次 2026-11-13 采集）

```text
mimosa doctor --json
→ ok=false
  Semgrep: installed=false / healthy=false / version 1.136.0 / license LGPL-2.1-only
           reason=install_metadata_missing
  ZCode MCP: fail（MCP server 未注册）
  PyCG: 未配置，--deep 降级
  ZCode runtime.json / cli config.json：未找到

mimosa status --project <repo>
→ 总体：需要处理 · evidence=partial
  Findings: attention=33 · total=123 · open=3 · blocked=30 · fixed_static=90 · runtime_verified=0
  Ledger: complete · batches=279 · events=327 · latest-coverage=partial
  Hook: available · records=1 · latest=clear

mimosa ledger list
→ 3 条 open：
  mimosa-59f5df70... repo/TxnRepository.java:280（SQL 注入候选）
  mimosa-14511f33... test/service/ConsistencyFuzzTest.java:55（弱随机候选）
  mimosa-43ec6bd9... test/service/ConsistencyFuzzTest.java:89（弱随机候选）

mimosa validate mimosa-59f5df70...
→ ✗ finding ledger 为 partial 或包含读取错误，拒绝运行验证
```

历史封印扫描（R8 之后，未代表当前 HEAD）：

```text
scan-2026-11-10T21-25-01.575Z-10bac97c9ee0
completeness=partial, runStatus=inconclusive
source: selectedFiles=664, parsedFiles=664, truncated=false, readFailures=0, parseFailures=0
pathAnalysis: not_applicable (functions=0, callEdges=0, traces=0)
threatModel: partial (entryPoints=0, principals=0, authorizationSurfaces=0)
findings=0；dependencyScan completed：13 packages，0 advisories
```

`scanner_enobufs` 根因（R7 证据）：调用方 `spawnSync` 使用约 32 KiB `maxBuffer`，
大输出时 `ENOBUFS`、status=null、输出截断；历史 ZCode 宿主的具体阈值/调用栈未证明。
当前仓库 `.git/hooks/pre-commit` 实际是厂商 `git-gate run --mode deny`（密封资产），
不是 R7 文件型补充钩子。本次无变更文件运行该钩子 exit 0，但**未用原始大输出规模复现**。

### 1.2 可复现命令

```powershell
$cli = "$env:USERPROFILE\.zcode\cli\plugins\cache\zcode-plugins-official\mimosa\1.0.3\payload\dist\cli.js"
node $cli doctor --json
node $cli semgrep status --json
node $cli mcp status --json
node $cli git-gate status --json
node $cli status --project C:\Users\L.L\Desktop\billing
node $cli ledger list --project C:\Users\L.L\Desktop\billing
node $cli validate mimosa-59f5df70b71ace95b44f0d80 --project C:\Users\L.L\Desktop\billing
node tools\trade\R7GateTest.mjs $cli
powershell -File tools\trade\Collect-Gate0Evidence.ps1 -RunR7Gate -RunSymlinkProbe
```

### 1.3 可安全尝试的工具环境修复（均需用户批准）

| 修复 | 命令 | 影响/回滚 |
|---|---|---|
| 安装插件托管 Semgrep | `node $cli semgrep install` | 从 PyPI 下载 1.136.0（LGPL-2.1-only），写用户级 `~/.zcode/mimosa-runtime`；失败可删除该目录 |
| 注册 Mimosa MCP | `node $cli mcp enable` + ZCode 集成注册 | 修改 ZCode 配置；可 `mcp disable` 回退 |
| 配置 PyCG | 按 Mimosa 文档安装 Python 包并配置 `--deep` | 仅分析环境；可移除；不保证支持 Java 全路径 |
| 重跑深扫 | `node $cli security-scan run --depth deep`（或 MCP `security_scan`） | 只读扫描，写 `~/.mimosa/security-scans`；不修改源码 |

如果修复后仍 `partial/inconclusive`，G0-1 仍 BLOCKED；不得改断言/关闭规则/删除 Hook。

### 1.4 补偿控制（可批准，但不等于 PASS）

> **2026-11-13 工具尝试结果**：`mimosa semgrep install --accept-license` 成功，
> `semgrep status` 显示 installed/healthy 1.136.0。原 `Scripts\pysemgrep.exe` 启动器
> 在本机无法运行；曾用本地编译 shim 临时替换，使 `mimosa scan --engine semgrep`
> 报告 `semgrepAvailable=true`，但该 shim 在本轮安全复查中被判定存在命令注入风险，
> **已回退原启动器并删除 shim**；`semgrepAvailable=false`。回退备份
> `pysemgrep.exe.mimosa-original` 仍保留在用户级工具目录。
> 重跑 `security-scan run --depth deep`（shim 回退前）仍为
> `completeness=partial / runStatus=inconclusive`、`pathAnalysis=not_applicable`、
> `callEdges=0`，并有 2 条 medium advisory 跨文件告警
> （`tools/trade/R7SqlCheck.java` 命令行参数 → 文件路径操作）。
> `mimosa mcp enable` 仍失败（ZCode 未注册 MCP）；PyCG 未配置。
> **G0-1 仍 BLOCKED**；Semgrep 安装不改变调用图缺口，也不清除 3 条 open ledger findings。
> 证据：`evidence/gate0/20261113-semgrep/`；shim 尝试仅作为历史记录保留在
> `evidence/gate0/20261113-semgrep-shim/`，不作为当前能力。

1. **R7 文件型门禁控制组**：14 项 SQL 控制 + 故障注入全部通过（本次新鲜结果，见证据）。
2. **字节码/源码人工追踪**：对新增调用链用 `javap -p -c` 与源码逐点核查；不声称全路径。
3. **目标负例**：每个新增授权/SQL/文件路径写隔离负例；不把 mock 当真实安全验收。
4. **小批量提交**：每次提交文件数受控；提交前运行 R7 门禁，提交后跑完整 deep 扫描。
5. **现有 open findings 的人工裁定**：
   - `TxnRepository.java:280` 是常量 SQL 文本，外部值由 `bindFilters` 参数绑定；
     仍需工具结论，不能自行标 fixed。
   - `ConsistencyFuzzTest.java:55/89` 使用固定种子 `Random` 做可复现模糊测试，
     注释明确非安全用途；测试代码候选，仍不自行清除 ledger。
6. **局限**：补偿不能证明 JavaFX 回调/动态派发的全路径覆盖，不能清除 30 个 blocked
   findings，不能把 3 个 open findings 变成已验证修复；G0-1 仍 BLOCKED。

## 2. G0-2：符号链接两条测试

完整步骤见 `G02_SYMLINK_ADMIN_RUNBOOK.md`。摘要：

- 类：`com.billing.backup.BackupPathMigrationReconciliationTest`
- 方法：`t12ExternalSymbolicLinkWithMatchingShaIsRejected`、
  `t12InternalSymbolicLinkWithMatchingShaIsRejected`
- 非管理员本次：2 run / 0 fail / 0 error / 2 skipped / BUILD SUCCESS。
- 管理员运行：`tools/trade/Invoke-G02SymlinkTests.ps1 -Run`；要求
  `SeCreateSymbolicLinkPrivilege=Enabled`；通过标准 `Skipped: 0` 且两测试真实执行。
- 隔离：JUnit `@TempDir` + `TempDb`，不触碰 `%LOCALAPPDATA%\Billing`。
- 不修改测试、不删除 Assumptions、不自动提权。

## 3. WiX / MSI

完整方案见 `WIX_LOCAL_INSTALL_AND_MSI_PLAN.md`。摘要：

- jpackage 21.0.11；官方要求 Windows MSI/EXE 使用 **WiX 3.0+**；推荐 WiX 3.14.1
  (`wix3141rtm`, `wix314-binaries.zip`)；JDK 21 生成 WiX 3 schema，不使用 WiX 4 `wix.exe`。
- 本机 `candle/light/wix` 均 NOT_FOUND；`Build-RcInstaller.ps1` 记录 BLOCKED。
- 最小本地方案：ZIP 解压到 `build/tools/wix314`，只在该进程 PATH 生效；不装全局、不改系统。
- MSI 安装/升级/卸载必须在独立 Windows 测试用户/VM 中验收；当前真实用户配置不得安装。

## 4. 真实旧 MDB

完整授权包见 `MDB_READ_ONLY_AUTHORIZATION_PACK.md`。核心：

- 只授权单个 `.mdb` 文件；用户复制到 `build/mdb-authorized/<case>/source.mdb`；
  ZCode 不访问原始路径、不联网、不读 `.ldb`/备份/整目录。
- 授权记录哈希、大小、表范围、保留期限；报告只输出计数/结构/差异，不把敏感明细写入 Git。
- 只读打开、前后哈希一致；字段映射 `XGJ_V1` 是候选，需用户/会计确认真实表列。
- 金额/数量/日期/主外键/凭证平衡全部校验；不自动修复差异。
- 未批准前不访问任何真实旧库；当前只有合成夹具与生成 Jet 样本证据。

## 5. D-05～D-11

原始定义与选项见 `D05_D11_DECISION_SHEET.md`。摘要：

- D-05 Gate0 补偿控制是否接受：建议只在“隔离开发”范围接受补偿，不接真实数据；是否人工批准：是。
- D-06 符号链接管理员执行窗口：建议用户开一次管理员 PowerShell 运行两条测试；是否人工批准：是。
- D-07 生产迁移与发行批准：建议分阶段（隔离副本预演 → 正式迁移 → 发行）；是否人工批准：是。
- D-08 销售成本跨期/退货恢复：建议过账期归属、退货当期负向恢复。
- D-09 毛利扣运费/折扣/税：建议净销售额（扣折扣/退货、不含税）− 销售成本，运费单列。
- D-10 库存周转：建议（期初+期末）/2，月/季/年可切换。
- D-11 应收账龄：建议开票日起算、用户指定截至日、自然日、人工坏账。
- D-08～D-11 均必须用户/会计批准；未批准前不得成为生产默认。

## 6. 双 Windows 用户与真实 DPI

完整步骤见 `MULTIUSER_DPI_TEST_PLAN.md`。最小环境：一台 Win10/11 测试机 + 两个本地标准用户
（用户创建）+ 可切换 100/125/150/200% 缩放的真实显示器。验证独立 `%LOCALAPPDATA%`、
互不可读、并行、卸载保留、重装可读；DPI 截图/键盘/布局检查。ZCode 不创建用户、不改策略。

## 7. Gate 0 PASS 后的正式集成顺序

完整计划见 `GATE0_POST_APPROVAL_INTEGRATION_PLAN.md`。顺序：

1. 只读正式适配器（特性开关 OFF、隔离 SQLite、人工测试数据）。
2. Shadow 读取对账（只比较、不替换）。
3. 统一桌面入口（正式 Launcher、会话绑定、六入口矩阵、五条业务闭环）。
4. 真实 MDB 预演/迁移（D-07 分阶段批准；源只读、目标快照/事务回滚）。
5. 备份/恢复/安装生命周期 + 全量回归 + 14 项最终验收 + 发行批准。

每阶段回滚点：开关 OFF、提交回退、数据库快照、候选卸载；不删除用户数据。

## 8. 集中审批清单（按风险/依赖排序）

| 序 | 决定 | 批准后 ZCode 会执行 | 不会执行 | 验收失败如何回滚 |
|---|---|---|---|---|
| 1 | **D-06 管理员窗口** | 在用户已打开的管理员 PowerShell 中运行两条符号链接测试并归档 | 不自动提权、不改策略、不改测试 | 仅临时目录，无需业务回滚；保留 surefire |
| 2 | **D-05 补偿控制接受（仅隔离）** | 用 R7 门禁/字节码/负例做隔离验证，记录局限 | 不宣称 G0-1 PASS、不接真实数据 | 撤销补偿结论，保留 partial 原件 |
| 3 | **工具环境修复**（Semgrep/MCP/PyCG，可选） | 安装/启用并重跑 deep + validate | 不改规则、不删 Hook、不把 inconclusive 写成通过 | 删除用户级运行时/禁用 MCP |
| 4 | **WiX 本地工具链** | 下载 ZIP 到 build、校验哈希、构建 MSI | 不装全局、不运行系统安装器、不改 PATH 全局 | 删除 build/tools/wix314 与 MSI |
| 5 | **真实 MDB 隔离副本** | 按授权包只读解析、映射、预演、对账、差异报告 | 不访问原路径、不写源、不写正式账本 | 源只读；目标快照/事务回滚；删除副本按用户要求 |
| 6 | **D-08～D-11 会计政策** | 按批准值更新隔离契约/测试/报表说明（不重算历史） | 不擅自改正式默认、不重算历史成本 | 保留 `POLICY_PENDING` 旧值，回退提交 |
| 7 | **双用户/DPI 测试环境** | 在用户提供的测试机执行矩阵并归档 | 不创建用户、不改显示策略 | 删除测试用户数据/恢复快照 |
| 8 | **D-07 分阶段迁移/发行** | 先隔离副本预演，再按批准写目标/构建发行 | 不一次性批准真实写账本/发行 | 源只读、目标快照、候选卸载、旧版本重装 |

### 回复格式

```text
D-06=A（管理员窗口时间：____）
D-05=A（仅隔离）
工具修复=Semgrep/MCP/PyCG（可多选或 none）
WiX=批准本地 ZIP / 不批准
MDB=批准副本（case-id：____，保留期限：____）/ 不批准
D-08=A, D-09=A, D-10=A, D-11=开票日/指定截至日/自然日/人工坏账
多用户/DPI=提供环境 / 暂不
D-07=A1（仅隔离副本预演）/ A2（正式迁移）/ A3（发行）
```

用户批准后，ZCode 按本文件与 `MASTER_RESUME_GUIDE.md` 自动恢复对应任务；每完成一项更新证据与
主控台账，并继续下一个依赖满足项。未批准项保持 BLOCKED，不得用合成结果替代。
