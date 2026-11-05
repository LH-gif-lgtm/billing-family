# P3-B SECURITY REVIEW — 库存成本引擎

- 日期：2026-11-05
- 工具：Mimosa depth=deep
- 结论：**本次扫描 0 findings、0 受影响依赖包**；只代表本次范围。

## 1. 扫描凭据

```text
scanId       scan-2026-11-05T10-55-02.934Z-86c4acf28bb5
seal         sha256:b8e8e00bac2578c1d11f2b453bac478e7671b016f1cecc4ae4cc2378051d1779
depth        deep
findingCount 0
packagesScanned 13
matchedAdvisories 0
```

重点文件：

- `trade/cost/CostMath`
- `TradeCostRepository` / `TradeCostService`
- `TradeCostAdjustmentService` / `TradeCostReconciliationService`
- `TradeDocumentService` 成本调用点
- `V9__p3_cost_engine.sql`
- `TradeCostEngineTest`

## 2. 安全设计

| 风险 | 处理 |
| --- | --- |
| 成本计算溢出/浮点误差 | 全整数 + BigDecimal HALF_UP；不使用 double |
| 超额出库/负库存 | 成本池/层条件更新；不足抛异常并回滚过账 |
| 重复成本结转 | 成本分录唯一键 `(line,direction,version)`；幂等重放跳过 |
| 算法变更覆盖历史 | 分录固化 algorithm/version；有库存禁止切换 |
| 成本调整越权 | Service 层 `INVENTORY/EXECUTE`；期间 OPEN；幂等；审计 |
| SQL 注入 | 全部参数化；动态分支改为固定字面量 |
| 真实数据误结转 | 只用临时测试库；正式政策/历史成本 BLOCKED |
| 成本与库存不一致 | `TradeCostReconciliationService` 数量/金额对账 |

实现中 Mimosa 写入钩子两次拦截动态 SQL 分支（PRAGMA、层金额调整）；已改为固定字面量 +
参数绑定，最终扫描 0 findings。

## 3. 未覆盖

- 税务/运费/进口成本分摊；
- FIFO 已消耗来源层退货/撤销的复杂更正；
- 真实历史期初成本；
- 凭证/总账（P3-C/D）；
- 0 findings 不等于绝对安全，仍需真实数据演练。
