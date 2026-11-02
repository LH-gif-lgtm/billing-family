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
