# P4_R1_TEST_REPORT

## 定向

```text
TradeIdentityServiceTest            4 PASS
TradeMasterDataCrudTest             2 PASS
TradeOrderApprovalSeparationTest    1 PASS
```

## 全量

```text
mvn -B clean verify
BUILD SUCCESS
Tests run: 1132, Failures: 0, Errors: 0, Skipped: 2
Total time: 4:18 min
```

## 未覆盖

- GUI 采购 E2E
- 并发绑定/并发收货
- 会话撤销与写操作竞争
- 截图/DPI
