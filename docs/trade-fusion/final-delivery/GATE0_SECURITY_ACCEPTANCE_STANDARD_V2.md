# Gate 0 安全验收标准 V2（独立安全体系）

日期：2026-11-13  
状态：**提案/已获方向性批准；G0-1 仍 BLOCKED；正式数据准入未批准。**  
依据：V7.1 审批 1–5；新体系不直接改写旧 G0-1 为 PASS。

## 1. 目标

用独立、可复现、可长期维护的 Billing 安全门禁取代“无限期等待 Mimosa 修复”的
单点依赖；同时保留 Mimosa 历史证据与现有 Hook，直到新标准被再次批准实施。

## 2. 控制状态定义

| 状态 | 含义 |
|---|---|
| `VERIFIED` | 本轮真实执行通过，有命令/日志/SHA 证据 |
| `IMPLEMENTED_NOT_VERIFIED` | 代码/脚本存在，但未完成端到端验证 |
| `NOT_IMPLEMENTED` | 尚未实现 |
| `EXTEND_REQUIRED` | 已有基础，但规则/测试必须扩展 |
| `PRE_RELEASE_REQUIRED` | 可隔离继续，但正式发行前必须完成 |
| `ACCEPTED_ISOLATED_RESIDUAL` | 仅在合成/隔离开发接受的残余风险 |

## 3. Gate 0 V2 控制清单

| 编号 | 控制 | 当前状态 | 证据/缺口 | 正式准入要求 |
|---|---|---|---|---|
| G0V2-01 | SQL 注入静态门禁 | **VERIFIED** | R7SqlCheck + 本地 Semgrep；直接/局部/跨文件/字段正反例 | 保持；扩大规则集 |
| G0V2-02 | 命令执行/弱加密静态门禁 | **VERIFIED** | Semgrep 3/0 正反例；gate 拒绝命令拼接/MD5 | 保持；补反序列化/SSRF 等 |
| G0V2-03 | 身份伪造/默认拒绝 | **VERIFIED** | `ContractPermissionTest`、`VoucherSecurityTest` | 保持 |
| G0V2-04 | 越权/模块/仓库边界 | **VERIFIED** | 现代 22 项；正式 119 项含仓库/模块 | 保持 |
| G0V2-05 | 跨成员/家庭共享隔离 | **VERIFIED** | `FamilySecurityTest`、`CategoryAuthorizationTest`、`ImportAuthorizationTest` | 保持；补真实 UI 多用户 |
| G0V2-06 | 同会话撤权/角色变更 | **VERIFIED** | `RoleChangeSessionSecurityTest` 等 | 保持 |
| G0V2-07 | 敏感信息/成本/导出权限 | **VERIFIED** | `VoucherSecurityTest`、`ExportActorBindingTest`、`ReportAuthorizationTest`、`PrivilegedGuardNegativeTest` | 保持；补 UI 导出实测 |
| G0V2-08 | 文件路径/符号链接 | **VERIFIED** | `PathBoundarySecurityTest` + gate symlink/path | 保持；补更多 Windows 路径 |
| G0V2-09 | 备份恢复权限/所有权 | **VERIFIED** | `BackupRestoreTest`、`BackupSettingAuditTest`、`RestoreOwnershipIsolationTest` | 保持 |
| G0V2-10 | Git 提交门禁 | **VERIFIED** | 临时仓库全通过；真实 hook 已替换（`9c0e1771...`），首次提交 `7070d16` BSG_OK；旧 hook `373de4fe...` 双备份 | 保持；回滚可用 |
| G0V2-11 | 工具失败关闭/不完整输出 | **VERIFIED** | 工具缺失、SQL 覆盖不完整、Hook 损坏均拒绝提交 | 保持 |
| G0V2-12 | 依赖清单/策略 | **VERIFIED（清单）** | 32 包/30 未知/2 策略；`SECURITY_ACCEPTANCE_VERIFIED` | 不构成 CVE 覆盖 |
| G0V2-13 | 依赖 CVE（OSV） | **IMPLEMENTED_VERIFIED_LOCAL** | OSV 28 个唯一包：0 known/0 unknown；未接入周期性 CI；OWASP 未运行 | 保持 OSV + 加 OWASP CI 交叉验证 |
| G0V2-14 | Java 全量污点/跨语言 | **EXTEND_REQUIRED** | 本地规则+保守 SQL 检查；无完整指针/反射/JavaFX 事件链 | 补规则/第二意见 |
| G0V2-15 | 真实 UI/多用户/DPI | **NOT_IMPLEMENTED** | 仅服务/合成/临时仓库；无第二 Windows 用户/真实显示 | **PRE_RELEASE_REQUIRED** |
| G0V2-16 | 正式数据链路权限 | **NOT_IMPLEMENTED（按设计）** | Gate 0 未通过，禁止接真实账本/敏感 Service | 准入后单独验收 |
| G0V2-17 | 审计封印/不可覆盖历史 | **EXTEND_REQUIRED** | 新证据为文件+SHA；无 Mimosa sealed ledger 等价物 | 需归档/权限/提交历史补强 |
| G0V2-18 | 依赖许可证/供应链 | **EXTEND_REQUIRED** | 已有依赖评审；未自动 license/CVE 供应链扫描 | 发行前补齐 |
| G0V2-19 | 提交门禁非 Java 范围 | **EXTEND_REQUIRED** | 新 gate 只扫 staged Java；路径/符号链接仍检查 | 补 YAML/JSON/PS/SQL/配置规则 |
| G0V2-20 | 旧 Mimosa open findings | **未关闭** | 3 open/30 blocked；未由新方案自动验证 | 人工裁定或保留 residual |

## 4. 正式准入条件（全部满足才可取代 Mimosa / 接正式数据）

1. G0V2-01～12、G0V2-11 保持 VERIFIED；新增规则/测试通过。
2. G0V2-13 依赖 CVE 流程在联网 CI 可复现（OSV 本地已实测；OWASP 交叉验证待接），结果有“已发现/无已知/无法确认”状态。
3. G0V2-14/17/19 扩展到明确范围并有证据；残余风险书面接受。
4. G0V2-15 在独立 Windows 用户/真实 DPI 环境完成。
5. 用户已批准并实施 `.git/hooks/pre-commit` 替换；旧 Hook 双备份/回滚已验证。
6. 正式数据接入仍按 D-05/D-07 单独批准；Gate 0 V2 通过不等于数据接入自动批准。
7. G0V2-16 正式 Service/Repository 接线另有只读/回滚/权限验收。

## 5. 已记录的低风险残余（仅隔离开发）

| 残余 | 理由/限制 |
|---|---|
| 30/32 依赖未知 | 未做 CVE 库查询；不等于 30 个漏洞，但状态未知 |
| 本地 Semgrep 规则有限 | 只覆盖明确模式；不是完整规则集 |
| 无完整 Java 污点/反射分析 | R7SqlCheck 保守；动态/回调可能遗漏 |
| 无 sealed ledger | 证据为普通文件+SHA，需归档/权限补强 |
| 非 Java 提交范围 | gate 只扫 staged Java |
| Hook 替换未实施 | 真实 hook 仍 Mimosa；新 hook 只在临时仓库验证 |

## 6. 如何正式取代 Mimosa

1. 本 V2 标准获用户批准（方向已批准，细则待确认）。
2. 完成 G0V2-13/14/17/19 扩展和残留接受。
3. 实际 Hook 替换已完成（V7.2）：执行 `Install-BillingSecurityHook.ps1`，
   旧 hook 双备份，记录 SHA-256。
4. 首次真实提交运行新 gate；失败则用
   `Uninstall-BillingSecurityHook.ps1` 恢复旧 hook。
5. 保留 Mimosa 历史证据、旧 hook 备份与 G0-1 BLOCKED 记录；
   **不把旧 G0-1 改写为 PASS**，而是记录“旧门禁被新标准取代”的决策。
6. 正式发行前重跑 V2 全套 + 依赖 CVE + 多用户/DPI + 正式数据准入。

## 7. 当前结论

- G0-2 **PASS**（独立项）。
- G0-1 **BLOCKED**；新体系为替代候选，方向已批准，正式替换未批准。
- Gate 0 **BLOCKED**；产品 **INCOMPLETE**。
- 隔离开发可继续（合成数据、无真实账本/敏感 Service/正式迁移）。
