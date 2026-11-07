# P4_R1_TEST_REPORT

## 定向

```text
FxmlLoadTest / DesignSystemTest     PASS
TradeIdentityServiceTest            4 PASS
TradeMasterDataCrudTest             2 PASS
TradeOrderApprovalSeparationTest    1 PASS
```

## 全量

```text
mvn -B clean verify
BUILD SUCCESS
Tests run: 1132, Failures: 0, Errors: 0, Skipped: 2
Total time: 4:22 min
```

## 未覆盖

- 真实 GUI 点击/截图
- 两身份登录审核
- 并发收货/重复收货 GUI
- 库存/成本/应付 GUI 对账
