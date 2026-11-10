# R6-06：既有安全回归
生产源码保持原样；更新为真实 Windows 保存框测试，不修改 Schema V17、财务口径或业务服务。
- 身份/会话：`TradeAuthorizationService.requireBound/requireCurrentOperator` 与 `TradeReadAccess.read` 核实当前绑定操作员、模块授权、会话/权限代际，并在结束复核。独立仓库操作再经 `TradeInventoryAccessService`。
- 库存：`InventorySourceLinkAuthorizationTest` 正反单仓、双仓、无仓、同会话撤销；真实窗口 `inventorySourceLinkAuthorizationThroughRealWindows` 再次验证 A/B 遮蔽、双仓追溯、撤仓即失效。SQL 投影、计数和搜索共享授权范围；关联不可见时母子 ID 不返回。
- 财务和仓权限：真实多身份工作台、凭证页、授权订单/退货用例验证独立模块、仓范围和撤权；成本分录/层有独立 COST 及来源可见性。凭证为现有已过账页面，未将专业报表放回门禁。
- 采购销售、收付、退货、库存作业真实 Stage 回归含两身份审核限制；绑定参数、文件导出、跨仓、会话既有负例由完整构建覆盖。原生导出审计及异常路径详见 [S01–S12](P5_R6_NATIVE_SAVE_DIALOG_REPORT.md)。
- 本次 Surefire 实际分项：`InventorySourceLinkAuthorizationTest` 4/4；`InventoryLedgerTest` 24/24；`TradeFinancialReportAuthorizationTest` 8/8；`ExportActorBindingTest` 10/10，均 0 跳过。这些是全量内分项，不重复相加。
- 本轮没有证实新的正式产品漏洞；原生 Hook 确认有漏检，不得视为安全门禁通过。静态覆盖不足、权限后发布的极窄跨进程竞争及清理本身失败不是本轮动态证据已覆盖的性质。
