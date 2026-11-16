# Gate 0 全域缺口登记表（V3.4.1）

- 日期：2026-11-15；基线：HEAD `0839a17`（本轮工作提交前）
- 依据：`GATE0_SECURITY_ACCEPTANCE_STANDARD_V2.md` 原文 + V3.2/V3.3 审计 + 本轮实测
- 用途：把**工程缺陷**与**用户审批事项**分开登记；本表不改变
  `B1=PENDING_USER_DECISION` / `FORMAL_ACCESS=DISABLED` / `GATE0=NOT_APPROVED`。

## 0. 分类与状态定义

| 分类 | 含义 | 本轮处理 |
|---|---|---|
| A | 可自主开发解决 | 直接修复并测试 |
| B | 可自主验证（含等待计划触发） | 到点复核，不提前宣称 |
| C | 依赖真实 Windows 环境（第二用户/实机 DPI/打印硬件） | 准备工具，保留 BLOCKED |
| D | 依赖外部服务或 CI 调度（厂商 ledger、远程 CI） | 保留外部阻塞 |
| E | 必须用户作出业务/风险/授权决定 | 收敛为最终问答 |
| F | 已完成 / 无需重复 | 引用既有证据 |

状态：`DONE / PARTIAL / BLOCKED / NOT_VERIFIED / WAITING_USER_APPROVAL / OUT_OF_SCOPE`

## 1. 汇总

| 类别 | 条目 | 说明 |
|---|---|---|
| F 已完成 | 14 | 20 控制中的工程面 + 本轮新增工具/证据 |
| A 自主修复 | 2 | 本轮已全部落地（SQL 深度、许可证审计工具等） |
| B 自主验证 | 1 | 2026-11-16 09:00 首次计划触发复核 |
| C 外部环境 | 3 | 多用户、DPI、打印硬件 |
| D 外部服务/CI | 2 | Mimosa ledger 升级规则、远程 CI/OWASP |
| E 用户决定 | 7 | §4 条件定性、B1 范围、CVE 窗口、14 残余、15 环境、18 运行时/素材 |

## 2. 逐项登记

| ID | 风险 | 标准要求 | 当前实现 | 当前证据 | 缺口 | 根因 | 依赖 | 解决方式 | 优先级 | 状态 | 验收标准 |
|---|---|---|---|---|---|---|---|---|---|---|---|
| GAP-A01 | 历史 SQLi 无对抗测试 | G0V2-20/业务完整性 | 新增 `TxnRepositoryTest.sqlMetacharactersInKeywordAreBoundLiterally`（5 载荷 + LIKE 转义 + 数据完整性） | `evidence/g0v2-20/`；29/0/0/0 | 无 | 历史 finding 未配回归 | — | 已修复 | P1 | DONE | 测试通过且载荷零匹配 |
| GAP-A02 | 许可证审计不可重复 | G0V2-18 | `LicenseAudit.mjs` + `THIRD_PARTY_NOTICES.md` + 打包强制校验；32/32 许可可解析 | `evidence/g0v2-18/`；候选双部署验收 | 无（依赖面） | 原先仅人工评审 | — | 已修复 | P1 | DONE | 工具可离线复跑；ZIP 含声明文件 |
| GAP-A03 | CVE 例外无机制 | G0V2-13 | `CveExceptionGate.mjs` + 注册表（审批/过期/stale/失败关闭）；10 项控制 + 三路径 | `evidence/g0v2-13/` | 无（机制面） | 原先仅文档描述 | — | 已修复 | P1 | DONE | 无批准即阻断；批准精确匹配才放行 |
| GAP-A04 | R7 全库误报/漏报未量化 | G0V2-14 | 双层检测 + 40 sink 用例 + 全库 625 文件/911 sink；FP/FN 矩阵；同线互证 | `G0V2-14_TAINT_COVERAGE_REPORT.md`；`evidence/g0v2-14/` | 无（明确范围内） | 原先仅样例 | — | 已修复 | P1 | DONE | 用例矩阵与全库数字可复现 |
| GAP-A05 | 旧 R7 工具副本可能误用 | 工程一致性 | `tools/trade/R7SqlCheck.java` 为 P5-R7 历史副本，未被当前门禁引用（active = `tools/security/R7SqlCheck.java`） | 本表 + 报告 §1 | 副本未同步 | 历史候选未清理（受保护工作区） | — | 文档标注（不删除） | P3 | DONE | 文档明确唯一权威路径 |
| GAP-B01 | 周期扫描未真实触发 | G0V2-13 §4.2 | 计划触发已实测：2026-11-16 19:49:16 result=0、25/25 0 known；09:00 电池策略拒绝（0x800710E0）已修复并启用 StartWhenAvailable | `evidence/cve-governance/20261116-194916/`；`evidence/g0v2-13/cve-task-settings-20261116.txt` | 周节奏下一触发 2026-11-23 09:00 | 首次自然周尚未到 | 计划任务 | 11-23 后复核周节奏 | P2 | DONE（触发机制）；周节奏待观察 | 新证据目录 + REPORT 可读；周触发再次成功 |
| GAP-C01 | 多用户隔离未实机验证 | G0V2-15 §4.4 | 计划 + 脚本 + 沙箱 Seed PASS；只读核查无可用个人第二账户 | `G0V2-15_...PLAN.md` §5；`evidence/g0v2-15/` | 真实 A/B 用户 M1–M9 | 无第二用户凭据；不得建号/提权 | 用户环境 | 用户指派测试机 | P1 | BLOCKED | M1–M9 全 PASS + ACL 证据 |
| GAP-C02 | 实机 DPI/多显示器未验证 | G0V2-15 | 截图矩阵继承（dark/light×5×3 DPI） | `evidence/g0v2-15/` + r5-visual | D1–D5 实机复核 | 单会话环境 | 用户环境 | 实机执行 | P1 | BLOCKED | D1–D5 人工复核记录 |
| GAP-C03 | 打印硬件未验收 | 发行可用性 | 分页打印逻辑有自动测试 | `TradePrintPaginationTest` 2/2 | 真实打印机走纸/页边距 | 无硬件 | 用户环境 | 用户打印验收 | P3 | BLOCKED | 实机打印样例 |
| GAP-D01 | Mimosa ledger 无法安全升级旧 finding | G0V2-20 | 3 条 open 已逐项定性；validate 拒绝升级 | `G0V2-20_...REVIEW.md`；`evidence/g0v2-20/` | ledger 状态仍 open | 厂商"最新完整批次"规则 | 供应商修复 | 保留 BLOCKED；用户可决定取代 | P2 | BLOCKED | 厂商提供合规升级路径 |
| GAP-D02 | 无远程 CI/OWASP 交叉 | G0V2-13 §4.2 | 本地计划任务 + OSV；例外门禁 | `CVE_GOVERNANCE_REPORT.md` | 远程 CI 周期、OWASP | 无远程仓库/CI 平台 | CI 平台 | 用户决定接受或建 CI | P2 | WAITING_USER_APPROVAL | workflow 实跑证据 |
| GAP-E01 | §4 条件 2/3/4 定性 | 标准 §4 | 技术面已完成；条件 4 外部阻塞 | 本表 + 合规矩阵 | 条件定性 | 需业务/风险判断 | 用户 | Q1 决策 | P0 | WAITING_USER_APPROVAL | 书面定性 + D-13 登记 |
| GAP-E02 | B1 授权范围 | B1 v2 §5–§7 | A 完成；B 待批；C 锁定 | `GATE0_B1_APPROVAL_REQUEST_V2.md` | 是否含 B 阶段 | 用户授权 | 用户 | Q2 决策 | P0 | WAITING_USER_APPROVAL | 明确 A/B/C 边界 |
| GAP-E03 | CVE 接受窗口 | 标准 §4.2 | 本地持续机制 VERIFIED；远程 CI 缺失 | 同上 | 接受或阻断 | 风险偏好 | 用户 | Q3 决策 | P1 | WAITING_USER_APPROVAL | 窗口/到期日 |
| GAP-E04 | G0V2-14 残余接受 | §4.3 | 反射/自研执行器残余有事实核查 | 报告 §5 | 书面接受 | 残余无法静态穷尽 | 用户 | Q4 决策 | P1 | WAITING_USER_APPROVAL | 接受或第二意见工具 |
| GAP-E05 | 多用户测试环境 | §4.4 | 计划/脚本就绪 | G0V2-15 计划 | 环境指派 | 外部环境 | 用户 | Q5 决策 | P1 | WAITING_USER_APPROVAL | 指派测试机 |
| GAP-E06 | 运行时再分发条款 | G0V2-18 | 内嵌 Oracle JDK 21.0.11；无本机 OpenJDK | `LICENSE_COMPLIANCE_AUDIT.md` §3 | 换 Temurin 或接受 Oracle 条款 | 工具链/法务选择 | 用户 | Q6 决策 | P0 | WAITING_USER_APPROVAL | 决策 + 重建/条款归档 |
| GAP-E07 | 素材来源确认 | G0V2-18 | 13 PNG 无元数据/无第三方线索；登记哈希 | `ASSET_PROVENANCE.md` | 所有者确认 | 来源知识在所有者 | 用户 | Q7 决策 | P2 | WAITING_USER_APPROVAL | STATUS: CONFIRMED |
| GAP-E08 | R7-EXC-001 例外审批 | G0V2-14/迁移脚本 | 条目哈希匹配、PENDING；门禁保持阻断 | `r7-exceptions.json`；`G0V2-14` 报告 §6 | 批准或拒绝 | 风险接受 | 用户 | 并入 Q4 决策 | P1 | WAITING_USER_APPROVAL | 批准（含到期）或拒绝后重构 |
| GAP-F01 | G0-1 历史 BLOCKED | 历史记录 | 原始证据/分析完好，未改写 | `G0-1_*.md` | 供应商修复/取代决策 | 厂商 sealed 投影缺陷 | 供应商/用户 | 保留 BLOCKED | P2 | BLOCKED | 供应商修复验证 |
| GAP-F02 | MSI 生命周期 | 发行范围 | 用户已定"非必选"；候选为 ZIP | 决策记录 | 无 | — | — | OUT_OF_SCOPE | P3 | OUT_OF_SCOPE | 不纳入本轮 |
| GAP-F03 | 真实 MDB 迁移 | 发行范围 | 用户已定"非必选"；代码/测试/文档保留 | `R12_MDB_*` | 无 | — | — | OUT_OF_SCOPE | P3 | OUT_OF_SCOPE | 保留不删除 |
| GAP-F04 | 25 数据集正式接入 | G0V2-16 | A_READY×25；0 接入；D5 25/25 拒绝 | `DATASET_...MATRIX.md` §5 | 无（按设计） | 未获授权 | 用户 B1 | 阶段 B/C 待批 | P1 | WAITING_USER_APPROVAL | 逐集 B 记录 + C 单独授权 |
| GAP-F05 | 证据链外部锚定 | G0V2-17 | 链式自证 1712 项 head `06a2efdd…` | `EVIDENCE_LEDGER.jsonl` | 无第三方时间戳 | 无外部锚定服务 | 可选 | 如需另行立项 | P3 | DONE（范围内） | verify PASS |

## 3. 工程 vs 审批分离

- **工程面已无可自主推进的 P0/P1 缺陷**：A 类全部落地；B 类只需到点复核；
  C 类缺环境；D 类缺外部服务；E 类均为风险/授权决定。
- 未把任何工程缺陷伪装成审批项：GAP-A01..A05 均给出代码/测试/工具修复；
  未把审批事项写成"已解决"。
- 未修改标准 §4、未自行接受任何风险例外、未降低任何门禁规则。

## 4. 本轮新增/更新证据索引

- `evidence/g0v2-14/`（双层覆盖、全库扫描、门禁控制）
- `evidence/g0v2-18/`（许可证审计、声明文件、候选重建、双部署验收）
- `evidence/g0v2-13/`（例外门禁控制、包装器三路径、真实复扫）
- `evidence/g0v2-20/`（ledger 快照、validate 拒绝、回归测试）
- `evidence/g0v2-15/`（环境只读核查、沙箱 Seed）
- `evidence/v341-business/`（业务定向复跑、金向量、D5）
- `evidence/EVIDENCE_LEDGER.jsonl`（1712 项，head `06a2efdd…`）
