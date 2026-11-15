# Gate 0 正式准入审批请求（B1）

- 日期：2026-11-15
- 申请人：Billing 工程（自主执行，非人工批准）
- 审批人：用户
- 状态：**WAITING_USER_APPROVAL**

## 1. 请求内容

按 `GATE0_SECURITY_ACCEPTANCE_STANDARD_V2.md` 的正式准入条件，请求对以下三项
作出批准/驳回决定：

| 项 | 内容 | 前置条件（全部已满足或留待批准后执行） |
|---|---|---|
| B1 | Gate 0 正式准入 | 下表技术证据全部就绪 |
| B2 | 25 数据集正式适配启动 | B1 批准后逐数据集接正式端口（每集独立验收） |
| B3 | 正式发行批准 | B1 + B2 完成后按 FINAL_PROJECT_ACCEPTANCE 重新判定 |

## 2. 技术证据清单（全部可复核）

| 证据 | 位置 | 结果 |
|---|---|---|
| 新安全体系验收 | `SECURITY_ACCEPTANCE_VERIFIED`（本地 Semgrep 6 规则 0 FP + R7 691 sinks + OSV 28/0） | PASS |
| Git Hook | `3d0098ac…`（每提交强制执行；本轮 6 提交全过；R7 曾正确拦截动态 PRAGMA 拼接并已修复） | ACTIVE |
| 25 数据集失败关闭 | ReportGatewayTest 7/7/0（含 D5 全 25 数据集逐项 run/export 拒绝） | PASS |
| 5 页 Shell 拒绝 | IntegrationShellTest productionShellDeniesEveryPage | PASS |
| 6 读端口失败关闭 | FormalReadPortsSecurityTest（未配置+撤权双态） | PASS |
| 期初全链路 | OPENING_BALANCE_ACCEPTANCE_V1 + 探针 17/17 | PASS |
| 财务口径 | D-08=A/D-09=A/D-10=A/D-11=B 正式实现 + 金向量逐项一致（9 项对账测试） | PASS |
| 权限 | COST fail-closed + EXPORT/仓库 ACL + 撤权即时清空 | PASS |
| 便携候选 | RC_PROVENANCE_VERIFIED（jar `92e3a831…`，zip `0e1e994a…`，sourceCommit `1291d45…`）+ 可重现构建 PASS + PORTABLE_DEPLOYMENT_VERIFIED | PASS |
| 回归 | 正式 1328/0/0/23 + 集成 150/0/0 BUILD SUCCESS（23 skip 全分解无残留） | PASS |

## 3. 残余风险（须由审批人知悉）

1. G0-1 历史 Mimosa 封印扫描缺陷**保留为历史 BLOCKED**，不因新体系而改写。
2. 本地静态规则的深度语义分析由 R7 承担，Semgrep 层为快速粗网（文档化分层）。
3. OSV 未命中不等于无漏洞；本地依赖审计为辅助而非替代。
4. 25 数据集适配在批准后仍需逐集真实数据验收，本次不含。

## 4. 批准后立即执行的动作

1. 正式数据提供器按白名单接入（先 5 个已验证端口族，逐集验收）。
2. 每接入一集执行：正式数据只读查询 → 权限边界复验 → 与合成口径对账 → 台账登记。
3. 全部 25 集完成后重新判定 FINAL_PROJECT_ACCEPTANCE 行 2/7。

## 5. 审批方式

用户对本文件任一行作出「批准/驳回 + 日期 + 备注」，即视为对应决定；
`MASTER_DECISION_REGISTER` 将登记 D-13（Gate 0 V2 正式准入）。
