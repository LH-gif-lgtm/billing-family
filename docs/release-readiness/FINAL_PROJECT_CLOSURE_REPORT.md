# BILLING V2.0 — FINAL PROJECT CLOSURE REPORT

日期：2026-11-03
结论：**GO（限定范围内正式交付）；无已知 P0/P1。代码冻结，等待用户正式发行授权。**

## 1. 最终 Git 基线

| 项目 | 值 |
| --- | --- |
| 分支 | `phase5-final-release-readiness` |
| 最终 HEAD | `eeb5885`（仅文档） |
| 代码提交 | `909a2dc` |
| 工作区 | clean |
| 正式 dist | 未覆盖 |
| Phase 5 标签 | 未创建 |
| Push | 未执行 |

`909a2dc..eeb5885` 只有文档/证据变化，无 Java/FXML/CSS/pom/脚本/资源变化。

## 2. 核心功能验收

| 模块 | 结论 | 证据 |
| --- | --- | --- |
| 登录/成员/PIN | PASS | 真实 GUI + 自动化 |
| 账户/账单/转账 | PASS | V3 GUI + 回归 |
| 编辑/作废/撤销作废 | PASS | V3 GUI + 回归 |
| 搜索/筛选/分页 | PASS | GUI + 测试 |
| 预算/固定账单/储蓄目标 | PASS | V3 GUI + 回归 |
| 家庭/私人/授权隔离 | PASS | 三身份 GUI + 测试 |
| TXN 授权/撤销 | PASS | R1/早前验收 |
| 外部数据变化 | PASS | R1：2 秒内刷新 |
| 报表/CSV/XLSX | PASS | GUI + 文件核验 |
| 单页/完整 PDF | PASS（正常场景） | 1 页/6 页 A4 |
| 备份/恢复 | PASS | GUI/CLI + 体检 |
| 查询失败/损坏库/连接关闭 | PASS | GUI/测试 |
| 500K 取消 | 能力 PASS，稳定性 PARTIAL | R2 |
| 干净 Windows 环境 | BLOCKED | R6 |

## 3. 测试

- 主工作区：**970 tests / 0 failures / 0 errors / 2 skipped**，108 Surefire XML。
- 独立克隆 `909a2dc`：**970 / 0 / 0 / 2**。
- 2 skipped：T12-A/T12-B 符号链接权限，保留 SKIPPED。
- Mimosa deep scan：0 findings，依赖 0，completion=completed，seal `sha256:c9038e2a…ca96`。

## 4. 本轮关键整改

1. R1：外部数据库变化后列表旧行 → 2 秒后台版本检查；页面隐藏停止；ERROR 不自动重试。
2. R1 性能回归：版本检查移到后台线程，修复 Phase4E 测试超时。
3. R2：500K 年度报表取消按钮真实可用；取消后重试恢复。
4. R3：损坏库启动阻断、只读、连接关闭、无效备份均有明确失败路径。
5. 旧账本 UNKNOWN_OWNER 继续隔离，不自动写授权。

## 5. 缺陷分级

- P0：无。
- P1：无。
- P2：R2 20 次取消稳定性、R3 未注入故障、R4 17 项历史证据、R5 PDF 异常场景、R1 2 秒窗口。
- P3：R6 干净环境 BLOCKED、R7 T12 SKIPPED、EXE 未签名、仅 app-image。

## 6. 发行决策

**GO（限定范围）**：允许作为“Billing 2.1.0 家庭离线正式版”交付，条件是：

- 已知 P2/P3 在用户手册和风险登记中披露；
- 不宣称金融机构级安全认证；
- 不宣称所有极端环境均验证；
- 正式 dist、Tag、Push、签名、安装包发布仍需用户单独授权。

## 7. 停止条件

代码冻结；不再开启新功能、重构或评级循环。后续只有真实用户发现严重缺陷时才重启整改。
