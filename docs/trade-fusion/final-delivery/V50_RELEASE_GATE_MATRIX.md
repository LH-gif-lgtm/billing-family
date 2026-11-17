# V5.0 最终发行门禁矩阵

- 日期：2026-11-17
- 候选：`BillingRC-2.1.0-portable.zip`
- sourceCommit：`51af6580a05666cca8cca2c146a513799350cfe8`（正式源码等价 `1f3ffa8`）
- ZIP SHA-256：`e32d7e8795160f151ee358097fb48fb447edfebbec608fe7d0a82de477383c0e`
- 总状态：**RELEASE_CANDIDATE_PARTIAL**（工程候选已构建并验证；发行仍需用户批准 B1/C/D/E）
- 规则：不以总体 PASS 掩盖阻塞项；每项独立记录“是否阻塞发行 / 是否需要用户批准”。

| Gate | 要求 | 模块 | 原始标准 | 验收方法 | 真实证据 | 版本 | 结果 | 阻塞发行 | 需用户批准 | 剩余风险 |
|---|---|---|---|---|---|---|---|---|---|---|
| RG-01 | 业务核心完整 | 正式商贸/家庭财务 | 采购/销售/库存/资金/往来/凭证/退货/冲销 | 隔离全链路 + 历史正式回归 | `FormalFullChainAcceptanceTest` 3/0/0/0；正式 1297+ 沿用 | V4.9 | **PASS（隔离）** | 否 | 否 | 正式账本未验证 |
| RG-02 | 现代工作台完整 | UnifiedProductShell（dev） | 7 页单壳导航/身份/刷新 | 真实 Stage 4 项 | `UnifiedProductShellStageTest` 4/0/0/0 | V4.9 | **PASS（隔离候选）** | 是（未入正式载荷） | C 审批 | 正式载荷无此入口 |
| RG-03 | 25 数据集完整 | 隔离适配器 | 25 集可读/筛选/排序/分页/导出 | 25 集定义 + 6 空集升级 + 边界 | 适配器 14、质量 7、边界 1 | V4.9 | **PASS（隔离）** | 是（未入正式载荷） | C 审批 | 正式载荷未接入 |
| RG-04 | 专业报表正确 | ReportWorkspace/正式报表 | 显式聚合、多字段排序、200/1000+ | 200/201/500/1005 + 独立排序 | `ReportBoundaryAcceptanceTest`、V4.6 29 项 | V4.9 | **PASS** | 否 | 否 | 实机打印未验 |
| RG-05 | 智能库存安全 | 引擎+决策中心 | 参数临时、数据不足不伪造、不自动下单 | A–H + 计算不自动下单 | `FormalDecisionCenterTest` 11、引擎 48 | V4.9 | **PASS（隔离）** | 是（正式载荷/参数） | C+Q9 | 参数未正式化 |
| RG-06 | 统一权限正确 | 认证/会话/授权 | 无会话/模块/成本/导出/仓库/聚合前过滤 | 权限矩阵 3 项 | `PermissionMatrixAcceptanceTest` 3/0/0/0 | V4.9 | **PASS**（含修复 D49-01） | 否 | 否 | 正式载荷适配未接 |
| RG-07 | 财务与库存一致 | 正式服务/成本/凭证 | 借贷平衡、数量=流水、成本池、明细=汇总 | 独立金向量 | `FormalFullChainAcceptanceTest` 3/0/0/0 | V4.9 | **PASS（隔离）** | 否 | 否 | 真实账本未验 |
| RG-08 | SQLite 持久化 | Database/WAL | 关闭重启一致 | 重启测试 + 损坏拒绝 | 全链路重启、故障注入 4 项 | V4.9 | **PASS** | 否 | 否 | 强杀/WAL 崩溃 PARTIAL |
| RG-09 | 备份恢复 | Backup/Restore | 备份一致、损坏拒绝、恢复原子 | 真实备份/损坏/错误确认/恢复 | `FaultInjectionRecoveryTest` 4/0/0/0；便携恢复 145 | V4.9 | **PASS** | 否 | 否 | 恢复中强杀未验 |
| RG-10 | Windows 用户隔离 | AppPaths/ACL | 双部署隔离、中文/空格、程序目录不写库 | 双部署+Unicode | `PORTABLE_DEPLOYMENT_VERIFIED`、`PORTABLE_UNICODE_PATH_VERIFIED` | V5.0 | **PASS（单用户实测）** | 是（真实双用户未测） | 环境 | MULTI_USER_REAL_OS=BLOCKED |
| RG-11 | 升级与回滚 | Migrator/Backup | 原位升级不破坏、失败可回滚 | 同版本替换 + 历史迁移/失败回滚 | `V50_UPGRADE_ROLLBACK_ACCEPTANCE.md` | V5.0 | **PARTIAL**（同版本替换 PASS；跨版本未构造旧候选） | 告知即可 | 否 | Schema 降级不支持 |
| RG-12 | 许可证及素材 | 依赖/运行时/素材 | 32 JAR + Temurin + NOTICE；素材来源 | LicenseAudit | `LICENSE_AUDIT_RESULT=REVIEW_REQUIRED`；32/32 OK、运行时 Temurin OK、13 PNG REVIEW | V5.0 | **PARTIAL** | 是（素材来源未确认） | Q7 确认 | `ASSET_PROVENANCE=REVIEW_REQUIRED` |
| RG-13 | 安全门禁 | R7/Semgrep/CVE/证据 | BSG 有效、例外受控、CVE 扫描、封印 | 控制套件 + OSV + 提交门禁 | `BSG_CONTROLS_VERIFIED`；`G0V2-14_TAINT=PASS`；OSV 0 vuln；R7-EXC-001 PENDING | V5.0 | **PASS（控制）**；G0-1 仍 BLOCKED | 是（G0-1） | 是（R7 例外） | G0-1 供应商阻断保持 |
| RG-14 | ZIP 可重现构建 | Build-RcCandidate/Portable | 两次独立构建哈希一致 | 两次 jpackage+ZIP + cmp | ZIP `e32d7e87…` 两次逐字节一致；JAR `92e3a831…` | V5.1 | **PASS** | 否 | 否 | 旧候选已归档 |
| RG-15 | 真实 GUI E2E | 正式工作台 + 候选 Stage | 导航/业务/重启/异常 | 正式 21 项真实窗口 + 候选 8 项 Stage | `TradeGuiE2ETest` **21/0/0/0**（574s）；`V49_GUI_E2E_REPORT.md` | V5.0 | **PASS** | 否 | 受保护文件是否提交由用户决定 | 受保护文件本地修改未提交 |
| RG-16 | 最终发行审批 | 全部 | 用户明确批准 | 审批材料 | `V50_FINAL_RELEASE_APPROVAL_REQUEST.md` | V5.0 | **WAITING_USER_APPROVAL** | 是 | 是（A–E 分项） | 未批准前禁止正式发行/真实数据 |

## 阻塞项汇总（不得以 PASS 掩盖）

1. **C 审批缺失**：25 数据集/智能库存/统一壳未进入正式应用载荷；RG-02/03/05 只在隔离候选内 PASS。
2. **Q7 素材来源**：13 张 PNG `UNCONFIRMED_PENDING_OWNER`；RG-12 PARTIAL。
3. **G0-1**：Mimosa `scanner_enobufs` 历史阻断未解除；RG-13 仅本地补偿控制通过。
4. **R7-EXC-001**：`PENDING_USER_DECISION`，未批准不得启用。
5. **真实双 Windows 用户/多 DPI/实机打印/长时运行**：BLOCKED/NOT_VERIFIED。
6. **D 授权缺失**：正式家庭账本访问仍 `DISABLED`；RG-01/07 的“真实数据已验证”并未发生。
7. **E 批准缺失**：`FINAL_RELEASE=PENDING_USER_APPROVAL`。

## 状态定义

- 工程状态：`ENGINEERING_COMPLETE`（仅当前授权范围内）。
- 候选状态：`RELEASE_CANDIDATE_PARTIAL`（ZIP 已构建且声明范围内验证；上述阻塞未解除）。
- 授权状态：`FORMAL_USER_DATA_ACCESS=DISABLED`。
- 发行状态：`FINAL_RELEASE=PENDING_USER_APPROVAL`。
