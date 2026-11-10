# P5-0 R5：安全复核

## 可复核的跨文件链

1. `TradeActionDialogs.inventoryLedger → TradeInventoryLedgerService.ledger → TradeInventoryAccessService.readStable/require → TradeInventoryLedgerRepository.ledger → InventoryLinkScope/v_inventory_ledger`。当前会话绑定操作者；绑定值不进入 SQL 语法字符串。编号搜索和 COUNT 消费同一个已裁剪投影。
2. `TradeActionDialogs.inventoryDocumentDetail → TradeInventoryOperationService.requireVisible/visibleLines → TradeDocumentRepository.findInventoryVisible → InventoryLinkScope`。猜测母/子 ID 不会绕过仓和所属模块；父子关系并非仓库本地 LEDGER 的副作用。移动、进度及历史分别在同一边界后读取。
3. `TradeActionDialogs.skuCard → TradeInventoryLedgerService.card → overviewForSku/documentsForSku/qualitiesForSku/transitProgressForSku`。本地库存汇总不是完整关联单据权限；每个关联集合独立重新查询授权。
4. `TradeActionDialogs.qualityDetail → TradeQualityService.detail → TradeQualityRepository.findVisible/visibleEvents`。不再从 UI 直接读原始质量事件；同样限制用于查询报损剩余量的质量 ID。
5. `TradeFinancialReportService → readCostAuthorized → TradeCostRepository`。会计读和成本动作之外，凡返回单据关联的库存成本行/层，还需相应仓和模块详情授权；供应链内部计价用的原始读取保持内部用途。
6. `TradeInventoryLedgerService.exportCsv → exportScoped` 只生成授权仓的汇总 CSV。独立库存复算是管理员＋全部业务仓成本授权，不给单仓或普通双仓账号返回全局检查。两者没有库存流水 XLSX 路径。

## 安全界限

- SQL 各入口使用固定字面量和固定拼接的授权片段；操作者、SKU、仓、日期、单号、类型、状态、页参数均绑定。LIKE 通配符先转义。禁用仅依赖 UI 的过滤。
- 当前应用内通过会话/权限代际复查，SQL 在查询执行时重新验证。没有证据声称对同时发生的不同进程撤权、文件提交、用户已经持有的数据提供原子追回。
- 结构化单号、ID、事件标识和不可见仓不由受限行返回。授权业务的操作员自由文本本身可提及外部事实，不等于应用动态关联；不给未授权关联回显原始异常或审计 JSON。整体文件安全及工具覆盖缺口见 [遗留风险](P5_R5_OPEN_ISSUES.md)。

从最终编译产物另行运行 `javap -p -c` 核对 JavaFX、库存/作业/质量/报表服务；实际调用包括 `ledger(Connection,JJJ,...)`、`documentsForSku`、`qualitiesForSku`、`findInventoryVisible`、`findInventoryVisibleLineDocument`、`visibleMoves`、`findVisible`、`visibleEvents`、`visibleOpenLayers`、`costEntriesForOperatorDocument`。这用于证明调用方向；具体仓条件、绑定参数、投影与否定路径再由源码和测试确认，不视作全程序污点分析。

## 独立 Mimosa MCP deep

- 2026-11-10，ZCode 插件 1.0.3（工件生成器报告 0.1.0），对本轮隔离的最终源/测试镜像执行；[任务工件](evidence/mimosa/scan-manifest.json) `scan-2026-11-10T10-25-41.180Z-76ddfc94b96c`。
- 617/617 已解析，0 读失败、0 解析失败、未截断。[覆盖](evidence/mimosa/coverage.json) 为 **partial / inconclusive**：威胁模型仅部分，`callEdges=0`、`traces=0`，没有完整跨文件污点结论。
- [发现](evidence/mimosa/findings.json) 0；任务回执的依赖匹配 0 包/0 公告（仅此扫描范围，不是漏洞不存在的证明）。[封印](evidence/mimosa/seal.json) `sha256:3348edd451dd5b6f4144980dc388c2d8143d0cdcc9d1f4d08f27cb2be172bd33`，三个原始工件 SHA-256 逐个核对一致。
- 独立扫描只提供静态补证；不代表恢复 Git Hook `scanner_enobufs`，不宣称覆盖所有应用调用。
- 镜像中本轮 18 个变更源文件/测试与专项、完整构建、GUI、扫描四个快照逐文件 SHA-256 一致；提交锚点见 [提交链](P5_R5_COMMIT_CHAIN.md)。
