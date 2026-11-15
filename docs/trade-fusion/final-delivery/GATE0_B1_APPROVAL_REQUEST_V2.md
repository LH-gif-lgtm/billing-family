# Gate 0 / B1 正式准入审批请求 V2（2026-11-15）

- 版本说明：本 V2 **不覆盖** `GATE0_B1_APPROVAL_REQUEST.md`（v1 保留为历史）；
  V2 依据 V3.2 独立审计（EV-12/N-01..N-05）与 V3.3 整改结果重新整理。
- 当前状态：`B1=PENDING_USER_DECISION`；`FORMAL_ACCESS=DISABLED`；`GATE0=NOT_APPROVED`
- 用户既有决定（2026-11-15）：**暂不决定，先审查**——V2 不改变该边界。

## 1. 安全标准版本与符合性

- 标准：`GATE0_SECURITY_ACCEPTANCE_STANDARD_V2.md`（**原文未修改**）
- 逐条符合性：`GATE0_V2_STANDARD_COMPLIANCE_MATRIX.md`（20 控制，
  VERIFIED 16 / PARTIAL 2 / EXECUTION_BLOCKED 1 / 历史 BLOCKED 1）
- §4 七条件对齐：1/5 满足；2/3 部分满足（自主上限已达）；4 外部阻塞；6/7 待批

## 2. 关键状态

| 项 | 状态 | 证据 |
|---|---|---|
| G0-1 | **BLOCKED（历史保留，未改写）** | `G0-1_PIPELINE_LOSS_ANALYSIS.md`；3 open findings |
| G0-2 | PASS（独立项） | `evidence/gate0/g02-pass-20261113-1907/`（elevated, 2/0/0/0） |
| 新安全门禁 | ACTIVE | hook `3d0098ac…`；控制套件 15/15；R7 曾真实拦截并驱动修复 |
| CVE 治理（G0V2-13） | **本地持续机制 VERIFIED** | `CveGovernanceScan.ps1` + 计划任务（周一 09:00）；首跑 25/25 包 0 known；`CVE_GOVERNANCE_REPORT.md`；真实周期触发=CONFIGURED_NOT_YET_OBSERVED |
| 扫描扩展（G0V2-14/17/19） | 17、19 **VERIFIED**；14 **PARTIAL** | 链式证据账本 540 项 head `647704a9…`；非 Java staged 门禁 +15 用例；14 缺完整污点分析 |
| 多用户/DPI（G0V2-15） | **EXECUTION_BLOCKED** | 计划+脚本+Seed 沙箱干跑 PASS；第二 Windows 用户/实机 DPI 待环境 |
| 25 数据集 | 全部 A_READY，0 接入 | `DATASET_FORMAL_ADAPTER_READINESS_MATRIX.md`；D5 25/25 失败关闭 |
| 身份/权限边界 | VERIFIED | 会话绑定/撤权/COST/EXPORT/仓库过滤（见矩阵 G0V2-03..08） |
| 回滚机制 | 物理不接线（引用数 0） | 正式应用对 ReportGateway/FormalReadPorts/IntegrationBridge 引用=0；启用需新代码+过钩子 |
| 回归 | 正式 1328/0/0/23；集成 150/0/0 | `build/v31-final-regression.log` |

## 3. 历史四项残余风险（继承 v1，逐条更新）

| # | 残余 | 更新 |
|---|---|---|
| R-1 | G0-1 历史 BLOCKED | 维持；新体系为并行门禁，取代决策待用户（Q1） |
| R-2 | Semgrep 规则分层（快速层）+ R7 深度层 | 维持；分层已在 yml/矩阵文档化；14 项残缺见 R-5 |
| R-3 | OSV 未命中≠无漏洞 | **改善**：时点扫描 → 周计划任务持续治理（G0V2-13）；接受窗口待用户（Q3） |
| R-4 | 25 数据集适配未含 | 维持；A_READY 就绪，接入另行授权（本 V2 §6 明确排除） |

## 4. 新增风险（V3.2 审计 + V3.3 自检）

| # | 等级 | 描述 | 状态 |
|---|---|---|---|
| N-01 | MEDIUM | CVE 无远程 CI 周期扫描 | **本地持续机制已建**；远程 CI/OWASP 交叉仍缺（Q3） |
| N-02 | MEDIUM | G0V2-15 多用户/实机 DPI 未验 | EXECUTION_BLOCKED（外部环境） |
| N-03 | MEDIUM | G0V2-14 污点深度 | PARTIAL；需例外申请或第二意见工具 |
| N-04 | LOW | Hook 词法级非 Java 规则 | **已缓解**：零 FP 普查 + 控制用例；注释误报为已声明限制 |
| N-05 | LOW | 探针覆盖面 | 维持；由 1328 回归 + 20 GUI 补偿 |

## 5. 授权范围（本 V2 明确边界）

**B1 批准仅表示：认可当前独立安全体系作为 Gate 0 准入前置达到"可决策"状态，
并授权按阶段 A/B 推进隔离适配准备。** B1 **不包含**：

1. 真实账本/真实家庭数据访问；
2. 正式敏感 Service/Repository 接线；
3. 25 数据集一次性正式启用（须逐集单独授权）；
4. 任何正式财务写入；
5. 真实 MDB 迁移（OUT_OF_CURRENT_RELEASE_SCOPE 维持）；
6. 修改 Schema V17 / 已批财务政策。

## 6. 分阶段授权说明（Q2）

| 阶段 | 内容 | 当前 |
|---|---|---|
| A | 隔离适配准备（契约/权限/失败关闭/验收工具） | 已完成（A_READY×25） |
| B | 单数据集验收准备（隔离执行，§3 模板） | 待批准后逐集执行 |
| C | 正式数据接入 | **必须用户再次单独明确授权；A/B 完成不自动进入 C** |

## 7. 批准后动作清单（不含 C）

1. 按 §3 模板逐集执行 B，产出每集独立验收记录；
2. 每集完成后更新 `DATASET_FORMAL_ADAPTER_READINESS_MATRIX` 并追加证据封印；
3. 全部 B 完成后重新提交"正式数据接入"独立申请（C）。

## 8. 撤销授权与回滚

- 撤销 B1：不产生任何运行时效果（未接线）；停止 B 工作并恢复 FORMAL_ACCESS=DISABLED 表述；
- 回滚机制：`Uninstall-BillingSecurityHook.ps1`（hook 旧版双备份）；证据账本可独立 verify；
- B 阶段全部在隔离环境（合成数据），撤销不涉及真实数据恢复。

## 9. 需要用户决定（合并 Q1..Q3，保留编号）

| 编号 | 问题 | 可选方案 | 推荐 | 不决定的影响 |
|---|---|---|---|---|
| Q1 | §4 条件 2/3/4 定性 | a 全硬前置｜b 部分硬前置+其余书面残余接受｜c 全降级残余 | b | B1 无法按标准原文判定 |
| Q2 | B1 是否含立即适配 | a 含｜b 仅准入，适配另行批准 | b | 范围模糊 |
| Q3 | CVE 无远程 CI 的接受窗口 | a 接受至 CI 建立｜b 阻断 | a | 依赖更新无自动告警 |
| Q4 | G0V2-14 污点深度处置 | a 正式例外申请（残余接受）｜b 补第二意见工具后重提 | a（当前无反射热路径） | 条件 3 无法闭合 |
| Q5 | G0V2-15 环境 | a 用户指派两台/双用户测试机执行计划｜b 书面残余接受后先发行、后补测 | a | 条件 4 无法闭合 |

审批方式：对 Q1..Q5 逐项「选择 + 日期」；主控将登记 D-13。
