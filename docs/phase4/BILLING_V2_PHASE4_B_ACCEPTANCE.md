# Billing V2.0 第四阶段 B 验收报告

验收日期：2026-10-24（Asia/Shanghai）

交付状态：B1–B3 分析引擎、内部调用接口和自动化技术验收已完成，等待用户验收。本轮到 B 停止。

## 1. 基线与开发范围

开工核对结果：

- 阶段三正式标签：`billing-phase3-complete`。
- 标签目标：`f1e7703c30503af443d89c515ad92c2c3db5a1fe`，与用户指定一致。
- 从该提交建立 `phase4-local-intelligence` 分支；开工工作区干净。
- 开工执行 `mvn -B clean verify`：610 项，失败 0、错误 0、跳过 0，构建成功。
- 已阅读并核对阶段四 A 六份设计文档、现有账单/固定账单/统计口径及身份授权链。

本轮交付异常消费识别、疑似重复扣款检测、固定周期支出识别。保持 Java/JavaFX/SQLite 离线架构和 Schema V2。未修改历史迁移、原有财务算法、权限谓词或第三阶段 UI；没有新增网络依赖、服务或完整智能中心页面。

阶段四 A 文档保留原貌，其中的旧测试基线、旧门禁和未来局域网设想属于历史设计记录。当前范围按后续用户授权执行：Windows PC 单机离线；B 之后的阶段尚未执行。

## 2. 实际架构与内部接口

调用入口：`AppServices.intelligenceService().analyzeRisks(actor, requestedRange)`。

数据链为：当前身份 → `AuthorizedAnalysisDataSource` → 原有授权 Service/SQL → 不可变分析记录 → 三个纯计算引擎 → 完成前权限复核 → 统一结果。

- 交易经 `AuthorizedFinanceQueryService.analysisTransactions` 查询，复用 `AuthorizedTxnRepository` 的原有可见性谓词。
- 固定规则经 `FamilyFinanceService.analysisRecurringRules` 查询，复用 `AuthorizedFamilyFinanceRepository` 的原有可见性谓词。
- 交易及规则的安全所有者均由同一条授权 SQL 中的 `resource_access.owner_member_id` 提供；不把可变的记账成员/规则模板成员当作安全所有者。
- 只读取正常支出；引擎再排除不计入统计的记录。转账、收入、余额调整和作废不作为消费证据。
- 输入覆盖请求日期及之前三年；B1 每笔候选实际只使用其前六个完整月建立基线。
- 单次最多读取 100,000 笔授权交易。先计数，再多取一条复核，超过上限明确失败，不静默截断历史。
- 所有算法不依赖数据库、JavaFX、会话或全局应用上下文。架构测试增加了纯计算及禁止网络依赖的检查。
- 门面为同步内部接口；未来 UI 调用须放到后台任务。本轮未增加 UI 调用，因此没有将计算放到 JavaFX Application Thread。

## 3. B1 异常消费识别

算法版本：`anomaly-v1`。

按安全所有者与一级分类分组，使用候选交易所在月份之前六个完整自然月。最低要求为八笔交易且覆盖三个自然月；不足时返回 `INSUFFICIENT_DATA`，不宣称消费正常。

以整数分计算中位数 M、绝对中位差 MAD、Q1、Q3 和 IQR。判定需同时满足：

1. 金额大于 `max(用户绝对提醒线, Q3 + 1.5×IQR, M×用户倍数)`。
2. MAD 大于零时稳健 Z ≥3.5；MAD 为零时使用至少两倍中位数的退化条件。
3. 不属于可见固定规则已确认、且金额在正常波动范围内的支出。

复用既有设置键 `txn.amount.warn.minor` 和 `txn.amount.warn.multiple`。绝对金额只是联合条件之一，不单独决定异常。

置信度：样本至少 20 笔、覆盖六个月且稳健 Z ≥5 时为 HIGH；至少 12 笔、覆盖四个月时可为 MEDIUM；其余达到最低要求的为 LOW，并提示谨慎人工核对。MAD 为零不虚构稳健 Z，最高为 MEDIUM。

结果包含候选金额、基准、分位数、阈值、偏离倍数、样本数、置信度与解释。混合数据充足/不足的分类时，明确列出已评估和暂未判断的数量。输入顺序改变不改变发现顺序或内容。

## 4. B2 疑似重复扣款

算法版本：`duplicate-v1`。

按同账户、同类型、同金额形成候选，按时间与交易 ID 稳定排序。复用 `txn.duplicate.window.hours`，限制在 1–72 小时。每笔只比较后续五个相邻候选，最多输出 1,000 组；证据中说明这些上限。

评分沿用 A 阶段设计：金额 35、账户 20、类型 10；时间差不超过 10 分钟/24 小时/72 小时分别加 20/15/8；备注相似度达到 90%/70%/50% 分别加 15/10/5。HIGH 为至少 85，MEDIUM 为 70–84，LOW 为 60–69。

备注处理完全本地：Unicode NFKC、转小写、空格/标点规范化、常见订单/流水号清理、二元字串 Jaccard。数据库没有独立商户字段，实际依据是备注/交易描述，不虚构商户数据。

为符合本轮“不能把同日正常同额消费一律判重复”的要求，在设计评分之前增加保守门槛：

- 两笔备注非空但相似度低于 50%，不输出候选。
- 任一备注缺失，仅在相隔不超过两分钟时形成 LOW 候选，得分最高 69。
- 历史上相同内容经常在同日多次发生时降分；均为固定账单来源且相隔超过一天时也降分。

上述备注门槛是相对 A 阶段评分草案的明确收紧，不改变原有保存前即时提醒逻辑。

输出两笔交易 ID、金额、时间差、相似度、分数、置信度及逐项理由。只提示人工核对，不删除、合并、作废或修改账单。

## 5. B3 固定周期支出

算法版本：`recurring-v1`。

聚类键为安全所有者、账户、一级分类与规范化备注。备注为空时还要求同金额，置信度最高 MEDIUM。

| 周期 | 日期比较 | 最低样本 |
|---|---|---|
| 每周 | 相邻间隔 5–9 天 | 3 次 |
| 每月 | 从首笔固定自然月锚点推算，容差 ±5 天，保留月末锚点 | 3 次 |
| 每季度 | 从首笔锚点每次加三个月，容差 ±5 天 | 2 次，仅 LOW；3 次以上可提高 |
| 每年 | 从首笔锚点每次加一年，容差 ±7 天，支持 2 月 29 日 | 2 次，仅 LOW；3 次以上可提高 |

月/季/年不逐次从上一笔日期推算，避免日期误差累积。允许实际扣款小幅跨越月界或年界。

金额稳定度为 MAD/中位数：不超过 5% 视为稳定，不超过 15% 可作为浮动固定支出；超过则排除。解释分别记录已有规则覆盖和金额不稳定排除，不把所有无候选情况误称为“已有规则”。

生成前，与当前身份可见的支出固定规则比较安全所有者、账户、一级分类、周期、间隔、备注及金额容差。已存在的规则不再次建议创建，包含已暂停/已结束的可见历史规则。分析只输出候选，不调用创建固定账单接口。

## 6. 统一结果与提醒边界

统一结果包含类型、身份/家庭/成员及日期范围、生成时间、算法版本、状态、结论、数据证据、置信度、反馈状态、建议操作和关联发现。

- 实际返回状态包含 `READY`、`INSUFFICIENT_DATA`、`NO_PERMISSION`、`STALE`、`FAILED`。
- 发现键由算法版本和排序后的关联交易 ID 生成稳定 SHA-256；单轮不产生重复配对。
- 同一输入及相同注入时间的输出可重复；未使用随机财务结果。
- 本轮没有通知推送，也不持久化结果、设置或反馈。重复分析仍会返回尚未处理的同一发现，稳定键用于后续展示排重，不能把它宣称为已实现“忽略”。
- `FeedbackState` 本轮仅产出 `UNREVIEWED`。持久化“忽略/不是重复”需先批准 A 阶段已有的 Schema V3 候选方案；本轮未创建迁移或假按钮。

## 7. 权限与敏感状态验证

每次调用重新读取授权数据，不使用上次身份的输入或结果缓存。计算结束后检查 `SecuritySession.generation` 和当前桌面身份，并再次通过同一授权链读取输入快照：

- 身份切换，或数据/授权发生变化：返回 `STALE`，全部发现及证据清空。
- 退出、停用或会话无效：返回 `NO_PERMISSION`，不暴露旧数量、金额或关联 ID。
- 管理员仍无权默认分析其他成员 PRIVATE；任一配对交易不可见就不输出配对及其数量。
- FAMILY、PERSONAL_SHARED、PRIVATE 沿用阶段二规则；访客只看到家庭公开及明确授权的数据。

11 项真实临时 SQLite 权限集成测试覆盖：私人默认拒绝、显式授权/撤销、切换时清理回调、退出、停用、作废排除、计算中撤销/切换/退出/停用、访客与普通成员矩阵、规则安全归属、输入上限。

测试初次发现夹具误将 FAMILY 账户用于三种账单可见性；现有规则会把共享账户账单统一公开。已改为 PRIVATE 测试账户并保留全部原定权限断言，没有修改业务规则或放宽测试。

返回值是普通不可变数据，不是永久授权凭据。未来 E 阶段展示/持有结果时仍须注册敏感状态清理、检查会话代次，并在展示或查看交易明细时重新授权；本轮不存在可长期展示旧结果的智能页面。

## 8. 测试记录

| 命令/范围 | 测试数 | 失败 | 错误 | 跳过 | 结果 |
|---|---:|---:|---:|---:|---|
| 开工完整 `mvn -B clean verify` | 610 | 0 | 0 | 0 | 成功 |
| 最终算法、权限、架构专项 | 44 | 0 | 0 | 0 | 成功 |
| 独立性能专项 | 3 | 0 | 0 | 0 | 成功 |
| 最终完整 `mvn -B clean verify` | 646 | 0 | 0 | 0 | 成功 |

最终完整命令于 2026-10-24 21:14:12 +08:00 结束，用时 1 分 21 秒；66 份 Surefire XML 合计再次核验为 646 项。性能测试按项目原配置使用 `@Tag("perf")` 单独运行，不与 646 相加冒充一次完整回归。

专项组成：异常 7、重复 8、周期 9、授权集成 11、架构 9。空账本、单条、样本不足、极端金额、正常同额消费、真实重复、跨月/跨年/闰年、日期偏移、已有规则、退款收入排除、转账、作废、输入顺序与固定时间确定性均有固定夹具断言。

复现命令（PowerShell 中属性参数整体加引号）：

```powershell
mvn -B "-Dtest=AnomalyDetectionEngineTest,DuplicateDetectionEngineTest,RecurringExpenseDetectionEngineTest,IntelligenceAuthorizationTest,ArchitectureTest" test
mvn -B "-Dtest=IntelligencePerformanceTest,IntelligenceSqlPerformanceTest" "-Dperf.groups=perf" "-Dperf.excluded.groups=" test
mvn -B clean verify
```

## 9. 性能实测

每档五次；P50 取排序中值，P95 按五次样本的最近秩取最大值。以下仅代表本机合成数据测试，不是任意账本的性能保证。

| 测量范围 | 笔数 | P50 毫秒 | P95 毫秒 |
|---|---:|---:|---:|
| 三引擎纯计算 | 10,000 | 12.441 | 114.824 |
| 三引擎纯计算 | 50,000 | 42.998 | 69.670 |
| 三引擎纯计算 | 100,000 | 87.184 | 109.781 |
| 临时 SQLite 授权读取、三引擎、返回前授权快照复核 | 10,000 | 160.738 | 382.748 |

另有 100,000 笔密集同额候选测试，验证五秒内完成并保持至多 1,000 组结果。所有性能专项通过。

SQLite 测试使用 `@TempDir` 和真实 V2 表，单事务批量构造合法支出及相应权限记录；初始化、登录、种子写入与余额重算不计时。没有把内存测试称为十万笔 SQLite 全链路测试，也没有测量或宣称峰值内存结果。

## 10. 修改文件

实现提交共 40 个文件，以下为完整清单；另有本报告和 `docs/phase4/README.md` 两个交付文档。

```text
.gitignore
src/main/java/com/billing/app/AppServices.java
src/main/java/com/billing/domain/AuthorizedRecurringRuleView.java
src/main/java/com/billing/domain/AuthorizedTxnView.java
src/main/java/com/billing/intelligence/IntelligenceService.java
src/main/java/com/billing/intelligence/data/AnalysisDataLimitException.java
src/main/java/com/billing/intelligence/data/AuthorizedAnalysisDataSource.java
src/main/java/com/billing/intelligence/engine/AnomalyDetectionEngine.java
src/main/java/com/billing/intelligence/engine/DuplicateDetectionEngine.java
src/main/java/com/billing/intelligence/engine/RecurringExpenseDetectionEngine.java
src/main/java/com/billing/intelligence/model/AnalysisDataset.java
src/main/java/com/billing/intelligence/model/AnalysisRecurringRule.java
src/main/java/com/billing/intelligence/model/AnalysisResult.java
src/main/java/com/billing/intelligence/model/AnalysisScope.java
src/main/java/com/billing/intelligence/model/AnalysisStatus.java
src/main/java/com/billing/intelligence/model/AnalysisTransaction.java
src/main/java/com/billing/intelligence/model/AnalysisType.java
src/main/java/com/billing/intelligence/model/AnomalyFinding.java
src/main/java/com/billing/intelligence/model/Confidence.java
src/main/java/com/billing/intelligence/model/DuplicateFinding.java
src/main/java/com/billing/intelligence/model/Evidence.java
src/main/java/com/billing/intelligence/model/FeedbackState.java
src/main/java/com/billing/intelligence/model/Phase4BRiskAnalysis.java
src/main/java/com/billing/intelligence/model/RecurringCadence.java
src/main/java/com/billing/intelligence/model/RecurringExpenseFinding.java
src/main/java/com/billing/intelligence/support/FindingKeys.java
src/main/java/com/billing/intelligence/support/RemarkNormalizer.java
src/main/java/com/billing/intelligence/support/RobustStatistics.java
src/main/java/com/billing/repository/AuthorizedFamilyFinanceRepository.java
src/main/java/com/billing/repository/AuthorizedTxnRepository.java
src/main/java/com/billing/service/AuthorizedFinanceQueryService.java
src/main/java/com/billing/service/FamilyFinanceService.java
src/test/java/com/billing/arch/ArchitectureTest.java
src/test/java/com/billing/intelligence/AnomalyDetectionEngineTest.java
src/test/java/com/billing/intelligence/DuplicateDetectionEngineTest.java
src/test/java/com/billing/intelligence/IntelligenceAuthorizationTest.java
src/test/java/com/billing/intelligence/IntelligencePerformanceTest.java
src/test/java/com/billing/intelligence/IntelligenceSqlPerformanceTest.java
src/test/java/com/billing/intelligence/IntelligenceTestData.java
src/test/java/com/billing/intelligence/RecurringExpenseDetectionEngineTest.java
```

## 11. Git、构建与数据安全

- 实现检查点：`7d3dc489c2917b3611037d04aae94bed809828de`，`feat(phase4): implement authorized offline risk detection`。
- 本报告与索引单独提交；交付文档检查点可用 `git log -1 -- docs/phase4/BILLING_V2_PHASE4_B_ACCEPTANCE.md` 查询，避免报告自引用哈希。
- 最终构建产物：`target/billing.jar`，SHA-256：`56C106501016C7C6CB9DAFF84388EE8115D5B00C29EC0ED8D93D80D07755A0F6`。本轮未替换正式启动目录中的阶段三 JAR。
- 提交前 `git diff --check` 与暂存区检查通过；敏感路径、私钥及常见访问令牌扫描无命中。
- 无真实 SQLite、WAL/SHM、备份、日志、用户配置、密钥或真实凭据进入提交。测试凭据仅用于隔离的合成身份，不是产品初始密码；不记录其值于报告。
- 数据库、运行目录和日志忽略规则持续有效。原有 `data/` 规则曾连带忽略新增 Java 包，已仅对 `src/main/java/com/billing/intelligence/data/*.java` 增加精确例外；包内数据库文件仍被忽略，所有必要源文件均已核验纳入提交。
- 阶段四 A 六文档与原标签相比未改变；只为索引追加本轮实际授权/交付记录。历史 V1/V2、POM 与 UI 资源无差异。
- 新模块日志仅记录算法版本、授权行数、结果数、耗时与错误类型/编号；不记录金额明细、备注、账户/成员姓名或会话凭据。
- 原始测试输出保留在本地被忽略的 `build-phase4-b-focused.log`、`build-phase4-b-perf.log`、`build-phase4-b-verify.log`；日志不入 Git。

## 12. 已知限制与验收意见

1. “忽略/不是重复”及跨启动提醒去重没有持久化，需先批准 Schema V3；本轮只有稳定发现键和未处理状态，没有宣称反馈已实现。
2. 五个邻近候选与 1,000 组输出上限可能漏掉极密集历史中的远邻重复；备注门槛也会保守漏报。疑似结果始终需要人工确认。
3. 固定账单来源降分是保守启发式，本轮未读取 `recurring_occurrence` 的精确期次关联。
4. 周期聚类使用规范化备注精确分组；额外非周期消费、备注变化、缺失期次或金额大幅变化可能使整组不满足周期条件。历史规律不能证明订阅目前仍在继续。
5. 现有模型没有独立退款类型或退款关联；按既有收入记录的退款被排除，未擅自实现退款抵扣或更改财务口径。
6. 输入上限和三年回溯控制本轮资源占用；超过上限需缩小范围。十万笔 SQLite 全链路及峰值内存未宣称验收。
7. 本轮只交付内部接口和测试。完整 JavaFX 智能中心、展示时再次授权及用户反馈交互属于后续经批准的 E 阶段。

技术意见：B1–B3 本轮核心计算、授权边界和回归门禁已通过，可提交用户验收。以上边界应随结果向后续调用方保留。本轮立即暂停，不进入 C/D/E/F 或第五阶段。
