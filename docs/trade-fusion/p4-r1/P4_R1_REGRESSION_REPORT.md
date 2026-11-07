# P4_R1_REGRESSION_REPORT

- 命令：`mvn -B clean verify`
- HEAD：`01316e7` 起（本轮提交前）
- 结果：

```text
BUILD SUCCESS
Tests run: 1131, Failures: 0, Errors: 0, Skipped: 2
Total time: 4:05 min
```

## 与上轮比较

```text
上轮：1125 / 0 / 0 / 2
本轮：1131 / 0 / 0 / 2
新增：6
```

新增测试：

- `TradeIdentityServiceTest`：4
- `TradeMasterDataCrudTest`：2

减少：0；跳过：仍 2（符号链接）。

## 未覆盖

- 采购 GUI E2E
- 真实窗口截图/DPI
- 采购自审阻断（未实现）
- 并发收货/并发编辑
- 生产迁移

```text
全量回归：PASS（1131/0/0/2）
P4-R1 功能验收：PARTIAL/BLOCKED
```
