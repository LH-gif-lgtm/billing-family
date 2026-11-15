# Gate 0 / B1 正式准入审批请求 V3（最终版，2026-11-15）

- 版本说明：本 V3 **不覆盖** v1（`GATE0_B1_APPROVAL_REQUEST.md`）与 v2
  （`GATE0_B1_APPROVAL_REQUEST_V2.md`）；v1/v2 保留为历史。V3 是 V3.4.1 自主收敛后的最终申请。
- 当前状态：`B1=PENDING_USER_DECISION`；`FORMAL_ACCESS=DISABLED`；`GATE0=NOT_APPROVED`
- 用户既有决定（2026-11-15）：**暂不决定，先审查**——本 V3 不改变该边界，不包含任何正式数据访问。

## 1. 标准与逐条符合性

- 标准：`GATE0_SECURITY_ACCEPTANCE_STANDARD_V2.md`（原文未修改）
- 逐条矩阵：`GATE0_V2_STANDARD_COMPLIANCE_MATRIX.md`
  - 20 控制：**VERIFIED 16 / PARTIAL 1 / NOT_VERIFIED·BLOCKED 2 / NOT_APPLICABLE 1**
    （01–14、17、19 VERIFIED；18 PARTIAL；15 外部阻塞；20 历史保留；16 按设计待准入）
  - 本轮将 G0V2-14 从 PARTIAL 升级为"明确范围内 VERIFIED"；
    G0V2-18 依赖面完成、运行时/素材待用户；G0V2-13/17/19 保持 VERIFIED；
    G0V2-15 外部环境阻塞、G0V2-20 历史保留。
- 全域缺口：`GATE0_FINAL_GAP_REGISTER.md`（A–F 分类；工程缺陷与审批事项分离）
- 证据链：`evidence/EVIDENCE_LEDGER.jsonl`，终封后 head 见 §11（append-only SHA-256 链）

## 2. 自 V2 以来的变化（V3.4.1 自主整改）

| 项 | V2 状态 | V3 状态 | 证据 |
|---|---|---|---|
| G0V2-14 污点深度 | PARTIAL | **VERIFIED（明确范围）**：R7 语义层扩展 + Semgrep OSS taint 第二意见 + 门禁同线互证 + 哈希绑定例外；40 sink 用例、全库 625 文件/911 sink | `G0V2-14_TAINT_COVERAGE_REPORT.md`、`evidence/g0v2-14/` |
| G0V2-18 许可证 | 未工具化 | 工具化：32/32 许可解析、0 禁止；notices 随 ZIP；候选重建+双部署验收；运行时/素材待 Q6/Q7 | `LICENSE_COMPLIANCE_AUDIT.md`、`THIRD_PARTY_NOTICES.md`、`evidence/g0v2-18/` |
| G0V2-20 历史 findings | 未逐项 | 3 条逐项定性：1 条修复+注入回归、2 条测试非安全用途；ledger 不可安全升级，G0-1 仍 BLOCKED | `G0V2-20_HISTORICAL_FINDINGS_REVIEW.md` |
| G0V2-13 CVE | 无例外机制 | 例外门禁实现（10/10 控制 + 包装器三路径）；真实复扫 25/25 0 known；周期触发待 2026-11-16 09:00 | `CVE_GOVERNANCE_REPORT.md`、`evidence/g0v2-13/` |
| G0V2-15 多用户/DPI | 计划就绪 | 环境复核：无可用个人第二账户（不建号/不提权）；沙箱 Seed 在重建候选上 PASS；实机仍 BLOCKED | `G0V2-15_...PLAN.md` §5 |
| G0V2-17 封印 | 1083 项 | 1712 项（本轮 629 新文件入链），verify PASS | `evidence/EVIDENCE_LEDGER.jsonl` |
| 业务完整性 | — | 定向复跑：trade 24/0/0/0、p5 151/0/0/0（金向量 + D5） | `V341_BUSINESS_INTEGRITY_REVIEW.md` |
| 事实更正 | "全库 422 文件 0 FP" | 实测 625 文件/911 sink：1 pending 例外 + 1 advisory，无未解释误报 | 合规矩阵结论 |

## 3. 标准 §4 七条件对齐

| 条件 | 状态 | 说明 |
|---|---|---|
| 1. G0V2-01~12 保持 VERIFIED | ✅ 满足 | 矩阵内全部 VERIFIED；本轮 G0V2-01 附加双层证据 |
| 2. G0V2-13 联网 CI 可复现（含 OWASP） | **部分满足** | 本地计划任务 + OSV + 例外门禁；远程 CI/OWASP 缺失（无 CI 平台）→ Q3 |
| 3. G0V2-14/17/19 扩展 + 残余书面接受 | **技术面 3/3 完成；书面接受待 Q4** | 14 明确范围；17/19 VERIFIED；残余见 14 报告 §5 与 R7-EXC-001 |
| 4. G0V2-15 独立用户/真实 DPI | **未满足（外部环境）** | 计划/脚本就绪；无第二交互账户与实机 DPI 条件 → Q5 |
| 5. Hook 替换已批准并实施 | ✅ 满足 | `3d0098ac…`；旧 Hook 双备份；回滚脚本 |
| 6. 正式数据接入单独批准 | 未批 | 维持 DISABLED |
| 7. G0V2-16 接线另有验收 | 未启动 | B1 后逐集 B/C |

## 4. 安全控制状态（摘要）

- VERIFIED：01 SQL 门禁（双层）、02 命令/弱加密、03 身份、04 越权/仓库、05 跨成员、
  06 撤权、07 COST/EXPORT、08 路径、09 备份恢复、10 Git 门禁、11 失败关闭、12 依赖清单、
  13 本地 CVE 持续+例外、14 污点双层、17 链式封印、19 非 Java 门禁。
- PARTIAL：18 许可证（依赖面完成；Q6/Q7 待定）。
- BLOCKED：15 多用户/DPI（外部环境）、20 Mimosa 历史（供应商/用户决定）。

## 5. B1 语义与最小授权范围

**B1 仅表示：认可当前独立安全体系与工程证据达到"可决策"状态，并授权按阶段 A/B 推进隔离适配准备。**
B1 **不包含**：

1. 真实账本/真实家庭数据访问；
2. 正式敏感 Service/Repository 接线；
3. 25 数据集一次性正式启用（须逐集单独授权）；
4. 任何正式财务写入；
5. 真实 MDB 迁移（`OUT_OF_CURRENT_RELEASE_SCOPE` 维持）；
6. 修改 Schema V17 / 已批财务政策。

| 阶段 | 内容 | 当前 |
|---|---|---|
| A | 隔离适配准备（契约/权限/失败关闭/验收工具） | 已完成（A_READY×25） |
| B | 单数据集验收准备（隔离执行，§3 模板） | 待 Q2 批准后逐集执行 |
| C | 正式数据接入 | **必须用户再次单独明确授权；A/B 完成不自动进入 C** |

## 6. 批准后动作（不含 C）

1. 按 `DATASET_FORMAL_ADAPTER_READINESS_MATRIX.md` §3 模板逐集执行 B，每集独立记录；
2. 每集完成更新矩阵并追加证据封印；
3. 全部 B 完成后另行提交"正式数据接入"申请（C）；
4. 若 Q6=a：授权下载 Temurin 21、重建候选并重跑许可证审计/双部署验收；
5. 若 Q4=a：将 `R7-EXC-001` 置为 APPROVED（含到期日与批准人）并登记；
6. 若 Q5=a：在指派测试机执行 M1–M9/D1–D5，回填证据。

## 7. 撤销与回滚

- 撤销 B1：无运行时效果（未接线）；停止 B 工作并恢复 `FORMAL_ACCESS=DISABLED` 表述；
- Hook 回滚：`Uninstall-BillingSecurityHook.ps1`（旧 Hook 双备份）；
- 证据账本可独立 verify；B 阶段全部在隔离环境（合成数据），撤销不涉及真实数据恢复。

## 8. 未访问真实账本的证明

- 正式应用对桥接类引用 = **0**（`grep -rn ReportGateway/FormalReadPorts/IntegrationBridge src/main/java`）；
- 本机数据目录未被读写：所有 CLI/验收均在 `build/**` 沙箱 `%LOCALAPPDATA%` 下执行；
  `Test-RcPortableAcceptance.ps1` 明确断言 `realLedgerMetadataUnchanged=True`；
- 测试/夹具全部为合成数据；MDB 仅保留历史代码/测试/文档，未访问真实样本；
- 未执行任何正式财务写入、未修改 Schema V17、未改动已批财务政策。

## 9. 需要用户决定（Q1–Q8）

| 编号 | 决策背景 | 当前事实 | 可选方案 | 推荐 | 影响/不决定后果 |
|---|---|---|---|---|---|
| Q1 | 标准 §4 条件 2/3/4 存在不可自主消除的缺口 | 2 缺远程 CI；3 技术完成、残余待书面接受；4 外部环境 | a 全硬前置（继续阻断）｜b 部分硬前置+其余书面残余接受｜c 全降级 | **b** | 不决定 → B1 无法按标准原文判定，维持 PENDING |
| Q2 | B1 是否含立即适配 | A 完成；B 待批；C 锁定 | a 含 B｜b 仅准入，适配另行批准 | **b** | 范围模糊；不决定 → 仅保持准入材料 |
| Q3 | CVE 无远程 CI 的接受窗口 | 本地周任务+OSV+例外门禁；远程 CI 缺 | a 接受至 CI 建立（写到期）｜b 阻断发行 | **a** | 不决定 → 依赖治理无正式窗口 |
| Q4 | G0V2-14 残余 + 迁移脚本例外 | 反射不触碰 SQL；无自研执行器；R7-EXC-001 哈希匹配待批 | a 书面接受残余+批准例外（到期 2027-02-28）｜b 拒绝并重构 | **a** | 不决定 → Migrator 变更持续被阻断，条件 3 无法闭合 |
| Q5 | 多用户/DPI 环境 | 计划/脚本就绪；无第二交互账户 | a 指派测试机｜b 书面残余接受后发行、后补测 | **a** | 不决定 → 条件 4 无法闭合 |
| Q6 | Oracle JDK 运行时再分发 | ZIP 内嵌 Oracle 21.0.11；本机无 GPLv2+CE JDK | a 授权 Temurin 下载重建｜b 确认个人/家庭使用并接受 Oracle 条款（归档）｜c 不内嵌运行时 | **a**（许可最清晰）；若仅个人使用可选 b | 不决定 → 发行物许可状态不闭合 |
| Q7 | 13 个 PNG 素材来源 | 无元数据/无第三方线索，逐文件哈希已登记 | a 确认为项目自产｜b 提供第三方可再分发许可 | **a**（若属实） | 不决定 → G0V2-18 保持 REVIEW_REQUIRED |
| Q8 | Mimosa/G0-1 历史处置 | 3 open 逐项定性；ledger validate 拒绝；G0-1 BLOCKED | a 正式记录"新体系取代、G0-1 保留 BLOCKED"｜b 等待供应商修复 | **a** | 不决定 → G0V2-20 永久挂起，B1 审议含未决项 |

**审批方式**：对 Q1–Q8 逐项「选择 + 日期」；主控登记 D-14。
本表不构成任何预批准；未选择项一律保持现状。

## 10. 变更边界声明

本 V3 未修改：标准原文、v1/v2 申请与审计、三份受保护 R6/R7 文件、Schema V17、
正式发行目录、真实账本。所有工具/文档变更均经正式 Hook 提交（SHA 见 git log）。

## 11. 终封信息（提交后回填）

- 证据链：entries / head 以 `GATE0_V2_STANDARD_COMPLIANCE_MATRIX.md` 与
  `MASTER_RESUME_GUIDE.md` 的终封数字为准；本文件不复制易变哈希，避免文档与链头互相追赶。
