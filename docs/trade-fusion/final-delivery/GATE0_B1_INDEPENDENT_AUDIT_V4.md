# Gate 0 / B1 独立复审报告 V4（2026-11-16）

- 性质：对 `GATE0_B1_APPROVAL_REQUEST_V4.md` 与 V4.0 产物的独立只读复审；
  不覆盖 v1–v3；不批准任何事项。
- 复审对象：审计时 HEAD `f40f8c6`（V4 工作提交后）；终局文档提交 `25adf6e`，载荷源码提交 `024cce3`（此后仅文档/证据/构建脚本，`billing.jar` 未变）+ 工作区（仅 3 个受保护文件修改）
- 边界：`B1=PENDING_USER_DECISION` / `FORMAL_ACCESS=DISABLED` / `GATE0=NOT_APPROVED`

## 1. 复核方法与结果

| 复核项 | 实测 | 判定 |
|---|---|---|
| HEAD / 分支 | `f40f8c6` / `feature/trade-fusion-p4-r1-closure` | 一致 |
| 受保护文件 | 仅 `TradeGuiE2ETest.java`、`native-save-picker.ps1`、`R6CallGraph.java` M | 未覆盖/还原 |
| Hook | `3d0098ac…` | 未变 |
| 报表正确性 | `ReportWorkspaceTest` 11 + `ReportWorkspaceScaleTest` 18；p5 170/0/0/0 | PASS |
| 25 数据集 | 适配器测试 10/10；25 集逐一执行、列契约一致 | PASS（隔离） |
| 数据集 GUI | `DatasetBrowserStageTest` 1/1，逐集 25 | PASS（dev） |
| 统一入口 | `UnifiedIsolatedStageTest` 1/1；正式写入→刷新 | PASS（dev） |
| 运行时 | `LicenseAudit` runtime OK，vendor=Eclipse Adoptium 21.0.13；ZIP 201 项 | PASS（Q6 已解决） |
| ZIP 候选 | `699ff510…`；两次构建一致；`PORTABLE_DEPLOYMENT_VERIFIED` | PASS（候选级） |
| CVE 计划触发 | 2026-11-16 19:49:16 result=0；25/25 0 known | PASS（首触发） |
| 正式应用桥接引用 | 0 | 与"未接线"一致 |
| 真实账本 | 隔离目录；`realLedgerMetadataUnchanged=True` | 未访问 |

## 2. 对 V4 主张的核对

| 主张 | 核对 | 结论 |
|---|---|---|
| "25/25 隔离适配" | 适配器 `definitions()` 25 AVAILABLE；逐一 `run` 列契约一致 | 成立（6 集固定保守参数已披露） |
| "现代 UI 逐集 25" | 真实 Stage 循环 25 集渲染 | 成立（dev-only） |
| "统一入口" | 3 Tab + 跨模块写入刷新 | 成立（dev-only） |
| "Temurin 运行时" | `jvm.dll` CompanyName=Eclipse Adoptium；ZIP runtime 21.0.13 | 成立 |
| "候选可重现/双部署" | 两次 SHA 相同；acceptance `PORTABLE_DEPLOYMENT_VERIFIED` | 成立 |
| "未访问真实账本" | 代码引用 0 + 验收元数据未变 + 隔离路径 | 成立（基于现有证据） |

## 3. 本轮新增发现/残余

| 编号 | 等级 | 发现 | 处置 |
|---|---|---|---|
| V4-01 | MEDIUM | 6 个决策数据集使用固定保守参数（7 天/MOQ1/包装1/0.95），非正式政策 | 输出已标注"样本不足"；列为 Q9；禁止生产决策 |
| V4-02 | MEDIUM | 现代 UI/25 数据集未进入正式产品载荷（dev-only） | 受 Gate 0/B1 边界；Q2/Q10；未伪装完成 |
| V4-03 | LOW | 导出仅 party-summary 逐集断言，其余 24 集代码通用待断言 | 记录为残余，逐集补充 |
| V4-04 | LOW | CVE 下一自然周触发（2026-11-23）未观察 | B 类待复核 |
| V4-05 | LOW | 13 PNG 素材来源未确认 | Q7；`ASSET_PROVENANCE.md` |
| V4-06 | INFO | Mimosa ledger 3 open 仍 BLOCKED | Q8；G0-1 历史保留 |

## 4. 复审结论

**READY_WITH_CONDITIONS**

- V4.0 工程与证据自洽：报表修复、25 集隔离适配、现代 dev UI、Temurin 运行时、ZIP 候选
  均可独立复现；正式应用仍零桥接、真实账本零访问；
- 所有剩余条件收敛为 Q1–Q10（Q6 已由 V4 指令授权完成）；
- 本报告不批准任何事项；最终状态保持
  `B1=PENDING_USER_DECISION` / `FORMAL_ACCESS=DISABLED` / `GATE0=NOT_APPROVED` /
  `FINAL_RELEASE=PENDING_USER_APPROVAL`。

## 5. 变更边界

未修改标准原文、历史审计/申请、三份受保护文件、Schema V17、正式发行目录与真实账本；
未手工改写证据账本。
