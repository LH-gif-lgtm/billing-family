# P4_R4_TEST_REPORT

## 1. 全量回归

```text
mvn -B clean verify
Tests run: 1178, Failures: 0, Errors: 0, Skipped: 9
BUILD SUCCESS
Total time: 5:05
```

9 个跳过：7 个 GUI E2E（需环境变量）+ 2 个既有备份迁移测试。

## 2. 新增测试

| 测试 | 数量 | 覆盖 |
|---|---:|---|
| `MergedRefundTest` | 5 | 合并退款、分配、冲正、异常、幂等、并发 |
| `QualityWorkflowTest` | 3 | 待检转仓、破损、取消、重复质检、并发、转仓撤销阻断 |
| `ReturnRefundReconciliationTest` | 1 | 净数量、库存、成本、AR/AP、质量、资金独立复算 |
| `FundFlowPerformanceTest` | 1 | 1000/5000/10000 流水 Repository 查询 |
| `ClosureV14MigrationTest` | 1 | V13→V14 旧数据保留、新表/列可用 |
| `TradeGuiE2ETest` | 7 方法 | 7 个独立 GUI 场景 |
| `TradeReturnLifecycleTest` | 7 | 原有退货/退款回归 |

## 3. GUI 单独执行

```text
合并退款/质检：1/1 PASS，77.13 s
R4 退货退款：1/1 PASS，63.40 s
45+45+45+45 分页：1/1 PASS，24.33 s
10000 资金流水性能：1/1 PASS，10.68 s
采购/销售/付款回归：3/3 PASS，153.9 s
```

## 4. 性能数据

```text
Repository 1000：2/1/1 ms
Repository 5000：3/6/5 ms
Repository 10000：6/12/12 ms
GUI 10000：绑定重建 106 ms；资金页签 894 ms；堆增量 20,971,520 B
```

## 5. 结论

```text
普通回归：PASS
R4/R1 业务测试：PASS
7 个 GUI 场景：PASS
V13→V14 迁移：PASS
```
