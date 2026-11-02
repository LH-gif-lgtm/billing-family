# PHASE5 FINAL QUALITY GATE REPORT

> **历史记录：** 本文为 2026-11-02 较早的 B 级门禁；后续 PHASE5-RELEASE-BLOCKER-CLOSURE-01 已关闭单页 PDF、恢复假失败、成员/账户/转账/授权/备份恢复等阻断项。最终结论见 `PHASE5_RELEASE_BLOCKER_CLOSURE_REPORT.md`（A-）。

> 日期：2026-11-02
> 版本：Billing 2.1.0
> 生产代码 HEAD：`19a023ab9c8787c0048eb61a98c607c0e442e7ee`
> 最终候选：`%TEMP%\Billing-2.1.0-Final-Quality-Candidate-19a023a\Billing`
> **最终评级：B — 有条件通过（建议进入正式发行审批前先处理残余）**

## 1. 最终评级

**B：有条件通过。**

依据：

- 核心记账、编辑、作废/撤销、搜索、报表、CSV/XLSX、多页 PDF、权限隔离、备份服务、全量回归、独立克隆、最终候选均有真实证据；
- 本轮发现并修复 5 个真实产品缺陷，均有回归测试；
- 没有发现 P0/P1 数据破坏或权限泄露证据；
- 但 F2.1 单页 PDF 被产品能力阻断、F3 多数故障视觉未注入、F5 SQL/FX 证据缺失、F1 部分 GUI 链未点击，不能评为 A；
- 也没有 C 级阻断（无账本破坏、备份恢复失败、核心金额错误、导出泄露、候选与源码不一致）。

## 2. 六个工作包

| 工作包 | 结果 | 证据 |
| --- | --- | --- |
| F0 基线 | PASS | `PHASE5_FINAL_QUALITY_BASELINE.md` |
| F1 GUI 33 步 | PARTIAL（23 PASS / 9 PARTIAL / 1 NOT TESTED） | `PHASE5_FINAL_GUI_33_STEP_ACCEPTANCE.md` + `f1-*.png` |
| F2 PDF | 多页 PASS；单页 BLOCKED | `PHASE5_PDF_FINAL_ACCEPTANCE.md` + `Billing-F2-Final-multi.pdf` |
| F3 异常视觉 | PARTIAL（访客无权限 PASS；多数故障 NOT TESTED） | `PHASE5_FAILURE_VISUAL_ACCEPTANCE.md` + `f3-*.png` |
| F4 Controller | ACCEPTED RESIDUAL | `PHASE5_REPORT_CONTROLLER_REVIEW.md` |
| F5 性能 | PARTIAL（墙钟/GC PASS；SQL/FX 未测） | `PHASE5_FINAL_PERFORMANCE_ACCEPTANCE.md` |
| F6 回归/候选 | PASS（T12 仍 SKIPPED） | `PHASE5_FINAL_REGRESSION_REPORT.md`、`PHASE5_FINAL_RELEASE_CANDIDATE_REPORT.md` |

## 3. 真实 GUI 33 步

统计：

- **PASS 23**；
- **PARTIAL 9**；
- **NOT TESTED 1**（转账 GUI）。

关键 PASS：

- 管理员登录、首页；
- 新增收入 500、支出 150.50；
- 编辑 99 → 199；
- 详情；
- 作废 → 撤销作废；
- 搜索 1 行；
- 七个报表页签；
- 上一期/回到本期；
- CSV/XLSX；
- 打印预览 6 页；
- 访客无权限页。

关键 PARTIAL：

- 成员/账户创建、成员切换、授权撤销、手动备份/恢复、比较期切换、错误凭据、完整 33 步。

## 4. PDF

- **多页**：6 页 A4，595.32×841.92；每页页眉/页脚/页码；第 2–6 页「（续）」并重复表头；中文/金额可提取；SHA `6f9930b2…`；
- **单页**：**BLOCKED**。空账本仍 5 页；正常账本 6 页；只打印第 1 个节点页脚是 `1/6`。产品没有单页入口/模板；未伪造单页 PASS。

## 5. 异常状态

- 访客数据安全页真实显示「仅家庭管理员可查看备份与恢复信息」，备份表空状态；
- 会话过期尝试未复现 PIN 对话框，不能标 PASS；
- 数据库只读/查询失败/导出失败/备份失败/恢复损坏/访客写拒绝未注入，均 NOT TESTED。

## 6. 性能

| 数据量 | 冷 summary | 中位数 | 峰值堆 | GC |
| ---: | ---: | ---: | ---: | ---: |
| 1K | 12 ms | 0 ms | 37 MB | 1 次/1 ms |
| 10K | 8 ms | 6 ms | 167 MB | 4 次/10 ms |
| 100K | 148 ms | 152 ms | 563 MB | 21 次/278 ms |

100K 结构 895ms、账户 822ms、年度 1,443ms；GC 后堆 8MB。SQL 计数/FX 帧时间未测。

## 7. 测试

| 项 | 值 |
| --- | ---: |
| 测试套件 | 105 XML |
| 测试 | **957** |
| PASS | 955 |
| FAIL | 0 |
| ERROR | 0 |
| SKIPPED | 2（T12-A/T12-B） |
| 独立克隆 | 957 / 0 / 0 / 2，BUILD SUCCESS |

## 8. 安全

- 权限矩阵：既有安全测试通过；
- 访客不能查看备份/恢复信息：真实 GUI；
- PRIVATE 隔离：管理员默认不可见其他成员私人数据；
- T12：NOT TESTED（Windows 符号链接权限）；
- Mimosa：最终 diff 深度扫描 **0 findings**；扫描运行时仍 `inconclusive/partial`，不声明安全认证；
- 未发现未解决的高危安全告警证据；但不能把 partial 写成“安全认证通过”。

## 9. 代码质量

本轮修复（均有回归测试）：

1. 编辑账单二次验证预检；
2. 收支切换快捷分类刷新；
3. 新增账户可见范围（默认 PRIVATE）+ 创建前预检；
4. 作废/撤销作废按钮绑定 `selectedItemProperty`；
5. 关键词搜索 NULL remark 错误匹配（`TxnRepository` + `AuthorizedTxnRepository`）。

`ReportCenterController` 仍 1,233 行/136 注入点，本轮不做无证据重写；技术债保留。

## 10. 最终候选

| 项 | 值 |
| --- | --- |
| 构建 HEAD | `19a023a` |
| 文件 | 187（186 SHA） |
| app JAR | 31 |
| 体积 | 94 MB |
| EXE | `0bb30c47…` |
| JAR | `4b23cf5496bdfb11e85b0f39aee2f71d16cc24a6daa0091465a6c07366e7322a` |
| CFG | `b8e92744…` |
| SHA 校验 | 全部 OK |
| 签名 | NotSigned |
| 隔离启动 | 登录窗口、error.log 0、正常关闭 |
| CLI check --full | 20/34/8/2、结构指纹一致、EXIT 0 |

## 11. 未解决

- F2 单页 PDF：BLOCKED（产品能力缺口）；
- F3：数据库只读/查询失败/导出失败/备份失败/恢复损坏/访客写拒绝未测；
- F5：SQL 计数/FX 帧时间未测；
- F1：成员/账户创建、成员切换、手动备份/恢复、转账、比较期切换未完成 GUI；
- T12：NOT TESTED；
- Mimosa 最终 diff 0 findings，但扫描仍 inconclusive/partial；
- 100K 峰值堆 563MB：需继续观察；
- 正式 dist/tag/push：未执行。

## 12. 最终发行建议

**B：有条件建议发行。**

建议在正式发行审批前：

1. 决定是否增加“仅打印当前页/仅总览”的单页 PDF 入口；
2. 完成 F3 的数据库/导出/备份故障注入与截图；
3. 补 SQL 计数与 FX 帧时间；
4. 完成手动备份/恢复、成员切换、授权撤销的 GUI 点击；
5. 由用户批准后，再替换 `dist/Billing`、创建 Phase 5 标签、push。

**不能评为 A**：上述 1–4 未完成。
**不是 C**：没有账本破坏、备份恢复失败、核心金额错误、导出泄露或候选与源码不一致的证据。
**不是 D**：没有 P0 数据安全事件或无法追溯的候选来源。
