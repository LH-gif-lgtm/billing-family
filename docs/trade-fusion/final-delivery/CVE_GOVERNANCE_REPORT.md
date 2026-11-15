# CVE 持续治理机制与首跑报告（G0V2-13）

- 日期：2026-11-15
- 机制：`tools/security/CveGovernanceScan.ps1`（失败关闭包装器）
- 计划任务：Windows 计划任务 `BillingCveWeeklyScan`（每周一 09:00，用户级，无需管理员）
- 本轮运行：2026-11-15 15:51（手动全量，联网），2026-11-15（SkipNetwork 验证跳过语义）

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
| `VULNERABILITIES_FOUND` | 2 | 发现漏洞——阻断；例外须走 §4 流程 |
| `SCAN_SKIPPED_NO_CVE_VERDICT` | 0（显式标记） | 跳网运行：**无漏洞判定**；治理层只认上行结果 |
| `COVERAGE_FAILURE` / 输出损坏 / 工具缺失 | 1 | 失败关闭——不得当作 0 漏洞 |

- 首版缺陷（本轮自检发现并修复）：SkipNetwork 分支曾误报
  `SCAN_COMPLETED_NO_KNOWN_VULNERABILITIES`——已改为显式
  `SCAN_SKIPPED_NO_CVE_VERDICT`（exit 1），杜绝"跳过=通过"。

## 4. 等级处理政策

- **Critical/High**：`VULNERABILITIES_FOUND` → exit 2 阻断；修复前不得发行。
  例外流程：漏洞编号 + 受影响依赖 + 风险说明 + 实际可利用条件 + 补偿措施 +
  责任人 + 批准记录 + 到期时间 + 复审条件，全部写入
  `evidence/cve-governance/EXCEPTIONS.md` 后方可放行——例外须用户批准，
  本机制不自批。
- **Medium/Low**：登记于周报，下一次扫描前评估升级/修复。
- **无 CVSS 数据 / 有争议公告 / 无修复版本 / 已撤回公告**：进入 unknown/复查
  列表，人工裁定；不得因字段缺失而忽略。

## 5. 验证状态（诚实分层）

| 项 | 状态 |
|---|---|
| 全量扫描执行（联网，25/25 包） | VERIFIED（本轮真实运行） |
| 失败关闭语义（跳网/损坏/不可用） | VERIFIED（代码路径 + SkipNetwork 实测） |
| 计划任务注册 | VERIFIED（schtasks /query：下次运行 2026-11-16 09:00） |
| **真实周期触发** | **CONFIGURED_NOT_YET_OBSERVED**——需等待至少一个计划触发周期后复核证据目录新增；在此之前不得宣称"周期执行已验证" |

## 6. 残余

- OSV 未命中≠无漏洞（数据库滞后/非 Maven 生态）。
- 可利用性评估需人工（usageAssessment=NOT_DETERMINED）。
- CI 平台缺失：本机制为本地计划任务形态；接入远程 CI 后迁移为 workflow。
