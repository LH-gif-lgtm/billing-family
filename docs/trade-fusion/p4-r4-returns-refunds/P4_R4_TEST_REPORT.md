# P4_R4_TEST_REPORT

## 1. 全量回归

```text
mvn -B clean verify
Tests run: 1164, Failures: 0, Errors: 0, Skipped: 6
BUILD SUCCESS
Total time: 4:32 min
```

跳过 6 个：4 个 GUI E2E（需环境变量）和 2 个既有备份迁移测试。

## 2. R4 新增/扩展

- `TradeReturnLifecycleTest`：7 个测试，0 失败。
- `ReceiptAllocationTest`：3 个测试，新增收款 DB 分页。
- `TradeGuiE2ETest`：新增退货退款闭环；视觉矩阵扩展到 16 张。
- `TradeReturnLifecycleTest` 覆盖：采购退货、销售退货、供应商退款、客户退款、质量处置仓、退货冲正、退款前置校验、异常数量/跨来源/停用主体。

## 3. GUI 单独执行

```text
R4 退货退款：1/1 PASS，59.99 s
采购回归：1/1 PASS
销售回归：1/1 PASS
付款/结算回归：1/1 PASS
三个回归合计：3/3 PASS，149.4 s
```

## 4. 性能

- R3 基线：5000 应收 + 5000 应付 + 1000 资金流水；分页 5/3/2 ms。
- R4 新增：无独立性能测试。
- 1000 笔资金流水 GUI 首开、内存峰值：`NOT_VERIFIED`。

## 5. 结论

```text
普通回归：PASS
R4 业务测试：PASS
R4 GUI E2E：PASS
大数据 GUI 性能：NOT_VERIFIED
```
