# P5-0 R5：库存流水跨仓关联专项最终验收

**本次专项：PASS（隔离 SQLite、真实 JavaFX 窗口及已审查的应用入口）。** 上轮 B1 的权限漏洞已修复。原严格 Gate 0 **BLOCKED**；整体安全门禁仍 **BLOCKED**，不因本专项通过或扫描没有告警而放行。

| 验收对象 | 实际结果 |
| --- | --- |
| A-only / B-only | 能看到对应本仓调出 5 / 调入 2；SQL 不返回不可见母/子单号、来源/明细 ID、另一仓或受限关联成本；猜测编号查询不命中、计数不泄露 |
| A+B 和模块条件 | 两仓及对应模块授权后可检索母单、打开原始单据并追溯调出/调入；失去模块权限即隐藏关联，不把独立 COST/EXPORT 授权当成详情授权 |
| 无仓 / 撤权 | 服务拒绝仓读、全局计数、成本、导出；GUI 同会话刷新后不再显示已撤权仓 |
| 同类入口 | 关闭 SKU 卡片、质量详情/事件、旧原始流水读取、移动/审计和库存关联成本明细的旁路；总览、CSV 与独立复算复核；无库存流水 XLSX 入口 |
| 完整构建 | 1297 总计、1276 通过、0 失败、0 错误、21 跳过，BUILD SUCCESS |
| 定向回归 | 权限 80/80；实际 JavaFX 窗口 8/8（含关联权限）；库存性能专项 1/1 |
| 安全与资产 | 617/617 解析、0 发现，仍 partial/inconclusive、callEdges=0；资产 6/6、旧原件 112/112 SHA-256 一致 |

专项代码 `2fcd86da70b530b4264afb88a7b9c940322f8431`，测试验证锚点 `f5ad8a43c6f55407afabc64dbddd87e642d0351e`。无真实账本操作、生产迁移、发行包变更、Schema/计价算法变更或远程推送。

**仍禁止**连接真实敏感数据开发或上线、正式迁移、更新发行包及发布。Mimosa 覆盖、两项 Windows 符号链接、Hook `scanner_enobufs`、原生保存异常矩阵仍是独立遗留。P5-1 只能在另行授权后开展合成数据和默认拒绝替身的隔离 UI/设计，本轮未启动。

证据导航：[根因审计](P5_R5_INVENTORY_LINKAGE_AUTH_AUDIT.md) · [权限规则](P5_R5_PERMISSION_DESIGN.md) · [真实窗口](P5_R5_GUI_E2E_REPORT.md) · [回归数字](P5_R5_REGRESSION_REPORT.md) · [独立安全复核](P5_R5_SECURITY_REVIEW.md) · [保护资产](P5_R5_ASSET_AUDIT.md) · [遗留与限制](P5_R5_OPEN_ISSUES.md) · [Git 提交链](P5_R5_COMMIT_CHAIN.md)。
