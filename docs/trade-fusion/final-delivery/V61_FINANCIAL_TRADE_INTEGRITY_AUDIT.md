# V6.1 财务与商贸业务一致性独立审计

- 日期：2026-11-17
- 方法：独立金向量 + 正式服务链路 + 关闭重启/重建；预期值由测试算式给出，不调用被测聚合器生成。
- 执行结果（本轮真实执行）：
  - 家庭财务/授权：**101 / 0 / 0 / 0**
  - 商贸服务/生命周期：**46 / 0 / 0 / 0**
  - 隔离全业务链/并发：**6 / 0 / 0 / 0**（3 金向量 + 3 并发）
  - 25 数据集全管线：**8 / 0 / 0 / 0**
- 财务政策：D-08=A、D-09=A、D-10=A、D-11=B 与既有成本规则未修改。

## 1. 家庭财务

| 检查 | 测试/证据 | 结果 |
|---|---|---|
| 收入/支出/转账/余额 | `TransactionServiceTest` 30、`AccountServiceTest` 13 | PASS |
| 分类/月度/统计口径 | `StatsReportTest` 13、`ReportAggregationParityTest` 1 | PASS |
| 预算 | `BudgetServiceTest` 10 | PASS |
| 固定账单 | `RecurringServiceTest` 16 | PASS |
| 报表查询 | `ReportQueryServiceTest` 1 | PASS |
| 成员/隐私授权 | `FamilyFinanceAuthorizationTest` 6 | PASS |
| 授权账单过滤 | `AuthorizedTxnFilterTest` 1 | PASS |
| 导出身份绑定 | `ExportActorBindingTest` 10 | PASS |

## 2. 商贸业务

| 检查 | 测试 | 结果 |
|---|---|---|
| 采购→入库→应付→付款→核销 | `TradeBusinessFlowTest` 10、`FormalFullChainAcceptanceTest` 3 | PASS |
| 销售→出库→应收→收款→成本/毛利 | 同上 + `TradeGrossProfitServiceTest` 4 | PASS |
| 期初建账/冲销/重建 | `TradeOpeningBalanceServiceTest` 9 | PASS |
| 退货/退款/质量处置 | `TradeReturnLifecycleTest` 7、`TradePayableRefundTest` 4 | PASS |
| 凭证/总账/借贷平衡 | `TradeVoucherEngineTest` 4、全链路试算断言 | PASS |
| 账龄（D-11=B） | `TradeReceivableAgingServiceTest` 3、`TradePayableAgingServiceTest` 2 | PASS |
| 期间/结账保护 | `TradeLedgerCloseTest` 3 | PASS |
| 并发/重复提交 | `ConcurrencySafetyAcceptanceTest` 3 | PASS |

## 3. 独立金向量（V4.9 复核）

期初 10 件 @10.00、应收 500.00、应付 300.00、现金 1000.00；采购 10@20.00、销售 4@50.00：

- 库存 16 件；成本池 240.00；应收 500.00；应付 300.00；资金 1000.00；
- 收入 200.00；成本 60.00；毛利 140.00；试算借贷各 1 260.00；
- 销售退货 1 件 + 采购退货 2 件 + 收款 150.00 + 冲销：
  库存 15、成本池 215.00、应收 650.00、应付 460.00、资金 1000.00、
  净销售 200.00、退货 50.00、成本 45.00、毛利 105.00、试算 1 165.00；
- 关闭重启后所有余额/凭证数不变；期初冲销后归零，重建 5 件@20.00 后恢复正确。

## 4. 不变量

| 不变量 | 结果 |
|---|---|
| 借贷平衡（期间/全局） | PASS |
| 应收/应付明细=汇总 | PASS |
| 资金余额=流水 | PASS |
| 库存数量=流水净额 | PASS |
| 成本池=库存成本 | PASS |
| 核销不超额 | PASS（并发核销仅 1 次成功） |
| 退货不重复扣减/不重复应收应付 | PASS |
| 冲销前后合法、重复冲销拒绝 | PASS |
| 总账与子账一致 | PASS |
| 报表汇总仅授权范围 | PASS |

## 5. 限制

- 真实家庭账本未参与（D 未批准）；本轮为隔离/合成业务夹具。
- 跨年/多币种：现有模型为 CNY；跨年统计由既有报表测试覆盖，未新增多币种。
- 10000 行财务压力未单独执行（1005 行数据集已验）。
