# P5-R11 测试报告

## R11 模块（独立构建）

```text
mvn -o -B -f p5-modern/pom.xml verify
billing-ui-kit      Tests run: 2, Failures: 0, Errors: 0
billing-integration Tests run: 24, Failures: 0, Errors: 0
合计 26 / 26 BUILD SUCCESS
```

构成：KitShowcase 2；BusinessFlow 5；ContractPermission 9；ReportContract 8；IntegrationPerformance 2；ShowcaseStage 2。

## 原型

46 / 46（Stage 13 + 决策 12 + 报表 9 + 边界 11 + 性能 1），本轮未改动原型源码。

## 正式工程

`mvn -B clean verify` → `Tests run: 1297, Failures: 0, Errors: 0, Skipped: 21`，BUILD SUCCESS（5:2x），与 R10 基线一致。

## 性能

```text
PERF integration-10k runs=[76, 23, 24] p50=24.0ms p95=76.0ms
PERF integration-adapter-2000x2 43-49 ms
```

不同构建分开记录；未删除任何既有测试。
