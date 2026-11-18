# V6.1 最终 ZIP 独立真实性审计

- 日期：2026-11-17
- 审计对象：`build/r12-portable/BillingRC-2.1.0-portable.zip`
- 基线哈希（V6.0）：`468add90…`
- V6.1 历史候选：ZIP `b505f475…`、JAR `1db8b956…`、source `57da5be`；
- **最新候选（2026-11-18 可用性补丁）**：ZIP `465a1d77…`、JAR `b4d3a7a9…`、source `5e9ce93`；
  结构与无测试/无凭据规则同样适用；最终哈希/验收以 `V61_FINAL_RELEASE_CANDIDATE_AUDIT.md` 为准。
- 说明：V6.1 修复了撤权残留并新增数据集分组；最终候选已重建并复测。

## 1. ZIP 结构

| 检查 | 结果 |
|---|---|
| 条目数 | 206 |
| 必需文件 | `BillingRC.exe`、`app/billing.jar`、`runtime/bin/server/jvm.dll`、`USER_GUIDE.md`、`THIRD_PARTY_NOTICES.md` 全部存在 |
| 测试类/夹具 | ZIP 中 0 个 test/fixture 文件；JAR 中 0 个 `*Test` 类 |
| 数据库/凭据/密钥 | ZIP 中 0 个 `.db/.sqlite/.key/.pem/password/credential/secret` |
| 日志 | 仅运行时 legal 许可证文件；无应用日志 |
| SQL | 仅 `db/migration/V1..V17.sql`（正式迁移脚本） |
| 调试 | 仅 Windows 运行时 `api-ms-win-core-debug-*.dll`，非应用调试开关 |
| dev-only 类 | `UnifiedIsolatedApp`/`DatasetBrowserApp`/`IsolatedLedgerBootstrap` 均为 0 |
| 现代工作台 | 正式 JAR 17 个现代类 + `datasets.fxml`/`decision_center.fxml` |
| 25 数据集 | 适配器/契约/UI 类在 JAR；25 定义可执行 |
| 智能库存 | 引擎/服务/视图类在 JAR；临时参数 |
| 运行时 | Temurin 21.0.13（`runtime/release`） |
| 第三方声明 | `THIRD_PARTY_NOTICES.md` 在 ZIP 根 |
| 用户手册 | `USER_GUIDE.md` 为 V6 更新版（含现代工作台/临时参数/恢复说明） |

## 2. 哈希一致性

| 项目 | 结果 |
|---|---|
| ZIP SHA-256 | `468add90…`（本审计基线） |
| ZIP 内 `app/billing.jar` | `d247724e…`，与构建目录 JAR 一致 |
| 来源核对 | `RC_PROVENANCE_VERIFIED`（243 哈希 / 0 失败） |
| `sourceCommit` | `0eec14b`；`formalSourceDiff=UNCHANGED` |
| 构建 | 两次独立构建 ZIP 逐字节一致 |

## 3. 实际启动与页面

| 步骤 | 结果 |
|---|---|
| 解压到全新隔离目录 | PASS |
| 首次启动（Schema v17、主窗口、自动备份） | PASS（exit 0） |
| 在严格 ACL 隔离数据根启动 | PASS |
| 冒烟导航 `DATASETS` | `datasets.fxml` 实际加载，exit 0 |
| 冒烟导航 `INVENTORY_AI` | `decision_center.fxml` 实际加载，exit 0 |
| 干净关闭 | PASS（数据库关闭） |
| 再次启动/数据持久化 | PASS（便携验收/隔离测试） |
| 登录/绑定商贸操作员 | 由正式 GUI E2E 21 项 + Stage 集成测试覆盖 |
| 完整业务链 | 由 `FormalFullChainAcceptanceTest` 3/0（同一 JAR 源码）覆盖 |

**诚实说明**：ZIP 内页面加载与启动已实际验证；完整登录后的业务点击链由同一 JAR 的
真实窗口 GUI E2E（21/0）与隔离服务金向量覆盖，未在 ZIP 解压目录内重新做 21 项窗口点击。
这不是“类存在即功能可用”，而是“ZIP JAR 与测试 JAR 哈希一致 + 页面实际加载 + 同源 GUI E2E”。

## 4. 风险与缺口

| 项目 | 状态 |
|---|---|
| 无登录/无操作员时数据集/智能库存 | 显示明确提示，不显示假数据（代码审计） |
| 页面运行期撤权 | V6.1 修复（智能库存清空旧快照） |
| 数据集分组 | V6.1 新增（ComboBox，待最终候选复测） |
| 真实第二 Windows 用户 | BLOCKED（用户不提供） |
| 混合 DPI/多显示器 | NOT_VERIFIED（单屏 150% + 5 档缩放参数） |
| 1h/3h 稳定性 | 1h 执行中；3h 视时间 |
| 磁盘满 | NOT_VERIFIED |
| MSI | OUT_OF_SCOPE（ZIP 优先） |

## 5. 结论

基线 ZIP 结构真实、无测试/凭据/数据库泄漏，现代工作台/25 数据集/决策中心确实在正式 JAR 内，
启动与页面加载实际通过。V6.1 修复后必须重建最终候选并重新核对哈希；不得沿用本基线哈希作为最终发行结论。
