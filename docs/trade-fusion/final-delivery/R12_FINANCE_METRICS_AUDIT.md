# R12-03 四项财务指标事实审计与计算契约

只读审计：`CostMath`、`TradeCostRepository`、`TradeCostService`、V9 成本引擎迁移；未连接正式账本，未修改 Schema V17。

## 源码事实

| 事实 | 证据 |
|---|---|
| 成本按 SKU 配置算法与版本 | `biz_cost_config(sku_id, algorithm, algorithm_version)`；算法为 MOVING_AVERAGE / FIFO |
| 移动平均池 | `biz_cost_pool(sku_id, warehouse_id, quantity_scaled, amount_minor)` |
| FIFO 层 | `biz_cost_layer(... remaining_quantity_scaled, remaining_amount_minor, unit_cost_scaled, status)` |
| 成本分录台账 | `biz_cost_entry` + `biz_cost_entry_layer`，按 document/source line 索引 |
| 金额与数量精度 | `CostMath` 使用 minor（分）与 scaled 数量整数运算，避免浮点误差 |
| 销售成本来源 | 成本台账分录，而非销售金额或收款金额 |
| 应收数据 | 往来单据原始/未结金额；核销直接减少未结 |
| 账龄服务 | 未发现独立正式账龄服务/视图（本轮仅建立隔离契约） |

## 指标状态

| 指标 | 状态 | 说明 |
|---|---|---|
| 销售成本 | FACT_VERIFIED + FORMULA_TESTED + POLICY_PENDING | 台账来源与退货负向恢复已验证；跨期归属与退货时点待政策 |
| 毛利 | FORMULA_TESTED + POLICY_PENDING | 销售额 − 成本；收款不参与；退货冲减口径待政策 |
| 库存周转率 | FORMULA_TESTED + POLICY_PENDING | 显式传入期初/期末与期间；正式平均库存法与统计期间待政策 |
| 应收账龄 | FORMULA_TESTED + POLICY_PENDING | 截止日 − 开票日，未结>0；起算日/节假日/坏账口径待政策 |

均未标记 FORMAL_APPROVED；不得解释为法律或税务合规结论。

## 隔离计算契约

`p5-modern/billing-integration/.../finance/FinanceMetrics.java`（纯 JDK）：
- `salesCost(entries, from, to)`：SALE 正向、RETURN/REVERSAL 负向；期间按过账日期；数量/日期/成本校验；金额 HALF_UP 两位。
- `grossProfit(salesAmount, salesCost)`：拒绝负销售额；注释明确“收款额不参与”。
- `inventoryTurnover(cogs, opening, closing, days)`：平均库存 =（期初+期末）/2；平均为 0 时 `defined=false`。
- `arAging(items, cutoff)`：排除已结清，拒绝未来开票；0-30/31-60/61-90/90+ 分桶。

金标准测试：`FinanceMetricsTest` 6 项（部分/多次出库、退货与冲正、毛利不使用收款、周转边界、账龄核销与非法日期、精度与负值拒绝），全部通过。

## 决策批次（待用户确认）

- D-08 销售成本跨期归属（出库日 vs 过账日）与退货成本恢复时点。
- D-09 毛利是否扣减运费/折扣/税，退货冲减期间。
- D-10 库存周转的平均库存算法（期初期末平均 vs 月度平均）与统计期间。
- D-11 应收账龄起算日（开票日/发货日）、截止日与节假日规则、坏账标记。

在上述确认前，四项指标仅可用于原型分析，不得作为正式财务报表口径。
