# Billing V2.0 本地智能分析架构及数据流方案

## 1. 架构原则

1. 授权先于查询，而不是读全量后在 Java 内过滤。
2. 算法是纯计算，不直接访问 SQLite，不直接写预算、固定账单或交易。
3. 写操作继续走现有 `FamilyFinanceService`、事务、审计和二次验证。
4. 分析结果带身份范围、算法版本和数据充足度，可判断是否过期。
5. 所有时间通过 `Clock` 注入。

## 2. 建议包结构（设计，不代表已创建）

```text
com.billing.intelligence
├─ IntelligenceService                 统一门面与任务编排
├─ model
│  ├─ AnalysisResult / AnalysisScope / Evidence
│  └─ AnomalyFinding / DuplicateFinding / Forecast ...
├─ engine
│  ├─ AnomalyDetectionEngine
│  ├─ DuplicateDetectionEngine
│  ├─ RecurringExpenseDetectionEngine
│  ├─ CategoryRecommendationEngine
│  ├─ FinancialForecastEngine
│  ├─ BudgetSuggestionEngine
│  ├─ MonthlySummaryEngine
│  └─ FinancialHealthEngine
├─ data
│  ├─ AuthorizedAnalysisDataSource     只暴露已授权分析数据
│  └─ AnalysisTransaction              最小化字段 DTO
├─ cache
│  └─ SessionScopedAnalysisCache
└─ feedback
   └─ IntelligenceFeedbackService
```

引擎类不依赖 Repository、JavaFX 或全局 `AppContext`，输入输出均为不可变对象，便于固定数据测试。

## 3. 与现有结构的接合点

- 身份入口：`SecuritySession.requireCurrent()`。
- 活跃会话校验：`AuthenticationService.requireActiveSession()`。
- 单资源校验：`AccessControlService.requireView/requireModify()`。
- 授权 SQL：扩展 `AuthorizedFamilyFinanceRepository` 或新增同层级的 `AuthorizedAnalysisRepository`，复用同一可见性谓词。
- 交易查询：可在 `AuthorizedFinanceQueryService` 增加面向分析的游标/分页读取，不能调用 `TxnRepository.search()`。
- 聚合：已有 `FamilyFinanceService.totals/categoryTotals/dailyTotals/memberTotals` 可直接复用。
- 预算采纳：`FamilyFinanceService.saveBudget()`。
- 固定账单采纳：`FamilyFinanceService.createRecurringRule()`。
- 缓存清理：注册 `SecuritySession.onClearSensitiveState()`。

`StatsQueries`、`ReportService`、`DashboardService` 是 V1 兼容服务，其中部分方法没有 `AccessContext`。现有生产 UI 已主要改走 `FamilyFinanceService`，但阶段四禁止依赖这些无身份入口。后续可在阶段三/四边界完成弃用标记，不能为了智能分析继续扩大它们的使用面。

## 4. 授权分析数据源

建议最小 DTO 字段：

```text
txnId, ownerMemberId, txnType, amountMinor,
accountId, categoryId, rootCategoryId,
txnTime, normalizedRemark, source, recurringRuleId(optional)
```

当前交易表没有 `recurringRuleId`，只有 `recurring_occurrence.confirmed_txn_id` 可反向关联；查询实现可 LEFT JOIN 获取，不修改历史交易。

数据源方法必须显式接收 `AccessContext`、`DateRange`、类型和分页游标。SQL 在数据库层连接 `resource_access` / `privacy_grant`；结果只能包含当前身份可见交易。为了控制内存，历史扫描以稳定的 `(txn_time,id)` 游标分批读取。

## 5. 数据流

```mermaid
flowchart LR
    UI[JavaFX 智能财务中心] -->|当前会话 + 请求| F[IntelligenceService]
    F --> S[会话与授权校验]
    S --> Q[AuthorizedAnalysisDataSource]
    Q --> DB[(SQLite V2/V3)]
    Q --> E[纯算法引擎]
    E --> R[AnalysisResult + Evidence]
    R --> C[会话级缓存]
    C --> UI
    UI -->|用户确认采纳| W[现有 FamilyFinanceService]
    W --> A[事务 + 审计 + 二次验证]
    A --> DB
```

任何下钻操作都从 UI 回到授权 Service 重新查询，不把缓存里的 ID 当作授权证明。

## 6. 运行与线程模型

- JavaFX Controller 只启动 `Task`/`Service`，不在 Application Thread 上跑 SQL 或统计。
- 单账本同一时刻最多一个重型全量分析任务；用户再次点击时取消旧任务或复用相同请求。
- 数据库读取按分页短查询完成，不开启长时间写事务。
- 任务完成后只在 JavaFX 线程更新 Observable 状态。
- 页面离开、成员切换、退出、恢复数据库时立即取消任务；迟到结果通过 session generation 检查后丢弃。

## 7. 统一错误与状态

- `INSUFFICIENT_DATA`：样本不足，显示需要多少数据。
- `NO_PERMISSION`：不展示数量、金额或资源是否存在。
- `STALE`：授权或数据在计算期间变化，提示重新分析。
- `FAILED`：展示友好错误编号；技术异常进入日志。
- `READY`：带生成时间和数据范围。

失败不能回退为全量未授权查询，也不能用上一次其他身份的结果顶替。

## 8. 可观测性

允许记录：模块、算法版本、耗时、读取行数、状态、finding 数量。禁止记录：PIN/密码/sessionId、完整备注、账户名、成员姓名、金额明细。必要时对 finding key 只记录前 8 位。

## 9. 性能方案

- 候选生成优先使用 SQL 时间/账户/金额索引缩小集合，算法层只做相似度和稳健统计。
- 增量刷新按交易最大 `updated_at/id` 判断；第一版可先安全地全量重算当前窗口，不以错误增量换速度。
- 性能测试单独使用 `@Tag("perf")`，与当前 Maven 默认排除性能测试的配置一致。
- 目标数据集：1 万、5 万、10 万笔；记录 P50/P95 耗时和峰值内存。
