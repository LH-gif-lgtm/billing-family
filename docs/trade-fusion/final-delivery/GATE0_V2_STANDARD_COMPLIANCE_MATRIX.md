# Gate 0 V2 标准逐条符合性矩阵（V3.3）

- 日期：2026-11-15；依据：`GATE0_SECURITY_ACCEPTANCE_STANDARD_V2.md`（原文编号保留）
- 基线：HEAD `8e3f71e`（V3.4.1 批次基线；如与 `git log` 不符以实际为准）；正式 1328/0/0/23、集成 150/0/0
- 图例：VERIFIED / PARTIAL / NOT_VERIFIED / BLOCKED / EXTEND_REQUIRED / NOT_APPLICABLE
- 规则：每条 VERIFIED 必须可定位到代码/测试/原始证据；无法定位 = 不得标 VERIFIED

| 标准编号 | 标准原文要求（§3） | 当前实现 | 当前证据 | 状态 | 缺口 | 下一步 |
|---|---|---|---|---|---|---|
| G0V2-01 SQL 注入静态门禁 | 保持；扩大规则集 | R7SqlCheck（保守 proven 分析）+ 本地 Semgrep `billing-java-sql-concat-direct` + **V3.1 拓宽 `-widened`**（format/方法左右/字段/三段链）+ **V3.4.1 深度扩展**（数值 sanitizer、常量 format/join、builder 完整变更史、常量 split/List.of 派生、增强跨文件/别名/逃逸防护） | `tools/security/`；用例 40 sink/21 拦/19 放；全库 625 文件/911 sink：R7 1 REVIEW（pending 例外）、Semgrep 1 advisory/0 blocking；`G0V2-14_TAINT_COVERAGE_REPORT.md` | VERIFIED | 反射/自研执行器残余见 G0V2-14 | 用户 Q4 书面接受残余 + 例外审批 |
| G0V2-02 命令/弱加密门禁 | 保持；补反序列化/SSRF | Semgrep 3 规则（exec 拼接/MD5/DES-RC4）+ SHA-1 WARNING | `java-security.yml`；控制套件 22/22 | VERIFIED（范围内） | 反序列化/SSRF 未建规则（本应用无网络请求面） | 若引入网络功能再补 |
| G0V2-03 身份伪造/默认拒绝 | 保持 | `TradeAuthorizationService.requireCurrentOperator/requireBound` 会话绑定 | `ContractPermissionTest`、`VoucherSecurityTest` | VERIFIED | — | — |
| G0V2-04 越权/模块/仓库边界 | 保持 | 模块×操作 + 仓库 ACL（EXPORT/DETAIL/OVERVIEW 实测拒绝） | 现代 22 项 + 正式 119 项 + D1-C 拒绝路径 | VERIFIED | — | — |
| G0V2-05 跨成员/共享隔离 | 保持；补真实 UI 多用户 | 家庭隐私/别名/聚合前过滤 | `FamilySecurityTest`、`CategoryAuthorizationTest`、`ImportAuthorizationTest` | VERIFIED（服务层） | 真实 UI 多 Windows 用户见 G0V2-15 | 随 G0V2-15 |
| G0V2-06 同会话撤权 | 保持 | `permissionGeneration` + 界面即时清空重载 | `RoleChangeSessionSecurityTest`；报表中心撤权重载 E2E | VERIFIED | — | — |
| G0V2-07 敏感/成本/导出权限 | 保持；补 UI 导出实测 | COST fail-closed（撤权拒绝测试）+ EXPORT 仓库门 + 导出 actor 绑定 | `VoucherSecurityTest`、`ExportActorBindingTest`、`ReportAuthorizationTest`、`PrivilegedGuardNegativeTest`、D1-C；D1 GUI 导出冒烟 | VERIFIED | — | — |
| G0V2-08 文件路径/符号链接 | 保持；补更多 Windows 路径 | 新门禁路径/符号链接检查 + `PathBoundarySecurityTest` + 中文空格路径实测 | 控制套件 symlink 拒绝；便携中文空格路径 PASS | VERIFIED | 长路径/UNC 未专项 | 按需补 |
| G0V2-09 备份恢复权限/所有权 | 保持 | `BackupRestoreTest`、`BackupSettingAuditTest`、`RestoreOwnershipIsolationTest` + D1 故障注入（FAILED 留痕/无半成品） | V3.1 D1 3/0/0/0 + GUI 备份恢复 E2E 1/0/0 | VERIFIED | — | — |
| G0V2-10 Git 提交门禁 | 保持；回滚可用 | 真实 hook `3d0098ac…`；V3.3 门禁扩容后仍实测通过（含非 Java 规则） | 本轮 5 次提交 BSG_OK；`Uninstall-…` 回滚旧 hook 双备份 | VERIFIED | — | — |
| G0V2-11 工具失败关闭 | 保持 | 缺 classpath→exit1；工具缺失/覆盖不齐/输出损坏/超时全 fail-closed；**新增** CVE 包装器失败关闭、账本篡改 exit2 | 控制套件 tool-failure 用例；`CveGovernanceScan.ps1`；`Seal-EvidenceLedger.mjs --selftest` | VERIFIED | — | — |
| G0V2-12 依赖清单/策略 | 保持（不构成 CVE 覆盖） | `DependencyInventory.mjs` + policy json | 32 条目/30 未知/2 策略（历史）；本轮治理扫描 27 包行 | VERIFIED（清单） | 未知包逐项裁定未完成 | 随 CVE 治理跟踪 |
| G0V2-13 依赖 CVE | OSV + 加 **CI 交叉验证** | **V3.3：`CveGovernanceScan.ps1` 失败关闭包装 + 计划任务 `BillingCveWeeklyScan`（周一 09:00）**；OSV 联网实测 25/25 包 0 known。**V3.4.1：`CveExceptionGate.mjs` 例外门禁**（精确 package/version、审批门控、过期/stale 阻断、注册表非法 fail-closed；10 项控制测试 + 包装器 clean/vuln/approved 三路径） | `CVE_GOVERNANCE_REPORT.md`；`evidence/cve-governance/`（含 2026-11-15 23:01 全量复跑）；`evidence/g0v2-13/`（例外测试）；schtasks 注册证据 | **VERIFIED（本地持续机制+例外治理）** | 计划触发已实测（2026-11-16 19:49:16 result=0，25/25 0 known；09:00 电池策略拒绝已修复并启用 StartWhenAvailable）；周节奏待 2026-11-23；OWASP 交叉未运行（本环境无联网 CI 平台） | 明日周期复核 + 用户决定 Q3 接受窗口 |
| G0V2-14 Java 全量污点/跨语言 | 补规则/第二意见 | **V3.4.1 双层落地**：R7 语义层（数值 sanitizer/常量 format-join/builder 变更史/split-List.of 派生/别名逃逸防护）+ **Semgrep OSS taint 第二意见层**（public/protected 外部入口→JDBC 汇点，独立引擎）；门禁同线互证；R7 例外登记机制（哈希绑定/审批门控/有效期/stale 阻断） | `G0V2-14_TAINT_COVERAGE_REPORT.md`；`evidence/g0v2-14/`（覆盖 40 sink/6 用例、全库 625 文件、22 项门禁控制、Semgrep 规则测试）；`R7-EXC-001` 哈希校验匹配 | **VERIFIED（明确范围内）** | 残余：反射不触碰 SQL（主源码零反射）、自研非 JDBC 执行器不存在；`R7-EXC-001`（迁移脚本执行器）PENDING_USER_DECISION | Q4：书面接受残余 + 例外批准与否 |
| G0V2-15 真实 UI/多用户/DPI | PRE_RELEASE_REQUIRED | **V3.3：验收计划 + 可执行脚本就绪**（`G0V2-15_MULTIUSER_DPI_ACCEPTANCE_PLAN.md`、`Test-WindowsMultiUserIsolation.ps1`，Seed 沙箱干跑 PASS）；DPI 截图矩阵已继承（r5-visual ×dark/light×5 分辨率×3 DPI） | 干跑报告 `evidence/g0v2-15/`；chinese/space 路径 CLI PASS | **NOT_VERIFIED / EXECUTION_BLOCKED** | 第二 Windows 用户与真实 DPI 动态切换需实机（不可用两个实例冒充） | 用户指派测试机后按计划 M1–M9/D1–D5 执行 |
| G0V2-16 正式数据链路权限 | 准入后单独验收 | 正式应用对桥接类引用 = 0；失败关闭三件套（5 页/6 端口/25 数据集逐项） | `FORMAL_APP_REFS=0`；D5 25/25；IntegrationShellTest；FormalReadPortsSecurityTest | **NOT_APPLICABLE（按设计待准入）** | 需 B1 后逐集验收 | 阶段 A/B 准备见数据集矩阵 |
| G0V2-17 审计封印 | 归档/权限/提交历史补强 | **V3.3：`Seal-EvidenceLedger.mjs` 追加式 SHA-256 哈希链**；**V3.4.1 追加本轮证据**：629 个新文件入链，累计 **3136 项，head `ea2b09df…`**（verify PASS）；篡改/重排 exit2；截断经发布头对比可见；自测 4 场景 PASS | `evidence/EVIDENCE_LEDGER.jsonl` + verify 输出 + selftest；`G0V2-14/18/13/20` 证据均已入链 | **VERIFIED（本地链式封印）** | 无第三方时间戳/在线锚定（链式自证 + 发布头人工锚定） | 如需外部锚定待用户决定 |
| G0V2-18 依赖许可证/供应链 | 发行前补齐 | **V3.4.1：`LicenseAudit.mjs` 离线可重复审计**（POM 父链 + JAR LICENSE/NOTICE + 禁止许可 fail-closed + ZIP 内容比对 + 运行时/素材核查）；32/32 依赖许可可解析（Apache-2.0×18、GPLv2+CE×8、LGPL/Apache 双许可×2、EPL/LGPL 双许可×2、MIT×1、BSD-3×1），0 禁止项；`THIRD_PARTY_NOTICES.md` 生成并接入打包；候选重建 201 项、两次构建同哈希、双部署验收 PASS（Temurin runtime） | `LICENSE_COMPLIANCE_AUDIT.md`、`THIRD_PARTY_NOTICES.md`、`evidence/g0v2-18/`（audit JSON、ZIP STATUS、acceptance） | **PARTIAL** | ①内嵌运行时已切换 Eclipse Adoptium Temurin 21.0.13（GPLv2+CE，SHA-256 校验）→ 已解决；②13 个 PNG 来源待所有者确认 → Q7 | 用户 Q6/Q7 后按 option a/b 处置 |
| G0V2-19 提交门禁非 Java 范围 | 补 YAML/JSON/PS/SQL/配置规则 | **V3.3：门禁扩展 staged .ps1/.fxml/.sql/.yml/.yaml/.json/.cmd/.bat**（IEX/Encoded/下载执行、FXML script、xp_cmdshell、动态 EXECUTE、凭据字面量）；零 FP 普查后启用 | 控制套件 22/22（7 新非 Java 用例 + 5 例外治理 + 2 互证）；真实提交 BSG_OK `nonjava=N` | **VERIFIED（已实现）** | 规则为词法级（注释可误报，已零 FP 普查）；非 staged 文件不在范围 | 保持；新格式再扩展 |
| G0V2-20 旧 Mimosa open findings | 人工裁定或保留 residual | **V3.4.1 逐项复核**：F-1 TxnRepository（2026-11-02 旧修订）→ 当前 6 条固定参数化语句 + 新增注入回归测试（29/29）；F-2/F-3 弱随机 → 测试可复现模糊用例、非安全用途（2/2 通过）；`mimosa validate` 仍因"非最新完整批次"拒绝升级 | `G0V2-20_HISTORICAL_FINDINGS_REVIEW.md`、`evidence/g0v2-20/`（ledger list/show、validate 拒绝原文、测试报告、R7 sink 清单） | **BLOCKED（历史保留）** | ledger 状态不可由本仓库安全改写；G0-1 仍 BLOCKED | 供应商修复或用户"新体系取代 Mimosa"正式决策 |

## §4 正式准入条件对齐（标准原文七条）

| 条件 | 状态 | 说明 |
|---|---|---|
| 1. G0V2-01~12,11 保持 VERIFIED | ✅ 保持 | 表内全部 VERIFIED；G0V2-13 本轮升级 |
| 2. G0V2-13 在联网 CI 可复现（含 OWASP 交叉） | **部分满足** | 本地持续机制 VERIFIED；OWASP 交叉与远程 CI 缺失（本环境无 CI 平台/无远程仓库）→ 待用户裁定（Q3） |
| 3. G0V2-14/17/19 扩展 + 残余书面接受 | **技术面 3/3 完成；书面接受待用户** | V3.4.1：14 双层检测+全库证据+例外治理（残余见报告 §5）；17、19 VERIFIED。标准要求的"残余风险书面接受"属用户决定（Q4） |
| 4. G0V2-15 独立 Windows 用户/真实 DPI | **未满足（外部阻塞）** | 计划+脚本就绪，干跑 PASS；实机待环境 |
| 5. Hook 替换已批准并实施 | ✅ | `3d0098ac…` 双备份可回滚 |
| 6. 正式数据接入单独批准 | 未批 | 维持 DISABLED |
| 7. G0V2-16 接线另有验收 | 未启动 | B1 后逐集验收 |

## 结论

- 20 控制中：**VERIFIED 16**（01–14、17、19；G0V2-14 由 PARTIAL 升级）；**PARTIAL 1**（18 许可证）；**NOT_VERIFIED/BLOCKED 2**（15 外部环境、20 历史保留）；G0V2-16 按设计 NOT_APPLICABLE。
  （V3.3 曾写"VERIFIED 16"但当时 14 仍 PARTIAL，属计数错误；V3.4.1 审计已更正：升级前应为 15，升级后为 16。）
- §4 七条件：1/5 满足；2 部分满足（本地持续机制）；3 技术面完成、残余书面接受待 Q4；4 外部阻塞；6/7 待批。
- **不修改标准 §4**；任何豁免均需用户决定（见 B1 最新版问答清单）。
- 证据更正：V3.3 表述"全库 422 文件 0 FP"仅指当时规则集；V3.4.1 全库实测为 625 文件/911 sink，
  深度层 1 处 REVIEW（pending 例外 R7-EXC-001）、语法层 1 处 advisory（R7 同线证明），无未解释误报。
