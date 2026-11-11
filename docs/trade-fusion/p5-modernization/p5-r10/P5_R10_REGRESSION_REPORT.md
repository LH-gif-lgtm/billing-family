# P5-R10 回归报告

正式与原型分开记录，不混算。

## 原型（p5-prototype）

```text
mvn -o -B -f p5-prototype/pom.xml verify（P5_PROTOTYPE_STAGE=true）
Tests run: 46, Failures: 0, Errors: 0, Skipped: 0
BUILD SUCCESS
```

构成：`PrototypeStageTest` 13（真实 JavaFX）+ `DecisionEngineTest` 12 + `ReportEngineTest` 9 + `SyntheticBoundaryTest` 11 + `PrototypePerformanceTest` 1。

关键性能输出：

```text
PERF decision-10k safety=[21,8,8]ms forecastRepeat=[773,753,755]ms
PERF stage-decisions-overview 39 ms
PERF stage-decisions-safety 8 ms
PERF stage-report-1500 57 ms
PERF report-10k 46 ms
```

## 正式工程

```text
mvn -B clean verify
Tests run: 1297, Failures: 0, Errors: 0, Skipped: 21
BUILD SUCCESS（5:27）
```

与 R8/R9 基线逐项一致；正式模块零改动、零新增迁移；Schema 保持 V17。

## 隔离边界

`SyntheticBoundaryTest` 11 项全部通过：原型主代码仍无 `com.billing.*`、`java.sql`、网络、文件 IO、ProcessBuilder、LOCALAPPDATA、billing.db 引用；数据提供器缺失时不会回退正式数据库。

## 既有能力回归

- R8：场景切换、智能分析、全局搜索、驾驶舱待办、性能基准。
- R9：17 个报表数据集、设计器、方案管理、权限、千级分页。
- R10：新增 8 个数据集后仍复用同一引擎；R9 的 9 项引擎测试与 Stage 报表测试全部通过。
