# Billing V2.0 — F-3 导出身份绑定专项验收记录

- 实施时间：2026-11-01
- 授权：用户「F-3 EXPORT ACTOR BINDING 正式实施授权书 V1.0」
- 基线：HEAD `9cd68bcf8eca…49f4`（实测核对：分支/标签 `92f4f0d`/发行包 `2045df44a0b8…cfb5` 未动；工作区干净）
- 红线遵守：未改动白名单外文件；未改 Schema/Migrator/RestoreService/导入撤销逻辑/FxBackgroundTasks/AuthorizedExportService/AuthorizedFinanceQueryService；未提交 Git；未触碰真实数据

## 1. 原始 F-3 问题（源码已证实）

修复前：`ImportExportViewModel.exportCsv:378` / `exportXlsx:387` 在生产分支于 **worker 出队时** `session.requireCurrent()`；`ImportExportController:233-237` 已捕获的 actor 被丢弃 → 请求身份≠执行身份。

## 2. 红测证据（修复前可运行）

`ExportActorBindingTest` 旧签名探针 2 项：切换吊销 A 后 CSV/XLSX 导出**均成功执行**（`Expected AccessDeniedException … nothing was thrown`，2/2 失败）→ 漂移可运行复现。

## 3. 修复（2 个生产文件）

- `ImportExportViewModel`：`exportCsv(AccessContext actor, TxnQuery, Path)` / `exportXlsx(actor, …)`——生产分支以传入 actor 调 `AuthorizedExportService`，删除出队取值；遗留测试分支（exportService 直调）语义保持。
- `ImportExportController`：`:233-237` 将 runAction 已捕获的 actor 传入两处导出调用。
- 适配：`ImportExportUiTest`（遗留 4 参构造器 → 传 null，原语义不变）。

## 4. 修复后调用链

FX 捕获 actor → Controller 显式传递 → VM 原始 actor → AuthorizedExportService → AuthorizedFinanceQueryService：`requireActiveSession(actor)`（读取前）→ `fetchAll(actor, query)`（权限过滤）→ `countTransactions(actor, …)`（截断）→ ExportService 写文件。

## 5. 测试矩阵结果（ExportActorBindingTest 10/10）

A1/A5 管理员 CSV 3 行（2 数据）✓；A2 XLSX 文件生成 ✓；A3 成员仅家庭行（2 行）排除私人 ✓；A4 访客家庭行 ✓；C5 CSV/XLSX 同边界 ✓；B1/B2 切换吊销后捕获 A 拒绝 + 零文件副作用 + 零账单变更 + 零成功审计 ✓（CSV/XLSX 各一）；B3/B4 旧请求不以 B 执行、B 自身导出正常 ✓；B5 同身份其他会话不受影响 ✓；E1–E5 正常导出零审计零账单变更 ✓。

## 6. 定向回归

ExportActorBindingTest 10/10、SessionRaceSecurityTest 11/11、ImportExportServiceTest 23/23、ImportExportUiTest 10/10（54/54）。

## 7. 全量回归（本轮实测）

`mvn -B clean verify`：**BUILD SUCCESS，92 套件 / 898 tests / 0 失败 / 0 错误 / 0 跳过**（= 888 历史基线 + 10 新增）。

## 8. 工作区快照克隆验收

克隆 HEAD 基线 + 4 个变更文件，**SHA-256 4/4 一致（mismatch=0）**；`mvn -B clean verify` **BUILD SUCCESS，92/898/0/0/0 与原工作区完全一致**。

## 9. Diff 审查

变更恰 4 项（2 生产 + 1 测试适配 + 1 新增测试）；`git diff --check` 0；无 Schema/Migrator/RestoreService/导入撤销改动；无静态身份/ThreadLocal/调试代码。

## 10. 完整性与桌面状态

标签 `92f4f0d`、发行包 `2045df44a0b8…cfb5`、Schema 均未变。**桌面人工未实测**：Excel/CSV 打开体验、导出目录打开交互（沿用既有行为）。残余：RESTORE 独占期导出 UX〔未实测〕；导出文件命名/编码沿用既有 ExportService（D5 格式未在本轮逐字节断言）。

## 11. 结论

**建议关闭 F-3**：红测 2/2 复现 → 最小修复 2 文件 → 10/10 新增测试 + 898 全绿 + 克隆 SHA 锚定一致。本轮未提交 Git，待归档授权。
