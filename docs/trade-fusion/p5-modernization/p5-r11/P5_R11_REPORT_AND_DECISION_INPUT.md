# P5-R11 报表读模型与智能库存输入契约

## 报表

`ReportCatalog` 登记 **25 个数据集**（R9 的 17 + R10 的 8），字段元数据含类型、操作符、成本敏感、可分组/排序、汇总策略、可用状态。集成交付执行 8 个（销售订单、采购订单、库存余额、资金流水、客户应收、安全库存、补货建议、ABC）；其余 17 个为 DEFINITION_ONLY，执行时明确 NOT_SUPPORTED 并指向原型。

指标字典 **13 项**：9 项 DEFINED（销售额、采购额、库存成本、应收/应付余额、已核销、未核销、资金账户余额、补货资金需求）；4 项 **NEEDS_POLICY_DECISION**（销售成本、毛利、库存周转率、应收账龄），不越权定义正式财务口径。

安全：成本敏感报表无 COST 整体拒绝；导出独立 EXPORT；仓库范围先于聚合；分页总数不含未授权行。`ReportContractTest` 8 项通过。

## 智能库存输入

`DecisionInput(sku, warehouse, history[180], onHand, incoming, leadDays, leadSigma, moq, pack, unitCost, supplier)`。

正式数据审计：库存余额/不可售/在途/未交付采购已具备；**历史日需求聚合、提前期历史、仓库容量、包装倍数、服务水平/预算配置缺失**；采购价历史需政策确认。缺失时使用人工参数并标注，不以随机演示数据冒充正式预测。

算法边界：`ContractDecision` 为契约验证用简化安全库存/MA 预测，页面明示；R10 完整算法（三模型、四模型回测、12 风险、调拨不变量）保留在原型，未来服务化接入，不重写。

证据：`IntegrationPerformanceTest` 10k 输入 P50 24ms / P95 76ms；Showcase 决策页展示 16 条输入、风险与建议；无 COST 时金额为“—”。
