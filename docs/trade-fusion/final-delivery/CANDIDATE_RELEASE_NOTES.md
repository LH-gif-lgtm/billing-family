# 候选发行说明（非正式发行）

版本：`2.1.0` 隔离候选
构建时间：2026-11-13T12:59:52+08:00
源码提交：`7ba77b8`（正式 `src/main`/`pom.xml` 与后续 HEAD 无差异）
候选路径：`build/r12-rc/app-image/BillingRC`
输入 jar SHA256：`f97d886bd5fd5029d1001ef4fa7cad901246b40fda39b1401c687658f7ba5d51`

## 包含

- 正式家庭财务应用（JavaFX + SQLite，schema v17）。
- 自带 Java 21 运行时（约 176 MB app-image，无需安装 Java）。
- 命令行诊断：`stats`、`check`、`backup`、`backups`、`restore`、`seed-demo`。
- 数据目录：`%LOCALAPPDATA%\Billing`（data/backup/logs/export/temp/config/metadata）。

## 已复核

| 项 | 结果 |
|---|---|
| 来源一致性（源码、jar、启动类、运行时、依赖、219 哈希） | `RC_PROVENANCE_VERIFIED` |
| GUI 首次启动/关闭/重启 | PASS（窗口“家庭成员登录”） |
| 145 笔合成账单 seed → GUI → 重启读取 → check | `CANDIDATE_PERSISTENCE_VERIFIED` |
| app-image 安装/卸载程序/重装，数据保留 | `APP_IMAGE_LIFECYCLE_TESTED` |
| 损坏备份拒绝 + 原账本可用 + 有效恢复 | `CANDIDATE_BACKUP_RESTORE_TESTED` |
| 正式全量回归 | 1297 / 0 fail / 0 error / 21 skip |
| 现代 reactor | 161 / 0 fail / 0 error / 0 skip |

## 已知限制

- 发行形式：**ZIP 便携优先**；MSI 已构建（per-machine，`Program Files\Billing`，
  未签名），但新装/升级/卸载/回滚生命周期 **推迟 / NOT_VERIFIED**；不得把
  便携验收等同于 MSI 验收。
- 多 Windows 用户、真实 DPI、升级/升级失败回滚未验证。
- 商贸/报表/智能库存统一入口未接正式账本；仅合成/预演可用。
- 真实小管家 MDB 字段兼容未验证；ACCDB 不支持；仅 Jet MDB 只读预演。
  **真实 MDB 历史迁移范围变更待用户确认**；当前候选不承诺真实迁移，迁移
  代码/测试保留。
- D-08～D-11 已由用户选择并完成隔离实现（APPROVED_ISOLATED）；2026-11-14 起正式
  模块已落地 D-11=B 双口径账龄（服务/会计页卡/CSV 导出）与 D-08=A/D-09=A/D-10=A
  毛利与库存周转（服务/会计页卡），并与已批政策实现共享金向量对账一致，
  但**均未进入本候选 jar**（候选仍对应 `7ba77b8`）；正式会计适用性待验。
- 期初建账已具备正式写入/总账凭证/冲销/重新建账与 JavaFX 真实窗口闭环
  （`OPENING_BALANCE_ACCEPTANCE_V1.md`，ISOLATED_VERIFIED），但**未进入本候选
  jar**（候选仍对应 `7ba77b8`）；不得把合成/隔离验收当成正式数据验收。
- Gate 0 未关闭（G0-2 已 PASS，G0-1 仍 BLOCKED）。
- 不得用于正式经营记账、真实账本迁移或替换现有发行目录。

## 恢复入口

- 使用说明：`CANDIDATE_USER_GUIDE.md`
- 恢复指南：`MASTER_RESUME_GUIDE.md`
- 构建/复核命令：`tools/release/Build-RcCandidate.ps1`、`Verify-RcProvenance.ps1`、
  `Test-RcPersistence.ps1`、`Test-RcAppImageLifecycle.ps1`、`Test-RcBackupRestore.ps1`
