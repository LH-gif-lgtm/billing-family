# P4_R3_PERFORMANCE_REPORT

## 1. 测试

`SettlementPerformanceTest`：

- 5,000 张应收。
- 5,000 张应付。
- 1,000 笔收款/资金流水。
- 共 10,000 张历史业务单据 + 1,000 资金流水。
- 临时 SQLite 测试库，固定 SQL 批量插入，不连接真实账本。

## 2. 实测

```text
PERF arCount=5000 ms=5 apCount=5000 ms=3 fundPage=20 ms=2
```

含义：

- 应收总数 + 第 249 页（offset 4980，20 条）：5ms。
- 应付总数 + 第 249 页：3ms。
- 统一资金流水 offset 980，20 条：2ms。

## 3. GUI 观察

- 付款 GUI E2E：3 笔付款、2 张应付，总耗时 35.52s（包含启动、真实登录、控件操作、截图）。
- 销售 GUI E2E：3 张应收、2 张收款、4 次核销，60.40s。
- 采购 GUI E2E：1:06（Maven 总耗时）。
- 未做 1000 笔资金流水下的真实 GUI 首开计时。

## 4. 内存

- 测试 JVM 未 OOM。
- 未接入 JFR/堆采样，不能给出具体峰值内存。
- 本轮不宣称内存指标通过。

## 5. 结论

```text
应收分页：PASS（5ms/5000）
应付分页：PASS（3ms/5000）
资金流水分页：PASS（2ms/1000）
GUI 小样本：PASS
1000 笔统一流水 GUI 首开：NOT_VERIFIED
内存峰值：NOT_VERIFIED
```
