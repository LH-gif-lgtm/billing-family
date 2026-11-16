# CVE 持续治理机制与首跑报告（G0V2-13）

- 日期：2026-11-15（V3.4.1 更新）
- 机制：`tools/security/CveGovernanceScan.ps1`（失败关闭包装器）+ `CveExceptionGate.mjs`（例外门禁）
- 计划任务：Windows 计划任务 `BillingCveWeeklyScan`（每周一 09:00，用户级，无需管理员）
- 本轮运行：2026-11-15 15:51（手动全量，联网）；2026-11-15 23:01（HEAD `a929d60` 全量复跑）；
  SkipNetwork 语义验证；例外门禁 10 项 control tests + 包装器 clean/vuln/approved 三路径（合成 fixture）

## 1. 扫描链路

1. `mvn -o -B dependency:tree -DoutputFile=build/cve-governance-tree.txt`
   —— 完整解析依赖树（直接+传递），`-o` 离线解析。
2. 树装饰归一化（`+-`/`|` → 前导空格），产出 `build/cve-governance-normalized.txt`
   （27 行包坐标，全部匹配 `^\s+g:a:jar[:c]:v:s` 形态）。
3. `DependencyInventory.mjs` 策略清单检查（exit≠0 即失败关闭）。
4. `OsvDependencyCheck.mjs` 批量查询 OSV（固定公共 IP、拒绝私网、不跟随重定向、
   仅上传 Maven 坐标）——25/25 包查询。

## 2. 结果与证据

- 本轮结果：`NO_KNOWN_VULNERABILITIES`（25 包 0 known / 0 unknown）
- 证据目录：`docs/trade-fusion/final-delivery/evidence/cve-governance/<timestamp>/`
  （REPORT.txt + osv.json + inventory.json + mvn-tree.log）
- sourceCommit：`cfd8ed8…`；node v24.22.1；OSV endpoint `api.osv.dev`

## 3. 退出码语义（失败关闭）

| 结果 | 退出码 | 语义 |
|---|---|---|
| `SCAN_COMPLETED_NO_KNOWN_VULNERABILITIES` | 0 | 完整扫描且 0 已知漏洞（唯一可视为"通过"的结果） |
| `VULNERABILITIES_FOUND`（无有效例外） | 2 | 发现漏洞——阻断；例外须走 §4 注册表 |
| `VULNERABILITIES_FOUND`（全部有效例外） | 0 | 仅当每条漏洞都命中 APPROVED + 未过期 + 精确 package/version 条目；证据留存 |
| `SCAN_SKIPPED_NO_CVE_VERDICT` | 1 | 跳网运行：**无漏洞判定**；治理层只认上行结果 |
| `COVERAGE_FAILURE` / 输出损坏 / 工具缺失 / 例外注册表非法 | 1 | 失败关闭——不得当作 0 漏洞 |

- 首版缺陷（V3.3 自检发现并修复）：SkipNetwork 分支曾误报
  `SCAN_COMPLETED_NO_KNOWN_VULNERABILITIES`——已改为显式
  `SCAN_SKIPPED_NO_CVE_VERDICT`（exit 1），杜绝"跳过=通过"。
- V3.4.1 修复：OSV 判定为 `VULNERABILITIES_FOUND` 时原先直接 exit 2（无例外评估）；
  现改为调用 `CveExceptionGate.mjs`，只有满足 §4 的登记条目才放行。
- V4.0 修复（2026-11-16）：首次 09:00 触发被 Task Scheduler 以 `0x800710E0` 拒绝——
  XML 显示 `DisallowStartIfOnBatteries=true` / `StopIfGoingOnBatteries=true`；已改为 false，
  并启用 `StartWhenAvailable=true`（错过的计划在可用时补跑）。随后以一次性触发器 19:49:16
  真实触发成功（result=0）并恢复为仅周触发器。证据：`evidence/g0v2-13/cve-task-settings-20261116.txt`。

## 4. 等级处理政策与例外机制（V3.4.1 已实现）

- **实际行为（严于等级分类）**：任何 `VULNERABILITIES_FOUND` 均阻断（含 Medium/Low）；
  OSV 返回的 severity 写入证据，供人工评估，但**不据此自动降级放行**。
- **例外注册表**（`tools/security/cve-exceptions.json`，schema `billing-cve-exceptions/v1`）：
  - 条目必须精确匹配 `package + version`，且 id 或 alias 命中漏洞编号；
  - `approval` 必须为 `APPROVED` 并含 `approvedBy/approvedAt/rationale`；`PENDING_USER_DECISION` 一律阻断；
  - `expiresAt` 过期阻断；与当前漏洞不匹配的条目在存在漏洞时报告 `stale`（阻断），防止僵尸例外；
  - 注册表 schema/字段非法 → 门禁 fail-closed（exit 1）；
  - 无漏洞时注册表仅做 schema 校验并在报告中列出 idle 条目（不阻断，避免修复后清洁扫描被旧条目卡死）。
- **例外审批**：必须用户批准；本机制不自批。当前注册表为空（无例外）。
- 例外材料要求：漏洞编号 + 受影响依赖/版本 + 风险说明 + 可利用条件 + 补偿措施 +
  批准人/日期 + 到期时间 + 复审条件，写入注册表条目。
- **control tests**：`Test-CveExceptionGate.mjs` 10/10（无漏洞/无例外/批准/待批/过期/
  alias/版本不匹配/stale/注册表损坏/idle）；包装器三路径实测（clean=0、vuln=2、approved=0）。

## 5. 验证状态（诚实分层）

| 项 | 状态 |
|---|---|
| 全量扫描执行（联网，25/25 包） | VERIFIED（V3.4.1 在 HEAD `a929d60` 再次真实运行：25 queried / 0 known / 0 unknown） |
| 失败关闭语义（跳网/损坏/不可用） | VERIFIED（代码路径 + SkipNetwork 实测 exit 1） |
| 计划任务注册 | VERIFIED（schtasks /query：下次运行 2026-11-16 09:00） |
| 例外机制 | VERIFIED（10 项 control tests + 包装器 clean/vuln/approved 三路径） |
| **计划任务真实触发** | **SCHEDULED_TRIGGER_OBSERVED**——2026-11-16 19:49:16 由 Task Scheduler 按一次性验证触发器真实执行：`LastTaskResult=0`，证据 `evidence/cve-governance/20261116-194916/`（25/25 包 0 known，sourceCommit `22f45d5`）；一次性触发器验证后已移除，周任务保留（下次 2026-11-23 09:00） |
| **周节奏持续性** | 等待 2026-11-23 09:00 的下一自然周触发（不以一次性触发器替代周节奏结论） |

## 6. 残余

- OSV 未命中≠无漏洞（数据库滞后/非 Maven 生态）。
- 可利用性评估需人工（usageAssessment=NOT_DETERMINED）。
- CI 平台缺失：本机制为本地计划任务形态；接入远程 CI 后迁移为 workflow。
