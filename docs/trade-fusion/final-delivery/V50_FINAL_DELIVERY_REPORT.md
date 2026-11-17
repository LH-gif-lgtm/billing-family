# V5.0 最终交付报告

- 日期：2026-11-17
- 分支：`feature/trade-fusion-p4-r1-closure`
- 基线 HEAD：`1f3ffa89d549b04f3f8cb9347d4e93ed2206f220`；交付提交：`d6075cc`（V4.9）、`2ba5441`（V5.0 文档）、`2f7b811`（证据封印）
- V5.1 候选重建：`51af658`（修正包内用户指南）→ 新 ZIP（见 §2）；正式源码等价点仍为 `1f3ffa8`
- 证据链：`EVIDENCE_LEDGER_VERIFIED entries=6819 head=6bc3bf2c9a3f96019be1b0b979a7b03001e541b13c83b02f5e6a1871c340d222`
- 结论：**ENGINEERING_COMPLETE（当前授权范围）/ RELEASE_CANDIDATE_PARTIAL**
- 禁止误读：本报告不等于 `FINAL_RELEASE_APPROVED`，也不等于 `FORMAL_USER_DATA_ACCESS` 已开放。

## 1. 本轮完成（V4.9 + V5.0）

### V4.9 全系统验收

| 领域 | 结果 |
|---|---|
| 全业务链（期初→采购→应付→付款→核销→凭证→报表；销售→应收→收款→成本→毛利；退货/冲销/重启） | 3/0/0/0，独立金向量精确 |
| 并发/重复提交（不超卖、不重复应收应付库存凭证、核销不超额） | 3/0/0/0 |
| 权限/会话/聚合前过滤 | 3/0/0/0；修复 D49-01 越权 |
| 报表 200/201/500/1005 边界 | 1/0/0/0 |
| 智能库存 A–H + 不自动下单 | 11/0/0/0 |
| 故障注入/恢复 | 4/0/0/0 |
| 真实 GUI 全流程 | 4/0/0/0；修复 D49-02 退出竞态 |
| 性能/短时稳定性 | 查询 18ms、导出 8ms、决策 62ms、备份 59ms；100 轮 0MB/线程 5→5 |
| 全 reactor | **339 / 0 / 0 / 0** |
| 正式模块全量 | **1329 / 0 / 0 / 23 skip**（skip 分类见测试台账；无隐藏失败） |
| 正式真实窗口 GUI 全套 | **TradeGuiE2ETest 21 / 0 / 0 / 0**（574.4s，含原生保存对话框） |

### V5.0 便携交付

| 项目 | 结果 |
|---|---|
| 候选构建 | `BillingRC-2.1.0-portable.zip`（201 项，75 607 560 字节） |
| 两次独立构建 | ZIP `e32d7e87…` 逐字节一致；JAR `92e3a831…` |
| 来源核对 | `RC_PROVENANCE_VERIFIED`（233 哈希，0 失败） |
| 双部署/备份恢复/损坏拒绝/坏配置 | `PORTABLE_DEPLOYMENT_VERIFIED` |
| 中文/空格路径 | `PORTABLE_UNICODE_PATH_VERIFIED` |
| 许可证 | 32/32 依赖 OK；Temurin 21.0.13+9 OK；13 PNG `REVIEW_REQUIRED` |
| 安全门禁 | BSG 控制 PASS、G0V2-14 PASS、OSV 0 漏洞、CVE 例外门禁 PASS；R7-EXC-001 未批 |
| 文档 | V49 8 份 + V50 8 份（见下） |

## 2. 关键产物

- ZIP：`build/r12-portable/BillingRC-2.1.0-portable.zip`
- 可重现备份：`build/v49-repro-1/`、`build/r12-portable-2/`
- 候选运行目录：`build/r12-rc/`（MANIFEST、SHA256SUMS、RC_PROVENANCE）
- 双部署验收：`build/portable-accept/`（A/B/A2、备份、导出、损坏拒绝）
- 测试日志：`build/v49-reactor.log`、`build/v49-formal-isolated.log`、`build/v49-*.log`
- 文档：`docs/trade-fusion/final-delivery/V49_*.md`、`V50_*.md`

## 3. 已交付文档

V4.9：`V49_FULL_SYSTEM_ACCEPTANCE_MATRIX`、`V49_FINANCIAL_INVARIANT_REPORT`、
`V49_CONCURRENCY_ACCEPTANCE`、`V49_SECURITY_AUTHORIZATION_REPORT`、`V49_FAULT_INJECTION_REPORT`、
`V49_GUI_E2E_REPORT`、`V49_PERFORMANCE_STABILITY_REPORT`、`V49_FINAL_DEFECT_REGISTER`。

V5.0：`V50_RELEASE_GATE_MATRIX`、`V50_PORTABLE_BUILD_PROVENANCE`、`V50_UPGRADE_ROLLBACK_ACCEPTANCE`、
`V50_BACKUP_RECOVERY_ACCEPTANCE`、`V50_WINDOWS_DEPLOYMENT_ACCEPTANCE`、`V50_LICENSE_ASSET_AUDIT`、
`V50_USER_GUIDE`、`V50_FINAL_RELEASE_RISK_REGISTER`、`V50_FINAL_RELEASE_APPROVAL_REQUEST`、本报告。

## 4. 独立差距审查（V5.0 §22 十七项）

| # | 检查 | 结论 |
|---|---|---|
| 1 | ZIP 来自最新验证源码 | 是：sourceCommit `51af658`（正式源码等价 `1f3ffa8`），formalSourceDiff=UNCHANGED，JAR/ZIP 两次一致 |
| 2 | 候选含现代工作台 | 正式 ZIP **不含**（需 C 审批）；隔离候选含并通过 Stage |
| 3 | 25 数据集进入用户入口 | 正式 ZIP **不含**；隔离候选含 |
| 4 | 智能库存可操作 | 隔离候选可操作；正式载荷未接 |
| 5 | 正式 Service 接线 | 是（采购/销售/库存/资金/凭证/退货服务） |
| 6 | 账本安全隔离 | 是：显式目录/临时目录；真实账本未触碰 |
| 7 | 备份恢复真实执行 | 是：便携 145 笔；V4.9 损坏/错误确认/恢复/重启 |
| 8 | 数据升级安全 | 同版本替换 PASS；跨版本未构造；降级不支持 |
| 9 | 许可证完整 | 依赖/运行时 OK；素材 REVIEW_REQUIRED |
| 10 | 素材来源清楚 | **否**：13 PNG 待所有者确认 |
| 11 | SyntheticWorld 静默回退 | 未发现；候选/适配器零引用 |
| 12 | 未授权正式数据连接 | 未发现；`FORMAL_USER_DATA_ACCESS=DISABLED` |
| 13 | 旧测试证据误用 | 已分层标注“历史沿用/当前复测” |
| 14 | 测试跳过隐藏 | 0 skipped（p5-modern 339 项）；正式历史 skip 已说明 |
| 15 | 未修复 P0/P1 | 无已知未修复 P0/P1；D49-01 已修 |
| 16 | 用户文档与 GUI 不一致 | 手册按实际页签/按钮编写；智能库存明确标注仅候选 |
| 17 | 历史阻断被错误关闭 | G0-1/R7/多用户/DPI 保持 BLOCKED/NOT_VERIFIED |

## 5. 状态模型

- `ENGINEERING_COMPLETE`：当前授权范围内工程任务完成。
- `RELEASE_CANDIDATE_PARTIAL`：候选已构建并验证，但存在明确阻断（C/D/E、素材、G0-1）。
- `FORMAL_USER_DATA_ACCESS = DISABLED`。
- `PRODUCTION_FINANCIAL_WRITES = PROHIBITED`。
- `FINAL_RELEASE = PENDING_USER_APPROVAL`。
- `B1 = PENDING_USER_DECISION` / `GATE0 = NOT_APPROVED` / Q9 未决。

## 6. 下一步（需用户决定）

1. 审批 `V50_FINAL_RELEASE_APPROVAL_REQUEST.md` 的 A–E 分项；
2. 确认 13 张 PNG 素材来源（Q7）；
3. 决定受保护 `TradeGuiE2ETest` 的处置与是否重跑正式 GUI 全套；
4. 决定是否把 25 数据集/智能库存接入正式载荷（C）；
5. 决定真实账本接入（D）与最终发行（E）。
