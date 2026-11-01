# PHASE 5 架构

> 基线：`488713a` / Schema V2
> 状态：P5-1 已落地底层；P5-2 UI 未开始。

## 1. 分层

```text
ReportController (P5-2)
  → ReportViewModel (P5-2，异步/筛选状态)
    → ReportQueryService（actor 显式传入）
      → FamilyFinanceService（授权 totals/category/member/budget）
      → AuthorizedFinanceQueryService（授权交易读取，账户流在服务层汇总）
        → AuthorizedFamilyFinanceRepository / AuthorizedTxnRepository
```

- 不在 ReportQueryService/UI 写 SQL。
- 不调用旧 `ReportService`/`DashboardService`/`StatsQueries`。
- `AccessContext` 由 UI 点击/刷新时捕获，显式传入；后台任务不得重新读取当前会话。

## 2. 报表契约

| 类型 | 职责 |
| --- | --- |
| `ReportRequest` | 类型、期间、自定义范围、比较方式、分类维度、TOP N；不携带 actor |
| `ReportPeriod` | 本月/上月/本季/上季/本年/上年/自定义；前一期/去年同期 |
| `ReportMetadata` | 标题、范围、比较期、生成时间、actor identity/member、可见范围/口径 |
| `ReportResult<T>` | READY/EMPTY/INSUFFICIENT_DATA/NO_PERMISSION/FAILED + data/message |
| `ReportSummary` | 收支合计、平均单笔、比较 |
| `ReportComparison` | 当前/比较期、差额、百分比（零/负基数不可用）、availability |
| `CategoryReport` | 一级分类金额/笔数/占比、前一期、变化；TOP N + 其他 |
| `MemberReport` | 成员收入/支出/净额/占比、前一期、变化 |
| `AccountFlowReport` | 可见收入/支出/转入/转出/调整/笔数、当前余额、期间可见流水是否完整 |
| `BudgetVarianceReport` | 预算/已用/剩余/比例/等级/偏差/超支 |
| `AnnualReport` | 年度汇总、12 个月、分类/成员/账户/预算结构 |

## 3. 账户资金流

- 账户列表来自 `FamilyFinanceService.accounts(actor,false)`。
- 交易来自 `AuthorizedFinanceQueryService.exportTransactions(actor, query, 20_000)`；只汇总 actor 可见行。
- 收入/支出只计 `countsInStats()`；转账按源/目标账户计入转入/转出；`excludeFromStats` 计入调整。
- `periodComplete=false` 是当前保守语义：没有证明“账户全部流水可见”，因此不提供期初/期末反推，也不允许用当前余额减可见流水。
- P5-3 可增加“是否存在隐藏交易”的只读布尔检查，但仍不返回隐藏金额；本阶段不新增 SQL/仓储。

## 4. 日期与比较

- 所有范围左闭右开查询（`[from 00:00, to+1 00:00)`）。
- 季度为自然季度；自定义前一期为同天数连续区间；同比为同日历范围去年。
- 百分比仅在比较期基数为正时计算；零基数、无数据、负基数均返回不可用而不是 0%。
- `ReportQueryService` 使用注入 `Clock`，不在核心逻辑散布 `LocalDate.now()`。

## 5. 依赖边界

- 报表模型在 `com.billing.report`，只依赖 domain，不依赖 UI/SQL。
- 报表服务在 `com.billing.service`，依赖现有授权服务。
- 旧服务标记历史/测试专用；架构测试 `T-Arch-13` 阻止 UI 调用。
- Schema V2 不变；无新表/字段/索引。

## 6. 待 P5-2/P5-3 补充

- `ReportController`/`ReportViewModel`、异步任务、取消、旧结果丢弃。
- 账户期的期初/期末与隐藏交易完整性检查。
- 报表级导出/打印管线。
- 10 万笔查询计划与性能优化。
