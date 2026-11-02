# G4 — 安全复查

日期：2026-11-02

## 1. 权限边界

| 入口 | 校验 |
| --- | --- |
| 账单列表/详情/搜索/筛选 | `AuthorizedFinanceQueryService` → `requireActiveSession` + `requireView` + SQL access predicate |
| 报表 summary/分类/成员/结构/账户/预算/年度 | 同一授权查询门面 |
| CSV/XLSX 导出 | 导出前重新 `viewModel.load(actor)`；写文件前后校验 actor/generation/revision；失败删除文件 |
| 打印预览 | 打印按钮 `stillAuthorized` 再次校验；session clear/权限变化关闭预览 |
| TXN 授权/撤销 | owner + recent verification + 真实 grantId |
| 旧账本修复 | 仅 DETERMINISTIC / NEEDS_CONFIRMATION；UNKNOWN_OWNER 永不写；快照 + 单事务 + 审计 |

## 2. 本轮修复的安全缺陷

1. 报表页签缓存可复用撤销前结果 → 加 `analysisRevision` 校验。
2. 打印预览是永久可打印快照 → 加权限/版本校验与权限变化关闭。
3. 导出先写文件、后校验身份 → 改为写前检查 + 写后删除。
4. 详情窗口不随会话清除关闭 → 加 session clear / permission change 监听。
5. 列表/总览不随本地授权变化失效 → 加权限监听与页面生命周期 `onHide`。
6. 旧版修复允许把 UNKNOWN_OWNER 强行写成 FAMILY → 收紧为永不写。

## 3. SQL 与输入

- 全部 SQL 位于 repository/db 层；`ArchitectureTest.sqlOnlyInAllowedLayers` 通过。
- 外部输入使用 `PreparedStatement` 参数绑定；没有拼接用户输入。
- 旧账本修复的 `INSERT OR IGNORE` 使用 7 个占位符；资源 ID/owner 均参数化。
- 新增测试中的 DDL/固定 SQL 不接收外部输入。

## 4. 认证

- PBKDF2WithHmacSHA256 / 210000 次迭代未改动。
- PIN/密码、会话、recent verification 未降低。
- 未新增“管理员自动访问成员 PRIVATE”的路径。
- 访客不能写；TXN 授权入口只对 `canWrite()` 身份可用。

## 5. 数据完整性

- 金额使用整数分；`ArchitectureTest` 禁止浮点金额。
- 修复后 `check --full`：20 表 / 34 索引 / 8 触发器 / 2 视图，结构指纹一致。
- 恢复测试：PRE_RESTORE 快照、原库保留、恢复后体检通过。
- 未修改真实账本或正式 `dist/Billing`。

## 6. 未覆盖 / 风险

| 项 | 级别 | 说明 |
| --- | --- | --- |
| 跨进程立即撤销 | P2 | 单进程单实例；B 重新登录/刷新后失效，未做双进程实时通知 |
| 打印预览跨进程撤销 | P2 | 本进程权限变化会关闭；外部 DB 修改不会主动通知 |
| 取消查询 | P2 | 代码路径存在，未做 20 次 GUI 取消压测 |
| 底层 I/O 故障 | P2 | 仅删除视图注入，未注入文件损坏/busy/只读/连接关闭 |
| Mimosa | P2 | 最终 deep scan 0 findings、依赖 0、completion=completed、seal `sha256:c983a74c…97c1`；0 findings 不等于安全认证 |
| EXE 未签名 | P3 | 发行包无代码签名，Windows SmartScreen 可能提示 |

## 7. 结论

未发现新的 P0/P1 越权路径。剩余为 P2 级实时性/故障覆盖与 P3 发行签名问题，需要在最终风险登记中保留。
