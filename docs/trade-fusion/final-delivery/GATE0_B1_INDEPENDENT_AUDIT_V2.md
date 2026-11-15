# Gate 0 / B1 独立复审报告 V2（2026-11-15）

- 性质：对 V3.2 审计（`GATE0_B1_INDEPENDENT_AUDIT_2026-11-15.md`）发现的**逐项复审**；
  本报告不删除、不覆盖任何历史发现；v1 审计与 v1 申请保留为历史版本。
- 复审对象：`GATE0_B1_APPROVAL_REQUEST_V2.md` + V3.3 整改产物（HEAD `1f22f0b`）
- 复审方法：只读核对——源码/测试/脚本/证据目录/计划任务注册/封印链/schtasks 输出。
- 用户边界维持：B1=PENDING_USER_DECISION；FORMAL_ACCESS=DISABLED；GATE0=NOT_APPROVED。

## 1. 原始发现处理表

| 发现 | V3.2 状态 | V3.3 整改 | 复审结论 |
|---|---|---|---|
| **EV-12**（前置条件表述与标准 §4 冲突） | PARTIAL | B1 v2 §1/§5/§6 将 §4 条件 2/3/4 显式列为未满足并转入 Q1–Q5；不再混入"批准后执行" | **RESOLVED（表述）**；条件本身仍需用户定性（Q1） |
| **N-01**（CVE 无周期扫描） | MEDIUM | `CveGovernanceScan.ps1`（失败关闭）× 计划任务 `BillingCveWeeklyScan`（周一 09:00，已注册）+ 首跑 25/25 包 0 known；Skip 语义修复为 `SCAN_SKIPPED_NO_CVE_VERDICT` | **PARTIALLY_RESOLVED**：本地持续机制 VERIFIED；远程 CI/OWASP 仍缺（Q3） |
| **N-02**（多用户/实机 DPI） | MEDIUM | 验收计划+可执行脚本+Seed 沙箱干跑 PASS；两实例冒充已被计划明文禁止 | **UNRESOLVED（EXTERNAL_BLOCKED）**：待环境（Q5） |
| **N-03**（污点/封印/非 Java 扫描扩展） | MEDIUM | **17 VERIFIED**（540 项链式封印 head `647704a9…`）；**19 VERIFIED**（非 Java staged 门禁，控制套件 15/15）；14 仍 PARTIAL | **PARTIALLY_RESOLVED**：14 需例外申请或第二意见（Q4） |
| **N-04**（Hook 非 Java 范围） | LOW | 门禁已覆盖 staged ps1/fxml/sql/yml/yaml/json/cmd/bat；零 FP 全库普查后启用；注释误报列为已声明限制 | **RESOLVED** |
| **N-05**（探针覆盖面） | LOW | 无变化（1328 回归 + 20 GUI 实机补偿维持） | **UNCHANGED / ACCEPTED_AS_RESIDUAL** |

## 2. 独立复核的证据（本轮实查）

- 计划任务：`schtasks /query` 实测输出（下次运行 2026-11-16 09:00，用户级）；
- CVE 首跑：`evidence/cve-governance/20261115-155255/`（REPORT/osv.json/inventory.json）；
- 封印链：`evidence/EVIDENCE_LEDGER.jsonl` 540 行，`--verify` 输出
  `EVIDENCE_LEDGER_VERIFIED entries=540 head=647704a9…`；自测 4 场景（改内容→头变化、
  改存证→拒绝、重排→拒绝、截断→经发布头对比可见）；
- 门禁扩容：`Test-BillingSecurityGate.mjs` 15/15（7 个新非 Java 用例），
  真实提交输出 `BSG_OK … nonjava=N`；
- D5：`unconfiguredGatewayDeniesAllTwentyFiveDatasetsIndividually` 25/25 拒绝；
- 正式应用桥接引用：`FORMAL_APP_REFS=0`。

## 3. 未解决/残余（如实保留）

1. G0V2-14 污点深度（Q4）——本应用无网络/反射加载 SQL 的热路径，但无第二意见工具；
2. G0V2-15 实机多用户/动态 DPI（Q5）；
3. CVE 远程 CI 周期与 OWASP 交叉（Q3）；真实周触发 = CONFIGURED_NOT_YET_OBSERVED；
4. G0V2-20 旧 Mimosa 3 open findings（历史保留，人工裁定）；
5. G0V2-17 无第三方时间戳锚定（链式自证 + 发布头人工锚定，如需外部锚定另行立项）。

## 4. 复审结论

**READY_WITH_CONDITIONS**

- 与 V3.2 相比：EV-12/N-04 已解决；N-01/N-03 部分解决且可自主部分已达上限；
  N-02 外部阻塞；N-05 维持可接受残余。
- 剩余条件全部收敛为用户决策 Q1–Q5（见 B1 v2 §9），无隐藏工程缺口。
- 本报告**不批准**任何事项；最终状态保持
  `B1=PENDING_USER_DECISION` / `FORMAL_ACCESS=DISABLED` / `GATE0=NOT_APPROVED`。

## 5. 变更边界声明

本复审未修改：安全标准原文、历史审计 v1、历史 B1 申请 v1、三份受保护 R6/R7 文件、
正式发行目录与账本。V3.3 新增文档与工具均已通过正式 Hook 提交（SHA 见 git log）。
