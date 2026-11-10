# P5-1 现代化商贸工作台最终验收
**结论：PASS，仅限独立 JavaFX UI/UX 原型、合成数据和已验证的演示流程。原严格 Gate 0 与整体安全门禁仍 BLOCKED。**

八个中心完成设计并可真实导航。演示采购与销售多明细、提交/撤回/审核、部分入库/出库；库存 SKU 与流水追溯、两仓调拨、质量数量分离；应收应付核销；退货与退款分配/冲正；财务版式和专业报表预览、方案保存及恢复。窗口持续标识“P5-1 演示环境 · 合成数据 · 不连接真实账本”。

独立 Maven 14/14 通过，含 4 项真实 Stage；正式 Maven 1297 项，1276 通过、0 失败、0 错误、21 跳过，BUILD SUCCESS。归档 65 张真实窗口图，含 30 个逻辑尺寸/主题/字号组合。未进行 OS DPI 或正式业务验收。

从项目根目录启动：`mvn -f p5-prototype/pom.xml javafx:run`。不继承根 POM，不改正式应用入口；不访问真实账本、正式业务代码或网络；不改 Schema、成本算法、正式发行包或旧系统原件。只纳入原型和本目录的文件。

[产品设计](P5_1_PRODUCT_DESIGN_SPEC.md) · [截图](P5_1_SCREENSHOT_INDEX.md) · [测试](P5_1_TEST_REPORT.md) · [隔离](P5_1_ISOLATION_SECURITY_REPORT.md) · [遗留](P5_1_OPEN_ISSUES.md) · [提交链](P5_1_COMMIT_CHAIN.md)。本轮停止于原型；未授权敏感数据接入、生产迁移、正式发行或后续阶段。
