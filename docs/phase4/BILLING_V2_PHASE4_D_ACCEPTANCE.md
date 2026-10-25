# 第四阶段 D — 月度财务总结与健康指标 技术验收报告

> 范围：D1 月度财务总结引擎（summary-v1）+ D2 财务健康指标引擎（health-v1）。
> 本轮为纯本地计算引擎：无 UI（阶段 E）、无 Schema V3、无网络、无新增持久化。
> 验收基线：`mvn -B clean verify` **728 项测试，0 失败 0 错误**（4C 后置稳定性收官 709 + 本轮新增 19）。
> 工作起点：安全检查点 `85877c4`（标签 `billing-phase4c-stability-checkpoint`）。

---

## 1. 开工检查记录

- 分支 `phase4-local-intelligence`，HEAD `85877c4`，工作区干净，检查点标签在位。
- 已通读 docs/phase4/ 全部 11 份文档；公式与口径以
  [BILLING_V2_PHASE4_ALGORITHM_SPEC.md](BILLING_V2_PHASE4_ALGORITHM_SPEC.md)
  §1/§8/§9 为准（summary-v1 七段式总结、health-v1 六指标、**第一版不合成综合健康分**）。
- 已复核 B/C 验收报告与稳定性/安全收尾报告；确认既有安全遗留项仍按登记保留（见 §8）。
- 既有复用盘点：`AuthorizedAnalysisDataSource`（授权数据边界）、`PlanningDataset`
  （12 个月窗口 + 预算 + 规则 + 期次）、`runAuthorized`（快照→计算→身份复查→重读比对→STALE）、
  `FinancialForecastEngine` / `AnomalyDetectionEngine` / `DuplicateDetectionEngine`、
  `RobustStatistics`、`FamilyFinanceService` 的 `saveBudget` / `createRecurringRule` /
  `generateDueRecurring` / `confirmRecurring`。

## 2. D1 月度财务总结引擎（summary-v1）

**入口**：`IntelligenceService.monthlySummary(actor, PlanningTarget)` →
`AnalysisResult<MonthlySummary>`；引擎 `MonthlySummaryEngine`（纯函数，无仓储依赖）。

**输入**：一次授权读取的复合快照 `SummarySnapshot(PlanningDataset, AnalysisDataset 风险窗口)`——
规划快照经 `PlanningTarget` 过滤（12 个月窗口 + 预算 + 规则 + 期次），风险窗口为三年内
授权支出（供异常/重复引擎建立基线）。STALE 复检对复合快照整体判等。

**产出结构**（`MonthlySummary`）：实际收入/支出/结余、收入与支出的环比
（`MonthDelta`：绝对变化必有，百分比仅在有可比基数时存在）、前三支出分类及占比、
已确认固定支出及环比、预算执行（`BudgetExecution`）、最多 3 条异常/重复提醒、
月底预测（`Optional<MonthForecast>`）、固定模板句子 `List<SummarySection>`
（每句带 evidence key：`summary.month.totals / deltas / top-categories / fixed /
budget / reminders / forecast / suggestions`）。

**实际与预测的边界（任务书三-硬性要求）**：预测只存在于 `forecast` 字段与
`summary.month.forecast` 句子中，句子强制携带「预测值，非实际」；实际收支字段
绝不包含任何预测金额。历史不足 3 个完整月或本月不足 3 天时，预测句明确写
「暂不可用」，只展示已发生金额。

**固定支出口径**：按<b>账期（到期日）</b>归属月份，仅统计 `CONFIRMED` 期次，
金额取确认入账的真实账单（而非规则金额）；待确认草稿与 recurring-v1 识别候选一律不计入。

**提醒口径**：直接引用 anomaly-v1 / duplicate-v1 的 finding 与 reason 文本
（不重新实现识别逻辑），按总结口径二次过滤（`PlanningTarget.includes` + 月份），
排序：置信度降序 → 类型 → findingKey，取前 3 条。重复扣款只携带通过口径检查的
交易编号，防止把不属于该口径的账单编号带入证据。

**空月份**：状态 READY，句子如实写「没有任何计入统计的收入或支出记录」——
收支为 0 是真实事实，不伪装成数据不足，也不编造趋势。

## 3. D2 财务健康指标引擎（health-v1）

**入口**：`IntelligenceService.healthIndicators(actor, PlanningTarget)` →
`AnalysisResult<HealthReport>`；引擎 `HealthIndicatorEngine`。

每个指标按任务书要求携带七要素：名称、公式、统计范围、数据来源、数值结果
（基点，万分之一）、数据充足度（`SUFFICIENT / INSUFFICIENT`）、可解释的评级依据。

| 指标 | 公式（与算法规范 §9 一致） | 不适用条件（→ INSUFFICIENT） |
| --- | --- | --- |
| 储蓄率 | (本月收入−本月支出) ÷ 本月收入 | 收入 ≤ 0；允许负值不截 0 |
| 收支结余率 | (本月收入−本月支出) ÷ 本月支出 | 支出 = 0 |
| 固定支出率 | 已确认固定支出 ÷ 本月总支出 | 支出 = 0；未确认候选不计入 |
| 预算执行率 | 计入预算的支出 ÷ 预算额 | 无适用预算；优先总预算，否则汇总分类预算，不双重计数 |
| 支出趋势变化 | 最近 3 完整月支出中位数 ÷ 前 3 完整月中位数 − 1 | 完整月 < 6 或前段中位数为 0 |
| 支出波动程度（v1 增补） | 完整月支出序列 MAD ÷ 中位数 | 完整月 < 3 或中位数为 0 |
| 消费集中程度（v1 增补） | 本月前三分类合计 ÷ 本月总支出 | 支出 = 0 |
| 目标完成率 | 已储蓄 ÷ 目标 | **v1 明确数据不足**：储蓄目标尚未接入授权分析数据源 |

- 评级分档全部写死在引擎内并在验收报告中公开（例如储蓄率 ≥20% 充足 / 0–20% 略有结余 /
  <0 入不敷出；预算执行率评级直接沿用预算自身 warn/alert/severe 提醒线）。
  增补的波动/集中两指标用 `RobustStatistics` 同族稳健统计，不覆盖规范既有公式。
- **不合成综合健康分**（规范 §9 明文）；报告 explanations 强制携带免责声明：
  指标只反映本系统定义的收支管理情况，不代表家庭真实财富状况或个人信用。
- 全部指标不可用时整体返回 `INSUFFICIENT_DATA`（findings 为空）；部分可用时返回
  READY，不可用项逐项标注原因。

## 4. 算法一致性与共同口径

- **只复用不重写**：月底预测直接调用 forecast-v1；异常/重复直接调用 B 引擎；
  预算执行口径抽为 `BudgetExecutionCalculator`（summary 与 health 共用同一实现）；
  月度收支谓词抽为 `MonthFlow`（countsInStatistics + INCOME/EXPENSE，转账、余额调整、
  作废账单天然排除）；比例计算复用 `RobustStatistics.scaledRatio`，新增
  `signedScaledRatio`（带符号比例，BigInteger 精确整数运算，向零取整）。
- **精确计算**：金额全程整数分 + `Money`；百分比最后一步才转文本（基点 ÷ 100 格式化）。
- **确定性**：固定时钟下同数据同版本结果逐字段相等（测试 `stableFixedClockProducesIdenticalResults`）。
- **架构约束**：T-Arch-09（金额换算集中）与 `intelligenceEnginesArePure` 全部保持绿色；
  预算阈值比较采用与 forecast-v1 相同的 BigInteger 写法。

## 5. 权限隔离与缓存安全（任务书六）

- 数据只经 `AuthorizedAnalysisDataSource` 授权边界读取；家庭口径只聚合
  `visibility=FAMILY`，个人口径只聚合 `owner=自己 且 visibility≠FAMILY`
  （`PlanningTarget.includes`，与 B/C 完全一致）。
- **私人授权不改变归属**：管理员即使被临时授权查看成员私人账单，其个人/家庭总结
  也不包含该账单（测试 `familyMonthlySummaryNeverExposesMembersPrivateDataEvenWhenGranted`）。
- 授权撤销/成员切换/退出登录/身份不匹配在计算中发生时，整份结果作废
  （STALE / NO_PERMISSION），findings 清空、样本数归零——复用 `runAuthorized` 的
  重读比对与身份复查，成员切换触发敏感状态清理（测试断言监听器确实触发）。
- 总结句子不含成员姓名；聚合类句子不携带交易编号（下钻走授权聚合），
  提醒类句子只携带通过口径检查的编号。

## 6. 数据库与离线要求（任务书七）

- 无新增表、无迁移、无 Schema V3；未触碰 V1/V2 迁移脚本；无持久化用户反馈。
- 纯本地确定性规则，无网络调用、无遥测、无外部 API（架构测试保持绿色）。

## 7. 自动化测试与性能

**专项测试**（`Phase4DSummaryHealthTest`，18 项，固定时钟 + 临时 SQLite + 合成数据）：
空账本（总结如实为零 / 健康整体数据不足）、单月与环比（上月为 0 只显示绝对变化）、
多月环比与趋势、前三分类精确占比（300/200/100 → 5000/3333/1666 基点）、
总预算优先且沿用自身提醒线（85% → WARNING）、分类预算汇总不双重计数（未设预算的
支出不计入）、固定支出只计已确认期次且用真实账单金额（确认 ¥32 而非规则 ¥30）、
预测标注且不并入实际、退款按收入不抵扣支出、转账与作废账单排除、跨年环比（−75%）
与闰月 2 月 29 日、个人/家庭口径互斥（证据编号集合互斥）、私人授权不改变归属、
异常/重复提醒进入总结且按口径过滤、撤销/切换/登出/身份不匹配、固定时钟结果稳定。

**性能**（`Phase4DPerformanceTest`，1 项）：经生产服务逐笔写入 **9,570 笔**账单
（写入 15,011 ms，单独计量不计入引擎），`monthlySummary` **719 ms**、
`healthIndicators` **194 ms**（预算 30,000 ms，余量约 40 倍）；
合计金额分毫验证（300 笔 ¥10 = 300,000 分）。数据点已记录，作为后续优化基线。

**全量回归**：`mvn -B clean verify` → **Tests run: 728, Failures: 0, Errors: 0**（709 基线 + 19）。

## 8. 安全审计与遗留问题（任务书九，如实保留）

本轮**未发现可确认的严重可利用风险**，未触发暂停条款。以下遗留项保持登记，
不得视为已解决：

1. **Mimosa git hook 通道 `scanner_enobufs` 未修复**：预提交门禁仍无完整扫描结论
   （本轮提交依旧出现该提示）。复现方式与绕行通道（MCP 作业接口）记录在
   [BILLING_V2_PHASE4_C_STABILITY_ACCEPTANCE.md](BILLING_V2_PHASE4_C_STABILITY_ACCEPTANCE.md) §2。
2. **深度扫描结果为 `inconclusive`（部分覆盖）**：338 文件全解析但威胁模型与调用图
   部分覆盖——它是风险输入，**不是完整安全认证**。
3. **依赖公告命中包的准确身份尚待确认**：封存工件未含包名；人工佐证最可能对应
   commons-compress 1.25.0（见 §9），对应关系仍是推断。
4. **开发工具 HIGH finding 已人工裁定（不适用）**：`tools/ui-capture/postprocess.py:109`
   的裁定记录保留在稳定性验收报告 §3，不删除、不改写。

## 9. 依赖风险核对（任务书二·特别检查）

- **依赖路径**：`org.apache.poi:poi-ooxml:5.2.5 → org.apache.commons:commons-compress:1.25.0`
  （`mvn dependency:tree` 实测）。
- **实际可达功能**：导入向导解析 xlsx 时经 POI 触达；D1/D2 新引擎不直接使用该库。
- **受影响公告**：官方安全页证实 1.25.0 受 CVE-2024-25710（DoS，影响 1.3–1.25.0）、
  CVE-2024-26308（DoS/OOM，1.21–<1.26.0）等 4 条公告影响，修复版本 1.26.0。
  均为 DoS 级，需恶意构造的压缩包；离线单机场景下最坏影响是打开恶意 xlsx 时应用
  挂起/内存耗尽，无数据外泄面。
- **升级方案与兼容性风险**：将 commons-compress 显式升到 1.26.x（或 1.27.x）——
  POI 5.2.5 官方兼容 1.26.x（其自身传递依赖即该线）；风险主要是 zip 处理行为微调，
  需要用导入向导的 xlsx 回归用例（`ImportExportServiceTest` 等）验证后方可合入。
  **按任务书要求本轮未执行批量升级**——升级属独立依赖验证专项，待批准后单独进行
  并附回归证据。

## 10. 修改文件与 Git 检查点

**新增（模型/引擎/支撑/测试）**：

- `intelligence/model/`：`MonthDelta`、`CategoryShare`、`SummarySection`、
  `BudgetExecution`、`SummaryReminder`、`MonthlySummary`、`SummaryInputs`、
  `HealthIndicator`、`HealthReport`
- `intelligence/engine/`：`MonthlySummaryEngine`（summary-v1）、`HealthIndicatorEngine`（health-v1）
- `intelligence/support/`：`MonthFlow`（共同月度收支口径）、
  `BudgetExecutionCalculator`（预算执行口径唯一实现）
- `test/intelligence/`：`Phase4DSummaryHealthTest`（18 项）、`Phase4DPerformanceTest`（1 项）

**修改**：`intelligence/model/AnalysisType`（+MONTHLY_SUMMARY、+HEALTH_INDICATOR）、
`intelligence/IntelligenceService`（+monthlySummary、+healthIndicators、复合快照读取）、
`intelligence/support/RobustStatistics`（+signedScaledRatio，既有方法未动）、
`docs/CHANGELOG.md`、本文档。

**Git 检查点**：见本报告提交记录（代码 + 报告各自成提交）；工作区交付时干净。

## 11. 后续遗留问题

1. hook 通道扫描门禁未闭环（§8.1）——待扫描器修复或通道替代方案确认。
2. commons-compress 升级专项（§9）——待专项批准，附 xlsx 回归证据。
3. 储蓄目标接入授权分析数据源（health-v1 目标完成率目前明确数据不足）——
   需新增授权查询，属独立小专项。
4. 阶段 E 的智能财务中心页面（UI 接入 D1/D2 结果）——本轮未动，等待验收后开工。

---

**结论**：D1/D2 达到技术验收标准——功能完整、口径与 B/C 一致、权限隔离经测试钉住、
全量 728/728。**按任务书十一，本轮到此暂停，等待验收。**
