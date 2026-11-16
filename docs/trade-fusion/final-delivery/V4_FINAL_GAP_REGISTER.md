# V4 最终全域缺口登记表

- 日期：2026-11-16；基线：HEAD `f40f8c6`（V4 工作提交后）
- 状态定义：DONE / PARTIAL / BLOCKED / NOT_VERIFIED / WAITING_USER_APPROVAL / OUT_OF_SCOPE
- 原则：工程缺陷与用户审批分离；不把未执行写成 PASS；不访问真实账本。

## 1. 汇总

| 分类 | 条目 | 说明 |
|---|---|---|
| A 自主工程 | 5 | 本轮已全部完成 |
| B 自主验证/调度 | 2 | CVE 周节奏、远程 CI/OWASP |
| C 真实环境 | 2 | 第二 Windows 用户、实机 DPI/打印 |
| D 外部服务 | 1 | Mimosa ledger 升级规则 |
| E 用户决定 | 9 | 标准定性、授权范围、CVE 窗口、14 残余、多用户环境、素材、Mimosa 取代、决策参数政策、正式发行 |
| F 完成/范围外 | 6 | 报表、25 数据集、统一 dev 入口、Temurin、候选、MSI/MDB |

## 2. 逐项

| ID | 风险 | 标准/目标 | 当前实现 | 证据 | 缺口 | 根因 | 依赖 | 解决方式 | 优先级 | 状态 | 验收标准 |
|---|---|---|---|---|---|---|---|---|---|---|---|
| V4-A1 | 报表 200 截断/列位置猜聚合 | V4 §3 | 全量分页读取 + 显式 FieldMeta.Aggregation；29 项测试 | `V4_REPORT_CORRECTNESS_ACCEPTANCE.md`；`evidence/v4-report/` | 无 | — | — | 已完成 | P0 | DONE | 0–1200 行/分组/导出/权限全绿 |
| V4-A2 | 25 数据集只有契约 | V4 §5 | 25/25 隔离适配；19 完全正式、6 保守参数+不足标注；10 项适配器测试 | `V4_DATASET_25_ACCEPTANCE_MATRIX.md`；`evidence/v4-formal-adapter/` | 6 集生产决策配置 | 无正式提前期/MOQ/服务水平 | 政策 | 已完成隔离适配；生产用待 Q9 | P1 | DONE（隔离） | 25 集列契约/DB/权限/GUI |
| V4-A3 | 现代 UI 无正式数据 | V4 §6 | dev-only DatasetBrowser + UnifiedIsolatedApp；真实 Stage 25 集 | `V4_UNIFIED_GUI_E2E_REPORT.md` | 正式产品 UI 接线 | Gate 0/B1 边界 | Q2/Q10 | dev 验收完成 | P1 | DONE（dev） | Stage 逐集 25 + 跨模块刷新 |
| V4-A4 | Oracle runtime 许可 | V4 §9 | Temurin 21.0.13+9，SHA-256 校验；重建 ZIP | `V4_PORTABLE_RELEASE_ACCEPTANCE.md`；`evidence/v4-release/` | 无 | — | — | 已完成 | P0 | DONE | 运行时 vendor=Adoptium，ZIP 可重现 |
| V4-A5 | 声明文件缺失 | G0V2-18 | notices 随 ZIP，运行时更新 | `THIRD_PARTY_NOTICES.md` | 无 | — | — | 已完成 | P1 | DONE | ZIP 内 notices 存在 |
| V4-B1 | CVE 周节奏未观察 | G0V2-13 | 2026-11-16 19:49 计划触发 result=0；下次 11-23 | `evidence/cve-governance/20261116-194916/` | 下一自然周触发 | 时间未到 | 计划任务 | 11-23 复核 | P2 | PARTIAL | 周触发再次成功 |
| V4-B2 | 无远程 CI/OWASP | G0V2-13 | 本地 OSV + 例外门禁 | `CVE_GOVERNANCE_REPORT.md` | 远程 CI/OWASP | 无平台 | CI/Q3 | 用户决定接受或建 CI | P2 | WAITING_USER_APPROVAL | workflow 证据 |
| V4-C1 | 第二 Windows 用户未验 | G0V2-15 | 计划/脚本/沙箱 Seed | `G0V2-15_...PLAN.md` | M1–M9 | 无第二交互账户 | 用户环境 | Q5 | P1 | BLOCKED | 真实双用户 PASS |
| V4-C2 | 实机 DPI/打印未验 | G0V2-15/发行 | 截图矩阵继承 | `evidence/g0v2-15/` | D1–D5/打印 | 单会话/无硬件 | 用户环境 | Q5/打印验收 | P2 | BLOCKED | 实机记录 |
| V4-D1 | Mimosa ledger 无法升级 | G0V2-20 | 3 open 逐项定性；validate 拒绝 | `G0V2-20_HISTORICAL_FINDINGS_REVIEW.md` | ledger 状态 | 厂商规则 | 供应商/Q8 | 保留 BLOCKED | P2 | BLOCKED | 合规升级路径 |
| V4-E1 | §4 条件定性 | 标准 §4 | 2 缺远程 CI；3 残余；4 环境 | `GATE0_B1_APPROVAL_REQUEST_V4.md` | 用户定性 | 风险判断 | 用户 | Q1 | P0 | WAITING_USER_APPROVAL | 书面选择 |
| V4-E2 | B/C 授权范围 | B1 §5 | 隔离 B 已完成（dev） | 同上 | C 未授权 | 用户授权 | 用户 | Q2/Q10 | P0 | WAITING_USER_APPROVAL | 明确 C 边界 |
| V4-E3 | CVE 接受窗口 | §4.2 | 本地持续机制 | `CVE_GOVERNANCE_REPORT.md` | 窗口 | 风险偏好 | 用户 | Q3 | P1 | WAITING_USER_APPROVAL | 窗口/到期 |
| V4-E4 | 14 残余 + R7-EXC | §4.3 | 双层检测；例外 pending | `G0V2-14_TAINT_COVERAGE_REPORT.md` | 书面接受/批准 | 残余无法穷尽 | 用户 | Q4 | P1 | WAITING_USER_APPROVAL | 接受或拒绝 |
| V4-E5 | 多用户/DPI 环境 | §4.4 | 计划就绪 | `G0V2-15_...PLAN.md` | 环境 | 外部 | 用户 | Q5 | P1 | WAITING_USER_APPROVAL | 指派测试机 |
| V4-E6 | 素材来源 | G0V2-18 | 13 PNG 哈希登记，STATUS UNCONFIRMED | `ASSET_PROVENANCE.md` | 确认 | 来源知识 | 用户 | Q7 | P2 | WAITING_USER_APPROVAL | STATUS: CONFIRMED |
| V4-E7 | Mimosa/G0-1 历史处置 | G0V2-20 | 逐项定性；G0-1 BLOCKED | `G0V2-20_...REVIEW.md` | 取代决策 | 用户/供应商 | 用户 | Q8 | P2 | WAITING_USER_APPROVAL | 正式记录 |
| V4-E8 | 决策数据集固定参数 | V4 §7 | 7 天/1/1/0.95 + 数据不足标注 | `V4_DATASET_25_ACCEPTANCE_MATRIX.md` §4 | 政策配置 | 无正式配置/政策 | 用户 | Q9 | P1 | WAITING_USER_APPROVAL | 确认参数或提供配置 |
| V4-E9 | 正式发行批准 | 发行边界 | ZIP 候选验收通过 | `V4_PORTABLE_RELEASE_ACCEPTANCE.md` | 发行批准 | 用户 | 用户 | Q10 | P0 | WAITING_USER_APPROVAL | 书面批准 |
| V4-F1 | MSI 生命周期 | 发行范围 | 用户定非必选 | 决策记录 | 无 | — | — | OUT_OF_SCOPE | P3 | OUT_OF_SCOPE | 不纳入 |
| V4-F2 | 真实 MDB 迁移 | 发行范围 | 用户定非必选；代码/测试保留 | `R12_MDB_*` | 无 | — | — | OUT_OF_SCOPE | P3 | OUT_OF_SCOPE | 保留 |
| V4-F3 | 候选来源一致性/可重现 | V4 §11 | 终局 HEAD `024cce3` 重建；ZIP 三次（含重新 jpackage）同 SHA-256 | `V4_PORTABLE_RELEASE_ACCEPTANCE.md`；`evidence/v4-release/` | 无 | — | — | 已完成 | P1 | DONE | 载荷源码提交 024cce3（后续仅文档/证据）；ZIP `21386f6b…` 三次同哈希；jar 92e3a831 |

## 3. 结论

- 所有授权范围内的工程/隔离验收任务已完成：报表正确性、25 数据集隔离适配、现代 dev UI、
  统一隔离入口、Temurin 运行时与 ZIP 候选、许可证声明；
- 剩余全部是外部环境（C）、外部服务（D）或用户决定（E）；
- 未将任何工程缺陷伪装成审批项，也未将审批项写成已完成；
- 保持 `B1=PENDING_USER_DECISION` / `FORMAL_ACCESS=DISABLED` / `GATE0=NOT_APPROVED` /
  `FINAL_RELEASE=PENDING_USER_APPROVAL`。
