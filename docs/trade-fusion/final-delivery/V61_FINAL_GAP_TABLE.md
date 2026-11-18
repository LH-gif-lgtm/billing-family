# V6.1 最终差距表

- 日期：2026-11-18（最新候选：ZIP `465a1d77…` / JAR `b4d3a7a9…` / source `5e9ce93`；V6.1 原始候选见历史记录）
- 状态：DONE / PARTIAL / BLOCKED / NOT_VERIFIED / OUT_OF_SCOPE

## P0-01 ZIP 真实性

| 检查 | 状态 | 证据/剩余 |
|---|---|---|
| ZIP 结构/条目/无测试/无凭据 | DONE | 206 项；0 test/db/secret；`V61_ZIP_INDEPENDENT_AUDIT.md` |
| JAR 与 ZIP 一致/sourceCommit | DONE | JAR `b4d3a7a9…`；243 哈希 0 失败 |
| 现代工作台/25 集/决策中心在 JAR | DONE | 17 类 + 2 FXML；ZIP 冒烟页加载 |
| 正式页面/登录后完整链 | PARTIAL | 同 JAR GUI E2E 21/0；未在 ZIP 解压目录内重做登录点击 |
| 最终候选重建 | DONE | ZIP `465a1d77…`、JAR `b4d3a7a9…`、source `5e9ce93`；两次一致 |

## P0-02 25 数据集

| 检查 | 状态 | 证据 |
|---|---|---|
| 25 集全管线（读取/搜索/条件/排序/分页/汇总/导出） | DONE | 新增 `fullPipelineAppliesToAllTwentyFiveDatasets`；质量测试 8/0 |
| 200+ 行 | DONE（订单 201/1005）；N/A（维度集） | 边界测试 |
| 权限/撤权/聚合前过滤 | DONE | 权限 3/0 + 适配器 14/0 |
| 空/错误状态 | DONE（定义/空集/拒绝） | 适配器/质量测试 |
| 逐集状态 | VERIFIED 25（限上述范围） | `V61_DATASET_25_INDEPENDENT_AUDIT.md` |

## P0-03 财务/商贸一致性

| 检查 | 状态 | 证据 |
|---|---|---|
| 家庭财务 101 项 | DONE | `V61_FINANCIAL_TRADE_INTEGRITY_AUDIT.md` |
| 商贸 46 + 隔离 6 项 | DONE | 同上 |
| 独立金向量/借贷/库存/应收应付/成本/毛利/冲销/重启 | DONE | V4.9 金向量复核 |
| 真实账本 | BLOCKED（D 未批） | 未访问 |

## P0-04 安全/权限

| 检查 | 状态 | 证据 |
|---|---|---|
| 权限/会话/注入/路径/导出/库存访问 106 项 | DONE | `V61_SECURITY_INDEPENDENT_AUDIT.md` |
| 数据集撤权清空 | DONE | DatasetBrowser refresh |
| 智能库存撤权清空 | DONE（V6.1 修复） | `revokingCostClearsOpenDecisionCenterSnapshot`；迟到计算结果代际丢弃 |
| R7-EXC-001 | WAITING_USER_APPROVAL | 未启用 |
| G0-1/Mimosa | BLOCKED | 历史保持 |
| 第二 Windows 用户 | BLOCKED | 用户不提供 |

## P0-05 恢复

| 检查 | 状态 | 证据 |
|---|---|---|
| 状态机/staging/启动守卫 | DONE | 12/0 `RestoreRecoveryGuardTest` |
| 主库缺失不建空账本 | DONE | 缺失+replaced 失败关闭 |
| 损坏 staging 回退旧库 | DONE | `invalidStagingFallsBackToReplaced` |
| 损坏状态文件/孤儿 staging | DONE | 失败关闭 |
| 磁盘满/真实强杀 | NOT_VERIFIED/PARTIAL | 见 P0-06 |

## P0-06 失败注入

| 检查 | 状态 |
|---|---|
| 备份/数据库/导出 ACL 拒绝 | DONE |
| 事务中途/提交后强杀 | DONE（CrashTest） |
| 损坏库/备份/确认词/坏配置 | DONE |
| busy/locked | DONE |
| 磁盘满/WAL-SHM/导出中强杀 | NOT_VERIFIED |
| 关闭竞态 | DONE（D49-02） |

## P0-07 稳定性

| 检查 | 状态 |
|---|---|
| 100 轮短时 | DONE（0MB/线程 5→5） |
| 5000 轮扩展 | DONE（13.6s，0MB） |
| 1h 混合负载 | DONE：57 844 轮、31MB、线程 5、quick_check PASS |
| 3h | NOT_VERIFIED（会话时间限制；脚本已备） |

## P0-08 UI/UX

| 检查 | 状态 |
|---|---|
| 页面加载/按钮/权限/错误/空态 | DONE（Fxml 13、按钮 1、GUI 21、现代 5） |
| 现代页撤权/标题/分组 | DONE（修复/新增） |
| 字号 150/175/200% + 弹窗放大 | DONE（`SettingsAndThemeTest` + `DialogSizingTest`；150% 真实系统仍适用） |
| 真实 150% DPI | DONE |
| 100/125/175/200% | PARTIAL（参数模拟 exit 0） |
| 混合多显示器/像素视觉评审 | NOT_VERIFIED |

## P0-09 用户手册

| 检查 | 状态 |
|---|---|
| 菜单/按钮/路径/限制一致性 | DONE（修正“分析组/数据集（25）”；补字号/权限验证） |
| 逐步截图 | PARTIAL（由 `V61_MANUAL_ACCEPTANCE_PLAN.md` 补操作步骤） |

## P0-10 最终候选

| 检查 | 状态 |
|---|---|
| V6.1 修复后重建 | DONE：ZIP `465a1d77…`（206 项，77 228 649 字节），JAR `b4d3a7a9…` |
| 两次构建/哈希/JAR/ZIP/来源 | DONE：逐字节一致（`465a1d77…`×2）；provenance 243/0 |
| 双部署/Unicode/损坏拒绝/恢复 | DONE（新候选复测 PASS） |
| 旧候选哈希不得沿用 | 已归档旧候选，使用新哈希 |

## 总结

- **DONE**：P0-02、P0-03、P0-05 主体、P0-04 主体、P0-06 主体、P0-09、P0-08 主体。
- **PARTIAL**：P0-01 登录后 ZIP 内点击链、P0-07 3h、P0-08 多 DPI/像素、P0-09 截图。
- **BLOCKED**：D 真实账本、第二 Windows 用户、G0-1。
- **WAITING**：R7-EXC-001、用户 B/E 决策。
- 最终状态：`ENGINEERING_COMPLETE + FINAL_AUDIT_COMPLETE + RELEASE_CANDIDATE_VERIFIED +
  READY_FOR_MANUAL_ACCEPTANCE + FINAL_RELEASE_PENDING_USER_APPROVAL`。
