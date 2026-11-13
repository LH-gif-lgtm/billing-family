# Gate 0 安全验收体系变更提案

日期：2026-11-13  
状态：**提案（待用户批准）**。G0-1 仍 **BLOCKED**；本提案不是 `G0_PASS`，不是发行批准。  
范围：Billing × 小管家商贸通 Java 21 工程；只使用隔离/合成数据。

## 1. 背景与决策

用户确认：Mimosa 并非本人指定的必选安全工具；不接受已知基础设施缺陷无限期阻断
项目，也不批准跳过真实安全验证。

本提案：
- 保留 G0-1 BLOCKED 与全部 Mimosa 原始证据；
- 建立独立于 Mimosa 的安全验收方案；
- 用自动化正反例证明真实漏洞会被发现、安全代码不会被工具故障误判；
- **不自动禁用/替换现有 Git Hook**；替换需本提案批准与可回滚实施。

## 2. Mimosa 引入原因、决策与覆盖审查

### 2.1 引入原因与授权记录

现有记录显示：

- Mimosa 是 ZCode 插件生态中可用的第三方安全扫描工具；
- 项目将 Mimosa 的 `git-gate`/`security-scan` 结果用作 G0-1 的扫描证据与
  提交前门禁；
- 未找到用户明确指定 Mimosa 为**唯一或必选**安全工具的授权记录；
- 当前 `.git/hooks/pre-commit` 仍是厂商 Mimosa 门禁，本提案未改动。

结论：Mimosa 是**外部工具依赖**，不是不可替代的安全需求；其 sealed ledger/
vendor hook 有独特审计价值，但不足以让已知 ENOBUFS/partial 无限期阻断。

### 2.2 实际覆盖与缺陷（保留原始证据）

| 项 | 观察 |
|---|---|
| 本地状态 | 3 open / 30 blocked / 90 fixed_static / 0 runtime_verified；evidence=partial |
| 封印扫描 | `completeness=partial`、`runStatus=inconclusive`；Java `pathAnalysis=0` |
| 跨文件能力 | 普通 scan 有 Java 调用图；sealed 不消费 `callGraph.factsV1`；IR enforce 可检测但 sealed 不运行 |
| Git 门禁 | 全仓输出 362,973,435 bytes vs 64 MiB `maxBuffer` → 结构性 `scanner_enobufs` |
| Semgrep | 托管 core 可用；console/Python 入口实际扫描 exit 2/1；不能作为稳定入口 |
| MCP/PyCG | MCP 未注册；PyCG 面向 Python，不能补 Java 全路径 |
| 历史结论 | 仍为 partial/inconclusive；不得写成安全认证通过 |

原始证据：
`MIMOSA_G0-1_SUPPLIER_DEFECT_REPORT.md`、`G0-1_PIPELINE_LOSS_ANALYSIS.md`、
`G0-1_TWO_ISSUES_SEPARATION.md`、`evidence/gate0/g01-flow/`。

## 3. 新安全验收方案（独立于 Mimosa）

### 3.1 组成

| 控制 | 实现 | 作用 |
|---|---|---|
| 静态提交门禁 | `tools/security/BillingSecurityGate.mjs` | 对 staged Java 做路径/符号链接校验、javac 属性化 SQL 检查、本地 Semgrep 规则；工具失败即 fail-closed |
| SQL 检查 | `tools/security/R7SqlCheck.java` | JDK 编译器属性化数据流；常量/参数绑定/跨方法/跨文件判定 |
| 本地 Semgrep 规则 | `tools/security/semgrep/java-security.yml` | 直接 SQL 拼接、命令拼接、MD5/SHA-1、DES/RC4；不依赖厂商 |
| 规则正反例 | `tools/security/Test-SemgrepRules.ps1` | unsafe 3 findings；safe 0 |
| 门禁正反例 | `tools/security/Test-BillingSecurityGate.mjs` | 参数绑定/固定 SQL/非 SQL 拼接放行；直接/跨文件 SQL、MD5、命令拼接、符号链接拒绝；工具不可用拒绝；真实 hook 不变 |
| 动态安全套件 | `tools/security/Test-SecurityAcceptance.ps1` | 身份伪造/越权/跨成员/撤权/敏感泄露/路径/备份恢复权限；现代 + 正式测试 |
| 依赖策略 | `tools/security/DependencyInventory.mjs` + `dependency-policy.json` | 运行时清单、SNAPSHOT/已知最低版本策略、未知包计数；**不是 CVE 全扫** |
| 证据 | `evidence/security-refactor/20261113-202825/` | 汇总、日志、清单、哈希 |

### 3.2 风险覆盖矩阵

| 风险 | 新控制 | 实测 |
|---|---|---|
| SQL 注入 | R7SqlCheck + Semgrep 直接拼接规则 | 直接/局部/方法返回/跨文件/字段拼接拒绝；PreparedStatement/固定 SQL/非 SQL 拼接放行 |
| 身份伪造 | `ContractPermissionTest#portsDoNotAcceptCallerSuppliedIdentity`、`VoucherSecurityTest#noSessionAndForgedIdentityAreDenied` | 22 项现代安全测试通过 |
| 越权访问 | `defaultDeniesWithoutSession`、`moduleDeniedForUnprivilegedIdentity`、模块/仓库边界 | 通过 |
| 跨成员隔离 | `FamilySecurityTest`、`CategoryAuthorizationTest`、`ImportAuthorizationTest`、仓库边界 | 119 项正式安全测试通过 |
| 权限撤销 | `RoleChangeSessionSecurityTest`、`revocationsTakeEffectOnNextCall`、`revocationTakesEffectImmediately` | 通过 |
| 敏感信息泄露 | `VoucherSecurityTest#costPermissionMasksAmountsAndSources`、`ExportActorBindingTest`、`ReportAuthorizationTest`、`PrivilegedGuardNegativeTest` | 通过 |
| 文件路径安全 | `PathBoundarySecurityTest` + gate 路径/符号链接拒绝 | 通过；符号链接提交在临时仓库被拒绝 |
| 备份恢复权限 | `BackupRestoreTest`、`BackupSettingAuditTest`、`RestoreOwnershipIsolationTest` | 通过 |
| 依赖漏洞 | 运行时清单 + 明确最低版本策略 + 未知包计数 | 32 包；30 未知；策略检查 2；**残余 CVE 盲区** |
| Git 提交安全 | 临时仓库 pre-commit 正反例 + 真实 hook 哈希前后一致 | `BSG_CONTROLS_VERIFIED`；真实 hook 未变 |

### 3.3 实测结果

```text
semgrepRulesExit=0
gateControlsExit=0
dependencyControlsExit=0
dependencyListMavenExit=0
dependencyInventoryExit=0
dependencyInventoryPackages=32 unknown=30 policyChecks=2
modernSecurityExit=0 tests=22 skipped=0 failures=0 errors=0
formalSecurityExit=0 tests=119 skipped=0 failures=0 errors=0
realRepoHookBefore=373de4fe...
realRepoHookAfter=373de4fe...
result=SECURITY_ACCEPTANCE_VERIFIED
```

证据：`evidence/security-refactor/20261113-202825/CONTROLS_SUMMARY.txt` / `.json`。

**该结果只表示新方案在所列控制上通过，不是 G0_PASS。**

## 4. 工具适配性审查

| 工具 | 本机适配 | 决策 | 原因/残余 |
|---|---|---|---|
| Semgrep core 1.136.0 | 可用（直接 `-rules ... -lang java`） | **选用** | console/Python 入口实际扫描失败；core 直接运行稳定；本地规则有限，无全量 taint |
| R7SqlCheck | JDK 21 编译器 API 可用 | **选用** | 已有 14 项 SQL 控制 + 新 gate 正反例；保守、非完整引擎 |
| SpotBugs/FindSecBugs | 未安装/未缓存 | **暂不选用** | 需额外下载与 Java 21 适配验证；不能凭未运行声称覆盖 |
| OWASP Dependency-Check | 未安装/未缓存；NVD 下载重 | **暂不选用** | 离线不可用；建议联网发布 CI 运行并固定数据库；当前仅清单/策略，CVE 盲区明确 |
| Mimosa | 厂商 hook/sealed ledger 仍存在 | **不用于新 gate** | 保留历史与 hook；G0-1 仍 BLOCKED，未删除/替换 |
| CodeQL/Infer | 需构建/重型 | **不选用** | 超出当前离线窗口；可作为后续第二意见 |

## 5. 新旧覆盖差异

| 维度 | Mimosa 旧通道 | 新方案 |
|---|---|---|
| SQL 注入 | 有规则但 sealed path=0；open findings 未验证 | javac 属性化 + 本地 Semgrep；正反例 |
| Java 跨文件 | 普通 scan 有图；sealed 不消费 | R7SqlCheck 跨方法/跨文件；有正反例 |
| 身份/越权/撤权/隔离 | 依赖规则，非完整动态验证 | 现有 JUnit 安全套件真实执行 |
| 路径/备份 | 规则 + 人工 | JUnit + gate 符号链接/路径拒绝 |
| 依赖 CVE | 13 packages/0 advisories（不完整） | 32 包清单 + 策略；**无 CVE 库**，残余 |
| 提交门禁 | vendor hook；ENOBUFS | 独立 gate；fail-closed；真实 hook 未替换 |
| 审计封印 | sealed ledger/hook | 文件证据 + SHA；**无同等封印** |
| 工具故障 | ENOBUFS；partial | 工具失败拒绝提交；语义明确 |

## 6. 残余风险与盲区

1. **依赖 CVE 未覆盖**：32 个运行时包中 30 个仅登记未知；最低版本策略只覆盖
   Logback 两条已知公告。需要联网 OWASP Dependency-Check/OSV 或 CI。
2. **静态规则有限**：本地 Semgrep 规则不是全量规则集；R7SqlCheck 不是完整
   污点/指针分析；动态回调/反射/JavaFX 事件链可能遗漏。
3. **运行时权限**：JUnit 覆盖服务/端口/会话，不等于真实 UI/OS 多用户验收；
   多用户/真实 DPI 仍 NOT_VERIFIED。
4. **提交门禁范围**：只扫描 staged Java；非 Java 源/配置/二进制不在本 gate
   的静态规则范围（路径/符号链接仍检查）。
5. **审计封印**：新证据是普通文件 + SHA，不如 Mimosa sealed ledger 的
   不可覆盖性；需要文件权限/提交历史/独立归档补强。
6. **Mimosa 历史 findings**：3 open/30 blocked 未由新方案自动关闭；不得
   声称已修复。
7. **新方案尚未获批**：G0-1 仍 BLOCKED；G0-2 PASS 独立。

## 7. 替换条件与回滚

### 7.1 允许替换的前提

1. 用户明确批准本提案与新覆盖边界；
2. 新方案在固定 HEAD 上重跑 `SECURITY_ACCEPTANCE_VERIFIED`；
3. 真实 `.git/hooks/pre-commit` 备份并记录 SHA-256；
4. 明确批准“替换 vendor hook”这一动作（不是仅批准方案）；
5. 保留 Mimosa 原始证据与 hook 备份，不删除历史。

### 7.2 替换实施（批准后）

- 备份现有 hook 到仓库外/`build/security-hook-backup/<timestamp>/`；
- 新 hook 仅调用 `BillingSecurityGate.mjs`；不改 gate 规则；
- 记录安装前后 hook 哈希、首次提交正反例；
- 若失败，恢复备份 hook，验证 SHA-256 一致。

### 7.3 回滚

```text
停止使用新 hook → 恢复备份 pre-commit → 校验 SHA-256 → 重跑一次安全套件
```

回滚不需要修改源码、Schema 或真实数据；Mimosa 证据保留。

## 8. 审批请求

请用户明确回复以下各项（可只批准部分）：

1. **是否批准新安全验收方案**作为 G0-1 的替代评估基础（仍不写 G0_PASS）？
2. **是否批准并行使用** `BillingSecurityGate.mjs` 做隔离开发提交检查
   （保留现有 Mimosa hook，不替换）？
3. **是否批准最终替换** `.git/hooks/pre-commit` 为新 gate（需备份/回滚）？
4. **依赖 CVE 工具选择**：是否批准在联网 CI 运行 OWASP Dependency-Check
   或 OSV，并把结果作为发布门禁？当前离线 gate 仅清单/策略。
5. **残余风险接受**：是否接受“30/32 依赖未知、静态规则有限、无 sealed
   ledger”作为新方案的已知边界，直到 CI/CVE 工具补齐？

未获批准前：
- G0-1 保持 **BLOCKED**；
- 不替换/禁用现有 Git Hook；
- 不接真实账本、敏感 Service/Repository 或正式迁移；
- 可继续合成数据下的隔离开发。

## 9. 证据索引

- 新方案脚本：`tools/security/`
- 证据：`evidence/security-refactor/20261113-202825/`
- Mimosa 原始证据：`evidence/gate0/g01-flow/`、`evidence/gate0/20261113-*`
- 供应商报告：`MIMOSA_G0-1_SUPPLIER_DEFECT_REPORT.md`
- 两问题分离：`G0-1_TWO_ISSUES_SEPARATION.md`
- 隔离控制：`ISOLATED_ENGINEERING_CONTROLS_REPORT.md`
