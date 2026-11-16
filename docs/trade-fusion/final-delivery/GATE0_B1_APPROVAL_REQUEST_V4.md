# Gate 0 / B1 正式准入审批请求 V4（最终版，2026-11-16）

- 版本：V4 不覆盖 v1/v2/v3；v3 保留为 V3.4.1 历史。V4 是 V4.0 产品集成后的最终申请。
- 状态：`B1=PENDING_USER_DECISION`；`FORMAL_ACCESS=DISABLED`；`GATE0=NOT_APPROVED`；
  `FINAL_RELEASE=PENDING_USER_APPROVAL`
- 用户既有决定（2026-11-15）：暂不决定，先审查；V4 指令授权隔离开发/测试与 Temurin 切换，
  **不等于**正式数据或正式发行批准。

## 1. V4 完成后的关键事实

| 项 | 状态 | 证据 |
|---|---|---|
| 报表正确性（200 条/聚合语义） | DONE | `V4_REPORT_CORRECTNESS_ACCEPTANCE.md`；29 测试；p5 170/0/0/0 |
| 25 数据集隔离适配 | 25/25 ADAPTER（19 完全正式、6 保守参数+不足标注） | `V4_DATASET_25_ACCEPTANCE_MATRIX.md`；适配器 10/10 |
| 现代数据集 GUI | dev-only 真实 Stage 逐集 25 | `DatasetBrowserStageTest` 1/1 |
| 统一隔离入口 | 商贸 FXML + 财务分析 + 25 数据集同 Stage；正式写入→刷新 | `V4_UNIFIED_GUI_E2E_REPORT.md`；1/1 |
| 运行时许可 | Temurin 21.0.13+9（GPLv2+CE），SHA-256 校验 | `V4_PORTABLE_RELEASE_ACCEPTANCE.md` |
| ZIP 候选 | 201 项；双构建同 SHA-256；双部署验收 PASS | `evidence/v4-release/` |
| G0V2-13 计划触发 | 2026-11-16 19:49 result=0；周任务下次 11-23 | `evidence/cve-governance/20261116-194916/` |
| 标准 20 控制 | VERIFIED 16 / PARTIAL 1（18 素材）/ BLOCKED 2（15、20）/ N/A 1 | 合规矩阵 |
| 正式应用桥接引用 | 0 | `grep src/main/java` |
| 真实账本/MDB | 未访问 | 隔离目录 + `realLedgerMetadataUnchanged=True` |

## 2. 标准 §4 对齐

| 条件 | 状态 |
|---|---|
| 1. G0V2-01~12 VERIFIED | ✅ |
| 2. G0V2-13 联网 CI+OWASP | 部分（本地计划触发 VERIFIED；远程 CI/OWASP 缺）→ Q3 |
| 3. G0V2-14/17/19 + 书面残余 | 技术面完成；残余接受 + R7-EXC → Q4 |
| 4. G0V2-15 独立用户/实机 DPI | 外部阻塞 → Q5 |
| 5. Hook 替换批准实施 | ✅ `3d0098ac…` |
| 6. 正式数据接入单独批准 | 未批（DISABLED） |
| 7. G0V2-16 接线另有验收 | 未启动 |

## 3. 授权范围建议（最小化）

**B1 批准仅表示：认可隔离工程与证据达到可决策状态；B 隔离适配（dev）已完成并可作为记录；
正式数据接入（C）与正式发行仍须单独批准。**

不包含：真实账本、真实 MDB、正式 Service 接线到生产 UI、25 数据集正式启用、
正式财务写入、Schema V17 修改、正式发行。

## 4. 需要用户决定

见 `V4_FINAL_USER_DECISIONS.md` 的 **Q1–Q10**（Q6 已由 V4 指令授权完成）：
Q1 §4 定性；Q2 B1/B 记录与 C 禁用；Q3 CVE 窗口；Q4 14 残余+R7-EXC；Q5 多用户环境；
Q7 素材；Q8 Mimosa/G0-1；Q9 决策数据集保守参数政策；Q10 正式发行/正式数据。
回复「选择 + 日期」；主控登记 D-15。

## 5. 未访问真实账本的证明

- 正式应用对 `ReportGateway/FormalReadPorts/IntegrationBridge` 引用 **0**；
- 所有新适配器/浏览器/统一入口在 `p5-modern/billing-formal-isolated`（dev-only），
  使用显式 `build/**` 隔离目录；未调用默认 `%LOCALAPPDATA%\Billing`；
- 便携验收断言 `realLedgerMetadataUnchanged=True`；测试数据全部合成；
- 未执行正式财务写入、未修改 Schema V17 或已批财务政策。

## 6. 终局信息

- 最新 ZIP：`21386f6b0c57ac508caf7ea61e9e06afca78924d2a42ee45166af3c0fe3d1ea6`
  （Temurin 重建；终局 HEAD 重建后以 `evidence/v4-release/PORTABLE_STATUS.txt` 为准）；
- 证据链：以 `GATE0_V2_STANDARD_COMPLIANCE_MATRIX.md` / `MASTER_RESUME_GUIDE.md` 终封数字为准。
