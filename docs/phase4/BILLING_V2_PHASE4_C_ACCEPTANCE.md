# 第四阶段 C — 技术验收报告（候选）

> 状态：**技术验收候选（Technical Acceptance Candidate）**。
> 本报告记录阶段 C 三个模块的实现与验证结果；产品级验收（含 UI 接入，阶段 E）尚未发生。
> 恢复与审计过程见同目录 [BILLING_V2_PHASE4_C_RECOVERY_AND_AUDIT.md](BILLING_V2_PHASE4_C_RECOVERY_AND_AUDIT.md)。

- 日期：2026-10-24
- 分支：`phase4-local-intelligence`
- 技术检查点：`be05b73`（fix(phase4c): make the authorization seed fixture respect unique account names）
- WIP 恢复点：`be731cf`（wip(phase4c): checkpoint uncommitted phase 4C work before fixture repair）

---

## 1. 交付范围

| 模块 | 引擎 | 版本 | 交付内容 |
| --- | --- | --- | --- |
| 智能分类推荐 | `CategoryRecommendationEngine` | `category-v1` | 按历史备注/交易描述的整数相似度评分推荐分类；最低支持 3 笔、精确匹配歧义拒绝、分差阈值 10 分、最多 3 条建议 |
| 月末财务预测 | `FinancialForecastEngine` | `forecast-v1` | 本月已发生收支 + 未来固定收支 + 历史非固定支出稳健区间的月末总额/结余预测，附预算风险提示 |
| 智能预算建议 | `BudgetSuggestionEngine` | `budget-v1` | 按互不重叠的一级分类、基于最近 3~6 个完整自然月的整数稳健统计（P60/MAD）给出下月分类与总预算建议 |

三个引擎均为**纯计算**：输入是由 `AuthorizedAnalysisDataSource` 从既有 SQL 授权边界构建的不可变数据集，
输出是不可变的 `AnalysisResult`。引擎不接触数据库、JavaFX、会话或全局上下文，
**不修改任何真实账单、余额或预算**（结果说明中亦明确提示用户这一点）。

## 2. 权限与隐私

- 数据只来自 `AuthorizedFinanceQueryService` / `FamilyFinanceService` 的授权查询，
  引擎入口 `scoped(PlanningDataset, target)` 会按 `PlanningTarget`（PERSONAL / FAMILY）
  对交易、规则、预算、期次**再次过滤**——不依赖上游是否已经过滤。
- 历史无独立商户字段：推荐与去重使用备注/交易描述的规范化文本（`RemarkNormalizer`）。
- 新模块日志只记录算法版本、授权行数、结果数、耗时与错误类型/编号；不记录金额明细、备注、账户/成员名称。

## 3. 审计结论（对照任务书检查清单）

| 检查项 | 结论 | 依据 |
| --- | --- | --- |
| 私人数据权限隔离 | ✅ | 引擎入口二次过滤 + `IntelligenceAuthorizationTest`（访客矩阵、私人默认拒绝、显式授权/撤销、切换/退出/停用清理） |
| 金额计算 | ✅ | 全程 `Money`（long minor）与整数统计（`RobustStatistics`）；仅 `RemarkNormalizer` 用一个 double 计算相似度百分比（非金额） |
| 转账 | ✅ | `isIncomeOrExpense()` 排除转账；转账账单不进入任何统计样本 |
| 作废 | ✅ | `countsInStatistics()` 排除作废与非统计账单 |
| 退款 | ⚠️ 有意为之 | 退款保留在收入口径、不抵扣支出；预算引擎发现疑似退款（备注含"退款/退货/冲销/refund"）时**明确提示人工核对**，不做静默抵扣。模型没有退款关联字段（B 验收已声明） |
| 样本不足 | ✅ | 明确降级为 `INSUFFICIENT_DATA` 并给出人话原因：预测需 ≥3 个有支出的完整历史月且本月已过 3 天；预算需 ≥3 个有支出记录月；推荐需 ≥3 笔同类型支持 |
| 固定账单重复预测 | ✅ | 已确认/跳过/过期的期次被抑制；与本月"同账户+类型+分类+金额+规范化描述"的手工账单疑似预缴亦保守排除，排除数写入解释 |
| 闰年 / 跨月 / 跨年 | ✅ | 全部使用 `YearMonth` / `lengthOfMonth()` / `atEndOfMonth()`；历史窗口要求整月落在已加载范围内 |
| 结果可解释性 | ✅ | 每个结果带 `explanations`（方法与边界）、`facts`（范围/窗口/方法/限制）、`Evidence`（样本数、方法标签、全量证据 id）；置信度明说"经验范围，不是保证或统计置信区间" |
| 不修改真实账单 | ✅ | 纯函数；结果说明含"预测不会修改实际账单、余额或预算" |
| 授权撤销后的结果隔离 | ✅ | 每次分析都从授权查询重建数据集；授权测试覆盖"计算中撤销/切换/退出/停用" |
| 完全离线 | ✅ | 包内 0 网络引用；架构测试含禁止网络依赖的检查 |
| 溢出与健壮性 | ✅ | 金额累加用 `Math.addExact`；预算引擎将 `ArithmeticException` 转换为可读的 `FAILED` 结果（"请缩小分析范围后人工制定预算"） |

## 4. 测试

| 命令 | 数量 | 失败 | 错误 | 跳过 | 结果 |
| --- | --- | --- | --- | --- | --- |
| `mvn -B test -Dtest=Phase4CAuthorizationTest` | 14 | 0 | 0 | 0 | ✅ |
| `mvn -B clean verify`（全量） | **701** | 0 | 0 | 0 | ✅ BUILD SUCCESS |

- 修复前基线：701 项中 2 项错误（`Phase4CAuthorizationTest.seed` 重复创建同名启用账户）。
- 修复：账户名按 seed 调用序号确定性唯一（`预测隔离测试账户-1/-2/-3`）；断言不受影响
  （引擎按**交易可见性**过滤证据，与账户身份无关）。
- 修复后该类 14/14 通过；全量 701/701 通过。

## 5. 已知限制（承继 B 阶段验收，未在本轮改变）

1. "忽略 / 不是重复"及跨启动提醒尚未持久化（需批准 Schema V3）；本轮只有稳定发现键与未处理状态。
2. 五个最近候选与 1,000 组输出上限可能漏掉极密集历史中的远期重复；备注泛化同样保守。
3. 固定账单来源降分为保守权宜，本轮未读取 `recurring_occurrence` 的精确期次关联。
4. 周期聚类使用规范化备注精确分组；非周期消费、备注变化、缺失期次或金额大幅变化可能使整组不满足周期条件。
5. 模型没有独立退款类型或退款关联；按既有收入记录的退款被排除于支出统计之外，未实现退款抵扣或更改财务口径。
6. 输入上限与三年回溯控制本轮未做资源占用验收；十万笔 SQLite 全链路及峰值内存未验收。
7. 本轮只交付内部接口与测试；JavaFX 智能中心、展示时的再次授权及用户反馈交互属于阶段 E。

## 6. 结论

阶段 C 三个模块达到**技术验收候选**标准：功能完整、权限隔离与离线约束满足、
701 项回归全绿、已知限制如实登记。
是否进入阶段 D（家庭月度总结与财务健康指标）由用户另行授权。
