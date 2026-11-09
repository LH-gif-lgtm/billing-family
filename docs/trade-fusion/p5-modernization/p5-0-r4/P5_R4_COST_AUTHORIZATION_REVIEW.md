# 成本读取复核

`MOVING_AVERAGE` 仍是无配置 SKU 的默认值，FIFO 仍保留原配置和成本层核算。生产源码未发现 `weighted_fifo` 执行路径。Schema 维持 V17，未修改成本计算与历史成本。

- 估值、成本分录与成本层通过 `TradeFinancialReportService` 校验有效会话、原报表权限、COST 动作及仓范围。
- 移除 `TradeServices.costService()` 和原始台账 Repository 的应用装配访问器。写入侧原成本引擎继续在已有过账事务内使用。原测试仍对隔离 DB 的原始事实断言，改由测试夹具装配。
- 原始 Repository 作为库内基础设施仍可被 Java 代码实例化。生产 UI 架构测试阻止回到原始成本和台账读取入口。
- 估值过滤在 SQL 执行，成本层按经验证的明确仓库和 SKU 绑定查询。无授权时流水与台账不会提供对应金额。
