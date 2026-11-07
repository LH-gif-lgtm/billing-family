# P4_R3_TEST_REPORT

## 1. 全量回归

```text
mvn -B clean verify
Tests run: 1155, Failures: 0, Errors: 0, Skipped: 5
BUILD SUCCESS
总时间: 5:05
```

5 个 skipped：

- 2 个既有跳过；
- 采购 GUI；
- 销售 GUI；
- 供应商付款/统一结算 GUI。

三个 GUI 方法均已单独执行：

```text
采购：1/1 PASS（Maven 总耗时 1:06）
销售：1/1 PASS，60.40 s
付款/结算：1/1 PASS，35.52 s
```

## 2. 新增测试

| 测试类 | 方法数 | 内容 |
|---|---:|---|
| `SupplierPaymentLifecycleTest` | 3 | 部分付款、多应付、预付款、冲正、异常、并发、分页 |
| `SettlementPerformanceTest` | 1 | 5000 AR + 5000 AP + 1000 资金流水分页 |
| `TradeGuiE2ETest` 付款方法 | 1 | 真实 JavaFX 付款/核销/资金/往来/对账 |

全量从 1150 增至 1155。

## 3. 覆盖

### 应付/付款

- 应付原额、已付、已退、已抵销、未付。
- 两张应付、两次付款、多次部分核销。
- 预付款/未分配付款。
- 付款备注审计。
- 付款幂等。
- 停用供应商/资金账户。
- 超额、零、负数、跨供应商。
- 并发放款核销。
- 冲正恢复应付和资金净额。
- 25 张应付分页（20 + 5）。

### 应收/收款

- 5000 张应收分页。
- 销售三次出库三张应收。
- 两次收款、四次核销。
- 跨客户/超额/并发核销。
- 收款备注审计。

### 资金/往来/对账

- 统一资金流水五类来源。
- 资金账户净额。
- 往来中心。
- 应收/应付/资金对账。
- `OPENING_BALANCE_UNCONFIRMED`。

### 权限

- 未绑定/停用/冒用 operatorId。
- 付款/收款/核销 Service 权限。
- 停用主体/账户拒绝。

## 4. 性能

```text
PERF arCount=5000 ms=5 apCount=5000 ms=3 fundPage=20 ms=2
```

## 5. 采购/销售回归

- 全量 1155 通过。
- 采购 GUI 单独通过。
- 销售 GUI 单独通过。
- 既有 `TradePayableRefundTest`、`TradeF2Test`、`TradeAccountingOperationEventTest` 均通过。

## 6. 结论

```text
全量回归：PASS
新增 Service 测试：PASS
三个 GUI 门禁：PASS（单独执行）
性能基线：PASS（Service 分页）
测试删除/弱化：无
```
