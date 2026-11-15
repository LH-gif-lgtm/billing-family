# Gate 0 / B1 独立复审报告 V3（2026-11-15）

- 性质：对 `GATE0_B1_APPROVAL_REQUEST_V3.md` 与 V3.4.1 整改产物的**独立只读复审**；
  不删除/覆盖 v1/v2 审计；不批准任何事项。
- 复审对象：HEAD `af6d3cd`（V3.4.1 工作提交后）+ 工作区（仅 3 个受保护文件修改）
- 用户边界：`B1=PENDING_USER_DECISION`；`FORMAL_ACCESS=DISABLED`；`GATE0=NOT_APPROVED`

## 1. 独立复核方法

只读核对 + 复核运行（不修改源码/证据/ledger）：

```text
git rev-parse HEAD / git status / hook sha256
node tools/security/Seal-EvidenceLedger.mjs --verify
node tools/security/Test-G0V2-14Taint.mjs
node tools/security/Test-BillingSecurityGate.mjs
node tools/security/Test-CveExceptionGate.mjs
node tools/security/LicenseAudit.mjs
java tools/security/R7SqlCheck.java src/main/java <cp>   （及 src/test/java）
mvn -o -f p5-modern/pom.xml ... ReportGatewayTest（D5）
```

## 2. 独立复核结果

| 复核项 | 实测 | 判定 |
|---|---|---|
| HEAD / 分支 | `af6d3cd` / `feature/trade-fusion-p4-r1-closure` | 与申请一致 |
| 受保护文件 | 仅 `TradeGuiE2ETest.java`、`native-save-picker.ps1`、`R6CallGraph.java` 处于 M | 未被覆盖/还原 |
| Hook | `3d0098ac7ee8…`（sha256） | 与 V7.2 记录一致 |
| 证据链 | `EVIDENCE_LEDGER_VERIFIED entries=1712 head=06a2efdd…` | 链完整；终封后以最新数字为准 |
| G0V2-14 覆盖 | `40 sink / 21 拦 / 19 放`；全库 main `423/714/1`、test `202/197/0`；Semgrep `625 文件 1 advisory` | PASS（1 pending 例外如实存在） |
| 门禁控制组 | `BSG_CONTROLS_VERIFIED realRepoHookUnchanged=true`；22/22 | PASS |
| CVE 例外门禁 | `CVE_EXCEPTION_GATE_CONTROLS=PASS`（10/10） | PASS |
| 许可证审计 | 32/32 OK、0 禁止；ZIP 32/32；runtime Oracle REVIEW；assets REVIEW | 与申请 §2 一致 |
| D5 | `ReportGatewayTest` 7/7，含 `unconfiguredGatewayDeniesAllTwentyFiveDatasetsIndividually` | PASS |
| 正式应用桥接引用 | `grep src/main/java` ReportGateway/FormalReadPorts/IntegrationBridge = 0 | 与"未接线"一致 |

## 3. 对申请主张的核对

| 主张 | 核对 | 结论 |
|---|---|---|
| "20 控制 VERIFIED 16 / PARTIAL 1 / NOT_VERIFIED·BLOCKED 2 / N/A 1" | 逐行解析矩阵：01–14、17、19 =16 VERIFIED；18 PARTIAL；15、20 BLOCKED；16 N/A | **成立**（发现并更正 V3.3 的计数错误：原写 16，但当时 14 为 PARTIAL，应为 15；本轮升级后为 16） |
| "G0V2-14 双层检测与全库证据" | 复核运行 + 证据目录 | 成立；残余与 `R7-EXC-001` 已在报告 §5/§6 如实列出 |
| "G0V2-18 依赖面 32/32" | 复核运行（POM 父链 + JAR 实体） | 成立；运行时/素材仍 REVIEW_REQUIRED，未被包装为完成 |
| "候选重建/双部署" | ZIP 187 项含 notices；sha `93f6d784…` 两次一致；`PORTABLE_DEPLOYMENT_VERIFIED` | 成立 |
| "G0V2-20 逐项定性" | ledger 3 open 原文 + validate 拒绝原文 + 测试 | 成立；未改写 ledger，未宣称关闭 |
| "未访问真实账本" | 正式桥接引用 0；便携验收 `realLedgerMetadataUnchanged=True`；测试路径均在 build/** | 成立（基于现有证据） |

## 4. 历史发现处理（承 V2）

| 发现 | 状态 | 说明 |
|---|---|---|
| EV-12（§4 表述冲突） | RESOLVED | V3 §3 将未满足条件逐项列明并转 Q1–Q8 |
| N-01（CVE 无周期） | PARTIALLY_RESOLVED | 本地周任务 + 例外门禁 VERIFIED；首触发待 2026-11-16 09:00；远程 CI 仍缺（Q3） |
| N-02（多用户/DPI） | UNRESOLVED（EXTERNAL） | 计划/脚本/沙箱 Seed 就绪；无第二交互账户（Q5） |
| N-03（污点/封印/非 Java） | RESOLVED（技术面） | 14 升级、17/19 VERIFIED；14 残余书面接受待 Q4 |
| N-04（Hook 非 Java 范围） | RESOLVED | 22/22 控制；注释误报为已声明限制 |
| N-05（探针覆盖） | UNCHANGED/ACCEPTED | 由 1328 回归 + 20 GUI 实机补偿（本轮源码零变更，未重复全量） |

## 5. 本轮新增发现

| 编号 | 等级 | 发现 | 处置 |
|---|---|---|---|
| V3-01 | LOW | V3.3 合规矩阵控制计数错误（VERIFIED 16 当时应为 15） | 已更正矩阵与 V3 申请；不影响安全结论 |
| V3-02 | MEDIUM | 内嵌 Oracle JDK 21 运行时再分发条款未决 | 如实列为 Q6；提供 Temurin 重建/个人使用/不内嵌三选项 |
| V3-03 | LOW | 13 个 PNG 来源无第三方线索但未获所有者确认 | Q7；`ASSET_PROVENANCE.md` 登记哈希 |
| V3-04 | LOW | `R7-EXC-001` 待批期间 Migrator 变更被门禁阻断 | 如实列为 Q4；不自行批准 |
| V3-05 | INFO | 许可证声明文件已随 ZIP，但 Oracle 运行时条款仍需用户定性 | 与 V3-02 合并 Q6 |

## 6. 残余与条件（未解决）

1. §4 条件 2：远程 CI/OWASP 交叉缺失（Q3）；
2. §4 条件 3：14 残余书面接受 + R7-EXC-001（Q4）；
3. §4 条件 4：真实第二用户/实机 DPI（Q5）；
4. G0V2-18：Oracle 运行时（Q6）与素材来源（Q7）；
5. G0V2-20 / G0-1：Mimosa ledger 升级规则与历史 BLOCKED（Q8）；
6. CVE 首周期触发证据待 2026-11-16 09:00 后复核。

## 7. 复审结论

**READY_WITH_CONDITIONS**

- V3.4.1 的工程整改与证据链自洽：申请中的数量、工具输出、候选哈希、门禁结果均可独立复现；
- 全部剩余条件均收敛为 Q1–Q8，无隐藏工程缺口；
- 本报告**不批准**任何事项；最终状态保持
  `B1=PENDING_USER_DECISION` / `FORMAL_ACCESS=DISABLED` / `GATE0=NOT_APPROVED`。

## 8. 变更边界声明

本复审未修改：标准原文、历史审计 v1/v2、B1 申请 v1/v2、三份受保护 R6/R7 文件、
Schema V17、正式发行目录与真实账本。复核运行只读；证据账本未手工改写。
