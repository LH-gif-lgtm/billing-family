# Gate 0 安全验收体系变更提案

日期：2026-11-13  
状态：**审批 1 APPROVED / 审批 2 APPROVED / 审批 3 APPROVED_AND_INSTALLED / 审批 4 APPROVED_WITH_CONDITIONS / 审批 5 ISOLATED_DEVELOPMENT_ONLY**。  
G0-1 仍 **BLOCKED**；本提案不是 `G0_PASS`，不是发行批准。真实 Git Hook 未替换。  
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
| 证据 | `evidence/security-refactor/20261113-211334/` | 汇总、日志、清单、哈希 |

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
osvControlsExit=0
osvScanExit=0
osvResult=NO_KNOWN_VULNERABILITIES packages=28 noKnown=28 unknown=0 vulnerabilities=0
modernSecurityExit=0 tests=22 skipped=0 failures=0 errors=0
formalSecurityExit=0 tests=119 skipped=0 failures=0 errors=0
realRepoHookBefore=373de4fe...
realRepoHookAfter=373de4fe...
result=SECURITY_ACCEPTANCE_VERIFIED
```

证据：`evidence/security-refactor/20261113-211334/CONTROLS_SUMMARY.txt` / `.json`。

**该结果只表示新方案在所列控制上通过，不是 G0_PASS。**

## 4. 工具适配性审查

| 工具 | 本机适配 | 决策 | 原因/残余 |
|---|---|---|---|
| Semgrep core 1.136.0 | 可用（直接 `-rules ... -lang java`） | **选用** | console/Python 入口实际扫描失败；core 直接运行稳定；本地规则有限，无全量 taint |
| R7SqlCheck | JDK 21 编译器 API 可用 | **选用** | 已有 14 项 SQL 控制 + 新 gate 正反例；保守、非完整引擎 |
| SpotBugs/FindSecBugs | 未安装/未缓存 | **暂不选用** | 需额外下载与 Java 21 适配验证；不能凭未运行声称覆盖 |
| OSV public API | **选用（本地已实测）** | 28 个唯一运行时包查询；0 known / 0 unknown；仅发送 Maven 坐标+版本；固定 `api.osv.dev`、拒绝私有地址、不跟随重定向 |
| OWASP Dependency-Check | 未安装/未缓存；NVD 下载重 | **暂不选用** | 离线不可用；OSV 已提供公开漏洞查询；正式 CI 可并行 OWASP 交叉验证 |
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

1. **依赖 CVE 已做 OSV 查询但非证明**：28 个唯一运行时包 OSV 结果
   0 known / 0 unknown；OSV 未命中不等于安全，仍需周期性 CI/OWASP 交叉验证与
   实际使用评估。依赖清单策略仍只覆盖 Logback 最低版本。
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

### 7.4 临时仓库 Hook 替换验证（已完成，未实施）

`tools/security/Test-BillingSecurityHookReplacement.mjs` 已在临时 Git 仓库完成：

| 项 | 结果 |
|---|---|
| 新 Hook 安装 | PASS；旧 hook 备份 SHA-256 一致 |
| 正常提交 | 通过 |
| SQL 注入提交 | 拒绝；HEAD 不变 |
| 弱加密提交 | 拒绝；HEAD 不变 |
| 符号链接提交 | 拒绝；HEAD 不变 |
| 安全工具缺失 | 拒绝（fail-closed） |
| 不完整 SQL 输出 | 拒绝（coverage incomplete） |
| Hook 自身损坏 | 拒绝；HEAD 不变 |
| 旧 Hook 备份/恢复 | PASS；旧 hook 哈希恢复 |
| 全新 checkout + 空格/中文路径 | 安全提交通过；SQL 注入拒绝 |
| 真实仓库 hook | 哈希前后不变 |

证据：`evidence/security-refactor/hook-replacement-20261113T130258/TEST_LOG.txt` 与
`SHA256SUMS.txt`；审批请求见 `HOOK_REPLACEMENT_APPROVAL_REQUEST.md`。
**已按 V7.2 批准实施：新 hook `3d0098ac...`；旧 hook `373de4fe...` 双备份；回滚见安装记录。**

## 8. 审批状态与剩余请求

| 审批 | 用户决定 | 当前处置 |
|---|---|---|
| 1. 新安全验收体系 | **APPROVED** | 作为 G0-1 替代评估候选基础；仍不写 G0_PASS |
| 2. 并行新门禁 | **APPROVED** | `tools/security` 可在隔离开发使用；失败关闭；保留 Mimosa hook |
| 3. 正式替换 Hook | **APPROVED_AND_INSTALLED** | 真实 hook 已替换；旧 Mimosa Hook 双备份；首次真实提交 `7070d16` BSG_OK；可回滚 |
| 4. 依赖漏洞检查 | **APPROVED_WITH_CONDITIONS** | 仅公开元数据/漏洞库；不上传业务数据/源码；不自动升级；CI 未实施 |
| 5. 残余风险 | **ISOLATED_DEVELOPMENT_ONLY** | 仅合成数据/隔离开发；不得带入正式家庭财务数据 |

剩余请求：

1. 联网 CI 的 OWASP Dependency-Check/OSV 实施与网络范围；未获批准前
   不创建外部仓库、不上传源码。
2. 确认 OSV 未命中非证明、静态规则有限、无 sealed ledger、非 Java 提交
   范围等残余风险继续作为正式发行前必须补齐项。
3. 确认 MDB 范围变更最终决定（保留全部迁移代码）。

未获批准前：
- G0-1 保持 **BLOCKED**；
- 现有新 Git Hook 已安装；若回滚则按安装记录恢复旧 Hook；
- 不接真实账本、敏感 Service/Repository 或正式迁移；
- 可继续合成数据下的隔离开发。

## 9. 证据索引

- 新方案脚本：`tools/security/`
- 证据：`evidence/security-refactor/20261113-211334/`
- Mimosa 原始证据：`evidence/gate0/g01-flow/`、`evidence/gate0/20261113-*`
- 供应商报告：`MIMOSA_G0-1_SUPPLIER_DEFECT_REPORT.md`
- 两问题分离：`G0-1_TWO_ISSUES_SEPARATION.md`
- 隔离控制：`ISOLATED_ENGINEERING_CONTROLS_REPORT.md`
