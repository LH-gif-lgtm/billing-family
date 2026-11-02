# 最终发行准备执行日志

日期：2026-11-02
分支：`phase5-final-release-readiness`

## G0 基线

- 原分支 `phase5-professional-reports`，HEAD `f0b4ce5`，clean。
- Phase 4 标签 `billing-phase4-final` → `488713a`。
- 正式 dist JAR `a10e6148…c8f3b`，未覆盖。
- 旧候选 186 条 SHA 校验通过。
- 创建 `phase5-final-release-readiness`。
- 提交 `95ad85b docs(release): record G0 git and artifact baseline`。

## G1 TXN 授权

- 新增权限版本与页面监听；详情/打印预览/报表页签/导出失效修复。
- 三身份合成账本：ADMIN / MEMBER-A / MEMBER-B。
- GUI：A 授权 B → B 列表/详情/搜索/报表/CSV/XLSX/打印预览 → A 撤销 → B 重登不可见 → ADMIN 不可绕过。
- `TxnAuthorizationChainTest` 3/3。
- 提交 `522bfc4 feat(auth): close txn grant/revoke visibility and cache gaps`。

## G2 异步竞态

- GUI：100 次刷新（avg 99.02 ms / P95 111.99 ms）、100 次页签切换、30 次失败恢复（30/30）。
- Service：100/100/50/50/30，avg 1.66 ms / P95 2.07 ms / peak 21 MB。
- 提交 `40c6fdf docs(release): record R2 async query stress matrix`。

## G3 历史账本

- 155 项：145 TXN + 3 ACCOUNT + 4 BUDGET + 3 RECURRING_RULE。
- 原始账本 UNKNOWN_OWNER 155，`apply 1 FAMILY` 现在写入 0，保持隔离。
- 多成员 UNKNOWN_OWNER 永不写；事务中途失败回滚测试；备份/恢复/体检通过。
- 提交 `21cc1d8 fix(migration): keep unknown-owner legacy access isolated`。

## G4 架构/性能/安全

- 1K/10K/100K 报表矩阵；100K summary 132 ms、annual 1186 ms、peak 658 MB。
- 100K 专项 summary 511 ms、annual 3123 ms、XLSX 60 ms。
- 安全复查与性能报告提交 `a405fe2`。

## G5 干净环境

- 无 Windows Sandbox / VirtualBox / VMware / Hyper-V 管理能力；干净账户无凭据。
- 仅完成受限 PATH + 中文+空格路径启动 smoke：PASS。
- 完整干净环境：BLOCKED。
- 提交 `0ae7ef2 docs(release): record blocked clean-environment verification`。

## G6 回归

- 主工作区 `mvn -B clean verify`：969 / 0 / 0 / 2，107 XML。
- 独立克隆 `0ae7ef2`：969 / 0 / 0 / 2。
- 2 skipped：T12-A/B 符号链接权限。

## G7 候选

- 从 `0ae7ef2` 重建 app-image。
- JAR `684715fc…af7e`，EXE `0bb30c47…af91`，CFG `b8e92744…3c36`。
- SHA256SUMS 186 条，全部 OK。
- CLI check/stats/legacy diagnose、backup/restore、受限 PATH smoke 通过。
- 候选 `.class` 与克隆逐字节一致；资源 CRLF 差异已记录。
- Mimosa deep scan：0 findings，依赖 0，seal `sha256:acffb031…7e3`。

## G8 文档

- 最终报告、风险登记、候选清单、GUI 矩阵、安全/性能/异步/兼容报告。
- 未创建正式标签，未 push，未覆盖 dist。

## G9 候选一致性

- `0ae7ef2..795116b` 实际 diff：仅文档，无 Java/FXML/CSS/pom/脚本变化。
- 旧候选 `0ae7ef2` 被外部/未知原因删除 24 个运行时 JAR；SHA 校验失败，作废。
- 重建 `795116b` 候选：31/31 运行时 JAR；JAR 567 entries vs 克隆 0 binary/content diff，13 个 CRLF 文本差异。
- 提交 `d80bb3c`。

## G10 多会话边界

- 第二实例被拒绝：窗口“Billing 已在运行”；产品为单实例/单活动会话。
- 外部撤销：B 详情焦点回归自动关闭；列表刷新后无行；打印预览外部撤销后点击打印被阻止。
- 提交 `f593dca`。

## G11 异步 I/O

- 100 刷新、100 页签、30 失败恢复 PASS；服务 100/100/50/50/30 PASS。
- 500K 账本取消测试：20/20 未找到可交互取消按钮 → NOT TESTED。
- 连接关闭测试 PASS；busy/只读/损坏/超时等 NOT TESTED。
- 提交 `dba2cdd`。

## G12 PDF

- 临时 RC `dba2cdd` 生成单页 1 页 A4、完整 6 页 A4；页脚 1/1、1/6…6/6。
- 提交 `1b22c6a`；删除失败的第二份单页 PDF `32a2646`。

## G13 33 步

- 本轮 PASS 13、PARTIAL 3、历史未重跑 17。
- 提交 `c2b56aa`。

## G15 安全

- Mimosa deep scan：0 findings，依赖 0，seal `sha256:c983a74c…97c1`。
- 提交 `5a05bc2`。

## G16 最终回归/候选

- 主工作区 970 / 0 / 0 / 2，108 XML。
- 独立克隆 `5a05bc2` 970 / 0 / 0 / 2。
- 最终候选 `Billing-2.1.0-Final-5a05bc2`：JAR `e3c20036…e040`，EXE `0bb30c47…af91`，CFG `b8e92744…3c36`，SHA 186 条。
- 单页/完整 PDF、CLI check、backup/restore、受限 PATH smoke PASS。
- 干净环境仍 BLOCKED。

## V3 R0–R10（2026-11-03）

- R0：HEAD `59b1bdd` clean；`5a05bc2..HEAD` 仅文档；候选 31 JAR、186 SHA 全 OK；dist 未变。
- R1：外部修改/新增/撤销授权 2 秒内反映到列表；轮询在后台线程，页面隐藏停止，ERROR 不自动重试。提交 `2cd2b99`，后台化修复 `909a2dc`。
- R2：500K 年度报表可取消（真实验证），20 次连续取消仅 2/20 命中；恢复成功。PARTIAL。
- R3：损坏库启动阻断、只读库读 PASS/写失败、连接关闭 ERROR、无效备份拒绝；busy/超时等 NOT TESTED。
- R4：33 步仍 13 本轮 PASS / 3 PARTIAL / 17 历史未重跑。PARTIAL。
- R5：最终候选单页 1 页/完整 6 页 A4，页脚正确；异常场景未测。
- R6：干净 Windows 仍 BLOCKED；受限 PATH + 中文/空格路径 smoke PASS。
- R7：T12-A/B 仍 SKIPPED。
- R8：Mimosa 0 findings、依赖 0、completed，seal `sha256:c9038e2a…ca96`。
- R9：主工作区 970/0/0/2；克隆 909a2dc 970/0/0/2；候选 `Billing-2.1.0-Final-909a2dc`，JAR `fff52169…994d`，SHA 186 OK。
- R10：最终评级 B；未正式发行。
