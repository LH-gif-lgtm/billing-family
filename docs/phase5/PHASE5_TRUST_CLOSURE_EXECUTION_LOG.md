# PHASE5-TRUST-CLOSURE — 执行日志

日期：2026-11-02

## P0 基线

- 读取 Git 状态：分支 `phase5-professional-reports`，代码 HEAD `a88e506`，文档 HEAD `1a152f3`。
- 确认 Phase 4 封板标签 `billing-phase4-final` → `488713a`，Schema V2。
- 复现 T1：破坏读取后总览仍显示旧金额。
- 复现 T2：原始 seed-demo 账本只有 1 条 access；2.1.0 只显示现金。
- 确认 T3：家庭中心资源下拉无 TXN。

## P1 T1

- 新增 `QueryState`；Dashboard/TxnList 增加状态、最后成功时间、`clearForError`、`invalidate`。
- Dashboard 失败清空指标卡/图表/最近账单/目标，清空饼图标题。
- TxnList 失败清空行/合计/页码，占位改为“暂时无法读取账单/重试”。
- ReportCenter 失败/取消清空数据并禁用导出/打印。
- 新增/扩展测试：Dashboard 10、TxnList 24、TxnListInteraction 6。
- 真实 GUI：总览/列表/报表失败注入 → ERROR → 隐藏旧数据 → 恢复视图 → 重试成功。
- 第一次总览截图发现饼图标题仍显示旧金额，已修复后重跑。

## P2 T2

- 新增 `LegacyAccessRepairService` + `LegacyAccessScanRepository` + CLI `legacy-access-repair`。
- 原始账本诊断：155 项缺失，全部 UNKNOWN_OWNER。
- 显式 `apply 1 FAMILY REPAIR_LEGACY_ACCESS`：补写 155 项，快照、审计、二次诊断 0。
- 第二次 apply：插入 0（幂等）。
- 原始 ACCOUNT 1 的 PRIVATE 授权未被覆盖。
- 修复后 `check --full`：20 表 / 34 索引 / 8 触发器 / 2 视图，结构指纹一致。
- 新增 `LegacyAccessRepairServiceTest`：1/1 PASS。
- 第一次 `clean verify` 因 SQL 出现在 service 层触发 `ArchitectureTest` 失败；把 SQL 移入 repository 后重跑通过。

## P3 T3

- 家庭中心资源列表加入当前成员自己的 PRIVATE 账单。
- 新增 UI 测试：资源列表包含“账单 · … 私人午餐”。
- 真实 GUI：成员登录 → 家庭中心 → 隐私授权 → 选择 TXN → 再次验证 → grant 写入。
- 撤销：滚动到授权列表 → 选中 → 危险确认 → PIN → `revoked_at` 写入。
- 扩展 `Phase4EIntelligenceUiTest`：授权后列表/报表包含，撤销后详情拒绝、列表/报表立即排除。

## P4 审计

- 复核账户可见性与 TXN 可见性两条维度。
- 复核 T1 清空逻辑不绕过授权。
- 复核 T2 写入仅补 access，不改归属/金额。
- 复核 T3 仍由服务层做 owner/recent verification/grantId 校验。

## P5 验收

- T1 截图 9 张，T3 截图 4 张。
- 故障注入为真实视图删除，恢复后重试。
- T2 沿用同构兼容副本的既有 GUI 截图。

## P6 回归 / 候选

- 主工作区 `mvn -B clean verify`：964 / 0 / 0 / 2，BUILD SUCCESS。
- 独立克隆 `193ad97`：964 / 0 / 0 / 2，BUILD SUCCESS。
- 构建候选 `%TEMP%\Billing-2.1.0-Trust-Closure-Candidate-193ad97\Billing`。
- 候选 CLI `check --full` PASS；启动 smoke PASS（登录窗口）。
- 生成 `BUILD_INFO.txt`、`SHA256SUMS.txt`（186 条）。
- Mimosa deep scan：0 findings，依赖风险 0，seal `sha256:4e459b4f…f1f5`。

## 提交

- `193ad97 feat(trust): close stale-cache, legacy access and txn authorization gaps`
- 未创建正式标签，未 push，未覆盖 `dist/Billing`。
