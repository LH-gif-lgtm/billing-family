# Billing V2.0 第四阶段 F 最终综合验收报告

验收记录日期：2026-10-25；事实更正：2026-10-26（Asia/Shanghai）
当前状态：保留算法、权限、UI 自动化、性能及截图的历史验收记录；**当前 Git ref 中不存在 `billing-phase4-complete`，正式封存待用户最终确认**。安全全量扫描与发布前人工检查边界仍保留。第13节原“正式封存”陈述已明确更正，不作为标签、授权或标签目标回归的证明。

最新复核：2026-10-26 20:02:56，`mvn -B clean verify` **783 项，失败0、错误0、跳过0，BUILD SUCCESS**。新增2项首页真实皮肤文字对比度测试与6项隔离启动器测试；下文775项为历史验收记录。详见[审查后定向修复报告](BILLING_V2_PHASE4_POST_REVIEW_REPAIR.md)。本次并未补齐全量安全扫描或系统级DPI人工门禁。

## 1. 结论与执行边界

- 本轮最终 `mvn -B clean verify`：**775 项，失败 0、错误 0、跳过 0，BUILD SUCCESS**。
- 独立性能专项：6 项通过；真实 Stage 截图工具：1 项通过、34 张 PNG。不同命令的数字不相加冒充一次完整回归。
- 本轮发现的明确权限/状态/计算/对比度缺陷已定向修复并回归。没有修改真实账本、数据库结构、历史迁移、阶段二权限规则或第三阶段设计体系。
- 没有开发第五阶段，没有新增网络接口、云端 AI、同步服务；**没有更新 `dist/Billing`，没有创建 `billing-phase4-complete`**。
- 技术意见：可提交用户复核本轮代码及截图；**不建议在 Mimosa 扫描缺口和已知依赖风险尚未处理或正式接受前，宣称第四阶段已全面安全封存**。

## 2. 开工核实与 B–F 状态

| 项目 | 现场核实 |
| --- | --- |
| 分支 / 开工 HEAD | `phase4-local-intelligence` / `2ba11c15c01b6c4528a8c8fe70de215dc3887de7` |
| 工作区 | 开工时干净；本轮变更独立提交 |
| 第三阶段标签 | `billing-phase3-complete` → `f1e7703c30503af443d89c515ad92c2c3db5a1fe`，未变动 |
| E 实现 / 视觉资料 | `c279ccf` / `2ba11c1` 均存在 |
| A 设计 | 六份设计文档与 README 完整保留；未用历史记录代替当前代码检查 |
| B / C / D / E | 验收报告及 E 视觉精修报告均存在；八类引擎、五 Tab 中心与首页洞察已实现 |
| F | 本报告、定向修复、测试和实际截图；安全全量扫描与用户封存审批仍待完成 |
| 开工回归 | `mvn -B verify`：743/0/0/0，20:00:10 完成，1:44；该次不是 clean verify |
| 数据库 | `SCHEMA_VERSION=2`；临时库真实执行 V1/V2 迁移；V1/V2 脚本与封存前一致 |
| 工具链 | Oracle Java 21.0.11、JavaFX 21.0.12、SQLite JDBC 3.53.4.0、Maven 3.9.9、JUnit 5.12.2；Windows 11 amd64 |

原 `PROJECT_STATUS.md` 的“D/E/F 未开始”和产物一致描述已过时，现更新当前有效状态，历史验收段落不改写。

## 3. 缺陷及本轮修复

| 编号 / 级别 | 发现与处理 | 验证 |
| --- | --- | --- |
| F-01 P1 | 家庭公开口径原风险入口未传 scope；新增 scope-aware 风险入口，在算法前过滤，同时保留 B 的授权集合 API | 中心 scope 隔离、C/D 权限测试 |
| F-02 P1 | 首页以全库条数作完成结果缓存指纹，漏掉编辑、作废、授权及时间变化；删除全库计数和完成缓存，只合并相同在途请求 | 金额编辑但数量不变、乱序回调、退出清理 |
| F-03 P1 | 可变请求身份字段及“计算完成到显示”窗口可能接受旧结果；捕获不可变 actor/generation/scope/ticket/service，显示前再验授权与数据版本 | 可控回调队列、同连接与外连接更新、撤权/停用/退出测试 |
| F-04 P1 | 已确认固定期次用到期月或草稿金额计实际支出；改按关联、授权、正常且计入统计的真实 EXPENSE 及其入账日期；排除缺失、收入、转账、作废与统计排除 | D 新增跨月、编辑类型、缺失/排除等回归 |
| F-05 P1 | 父子分类预算重复汇总、单项阈值丢失及分项风险被整体比例掩盖；分母去重，逐预算保留阈值，摘要区分汇总使用率与最严重分项 | 预算计算 6 项、D 总结/健康集成 |
| F-06 P1 | 手工同额周支出可能抵扣未来周；预付匹配限定到期前三天且晚于上期到期日，保留不确定说明 | 预测新增“前一周正常付款”“早周付款”回归 |
| F-07 P2 | 分类类型显示英文枚举；内部值不变，显示完整中文，最小宽度 150；未改分类算法 | 150% 字号实际截图与 UI 几何测试 |
| F-08 P2 | 软件版本有三套硬编码；POM 为软件版本唯一来源，注入版本资源及 JAR Manifest，AppVersion 统一供状态栏/设置/CLI使用，打包脚本从同资源读取数字版本 | AppVersionTest + 实际 JAR 资源/Manifest 核对 |
| F-09 P2 | 数据不足/失败被显示为无风险；各模块状态分开，明确历史周期候选不等于本月实际收支 | 四种 unavailable 状态、历史有周期而本月无收支截图 |
| F-10 P1 | 真实截图发现深色“重新分析”实际文本节点黑字；仅在 intelligence-page 作用域引用既有主题 token | 深色真实文本对比度断言 ≥4.5；新截图 |

`AnalysisRevision` 是只读、不对用户展示的变更标记：授权门面先检查活动会话，仓储读取同连接 `total_changes()` 与 `pragma_data_version`，并不读取未授权业务行或条数，不新增表。数据库中任意提交变化会保守地使在途结果 STALE；代价是无关设置变化也可能要求重算，不会继续显示旧敏感数字。

## 4. 八类能力验收矩阵

固定标准数据以代码夹具保存：`IntelligenceTestData`、各引擎测试内不可变数据、C/D 临时 SQLite fixture，以及新增 F 性能/截图夹具。使用固定 2026-10-20 时钟与明确金额、日期、成员和可见性，非随机结果。

| 能力 / 版本 | 主要核实 | 测试依据 |
| --- | --- | --- |
| 异常 / anomaly-v1 | 同成员同类历史、最小 8 笔/3 月、MAD/IQR、极端金额、零 MAD、固定支出排除、样本不足、排序稳定 | AnomalyDetectionEngineTest 7 项 |
| 重复 / duplicate-v1 | 账户/金额/类型/时间/备注综合判断；正常同额支出误报边界；解释、置信度和邻近候选上限 | DuplicateDetectionEngineTest 8 项 |
| 周期 / recurring-v1 | 周/月/季/年、月底与闰年、日期偏移不累计漂移、金额浮动、已有规则排除、不自动创建 | RecurringExpenseDetectionEngineTest 9 项 |
| 分类 / category-v1 | 精确/规则解释、冲突不强推、停用分类、未来样本排除、个人习惯隔离、用户自主保存 | CategoryRecommendationEngineTest 12 项 |
| 月底 / forecast-v1 | 实际与未来金额分离、范围预测、月初月末/闰年、未来交易不作实际、固定支出不重复、保守预付匹配 | FinancialForecastEngineTest 17 项 |
| 预算 / budget-v1 | 完整历史月、极端月稳健处理、家庭/个人区分、总额与分类不重复、建议不写库 | BudgetSuggestionEngineTest 14 项；预算执行另 6 项 |
| 总结 / summary-v1 | 精确实际金额、退款沿既有收入口径、环比/前分类、跨年闰月、固定实际归属、授权重读 | Phase4DSummaryHealthTest（与健康合计 22 项） |
| 健康 / health-v1 | 独立固定公式、不合成综合健康分；零分母/缺失预算明确不足；储蓄目标完成率继续不足，不编造值 | 同上，实际健康页与展开依据截图 |

金额使用 Money/整数分、精确比例运算；备注相似度的浮点比率不是金额计算。算法输出保留版本、时间、证据、状态和解释。没有自动新增账单、修改余额、创建固定规则或覆盖预算。持久“忽略误报”及 Schema V3 仍未批准、未实现。

## 5. 冷启动、连续操作与竞态

`Phase4EIntelligenceUiTest` 26 项，新增 `Phase4FAnalysisRevisionTest` 5 项；B/C/D 授权回归共同覆盖：

- 空账本首次进入、六个完整月历史的首查无需预热，连续三次刷新结果一致。
- 五 Tab 快切、在途重复刷新合并；scope 切换不借用另一口径缓存。分析中 scope/刷新按钮禁用，任务完成可切换。
- 通过真实后台任务完成后暂扣回调、再按逆序释放，验证旧身份结果不能覆盖新身份。
- 计算/显示期间切成员、退出、撤销授权或收回公开可见性、编辑或作废交易后，拒绝旧金额与提醒。
- 同连接写入、外连接提交、停用会话均有明确断言；STALE/NO_PERMISSION 不渲染成 0 风险。
- 控制用回调队列、CountDownLatch 和后台工作线程闸门；不以随机 sleep 判定测试成功。界面等待有明确状态条件和超时。

E 曾出现的“第一次历史月为 0”在本轮固定夹具中未复现；不能追认旧现象根因或称它是偶然。本轮增加首查一致性及完整加载后才渲染的回归门禁，作为持续监测项。

测试契约调整说明：首次完整回归 775 项有 1 项旧 C 测试期望 INSUFFICIENT_DATA，但 F 的更严格在途撤权策略返回 STALE。现该测试保留撤权前后“零样本、零 ID”检查，计算中的结果精确要求 STALE，额外要求 findings 为空；没有改成宽松 OR、删除用例或放宽隐私断言。

## 6. 权限与数据安全

- 管理员、成员、访客、个人及家庭公开口径均通过既有授权门面；管理员身份本身不授予他人私人交易访问权。
- 显式授权与撤销使用真实 grant ID，测试先证明可见、再撤销并证明 detail/count/evidence 立即拒绝或清空。
- 中心和首页均在发起及回调复核 actor/generation/service/revision；旧 Tab 结果和推荐回调不能恢复旧身份内容。壳层切换仍清理页面缓存。
- B 原 API 分析“当前可授权集合”，中心个人口径只取本人、家庭口径只取 FAMILY。首页风险为当前授权集合，月底预算风险明确走 FAMILY；不凭管理员角色读取他人 PRIVATE。
- 导入测试删除“已经结束也算观察到后台拦截”的捷径：闸门扣住后台任务时必须仍在确认阶段、关闭被拦、数据库零写入；释放后核对真实 2000 笔。
- Schema、迁移、角色规则、账单/转账/备份恢复核心不变；完整原有回归继续运行。

## 7. 实际 UI 证据

[截图及尺寸/哈希索引](../screenshots/phase4-final-acceptance/README.md)。共 34 张，全部来自真实 FXML + JavaFX Stage、临时 SQLite 与合成数据，非设计图或静态预览。

- 五 Tab：每页 1586×992 浅色/深色、1280×800 普通/150% 大字号。
- 1440×900 概览及家庭公开口径；建议、健康展开依据。
- 分类推荐滚动到表单的 1280×800 大字号中文下拉框。
- 首页洞察：1586×992 浅色、1280×800 深色/大字号，金额不被洞察遮挡，详情入口真实导航。
- 空账本、访客无个人数据、退出无权限、历史周期与本月空收支、数据库不可用失败反馈。

实际观察：金额与中文类型完整，深色按钮可读，卡片/字体沿用现有暖系设计；小窗口和大字号通过内部滚动访问后续内容。展开按钮与 Tab 保持由专项测试覆盖。

边界：这些是 Scene 内容区的原始像素截图，尺寸逐张核对，不是整屏/含系统边框截图，也不是系统 DPI 物理截图。本轮未重新做 Windows 系统级缩放设置或全应用人工点击验收，**150% 指应用字号，不冒充新一轮原生 DPI 认证**。页面 Scene 尺寸也不等于带 240px 侧栏的整壳外框尺寸；专项另验证了 1040px 内容区的大字号下拉框。完整桌面壳人工走查仍建议作为发布前检查。

## 8. 性能与响应

命令：

```text
mvn -B "-Dtest=Phase4FPerformanceTest,IntelligencePerformanceTest,IntelligenceSqlPerformanceTest,Phase4CPerformanceTest" "-Dperf.groups=perf" "-Dperf.excluded.groups=" test
```

6/0/0/0，BUILD SUCCESS，21:30:54 完成，15.836 秒。门限未放宽：B/C 每次 5 秒，D 30 秒；F 的 FX 响应要求小于 1 秒。

下表为真实授权 SQLite → 后台任务 → FX 完成回调单次耗时（毫秒；不是纯引擎耗时）：

| 真实笔数 | B 风险三引擎 | 分类 | 预测 | 预算 | 总结 | 健康 | 最大 FX 探针延迟 ms | JVM 堆采样最大字节 |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| 0 | 16 | 2 | 4 | 4 | 16 | 7 | 2.244 | 250086176 |
| 100 | 9 | 4 | 5 | 5 | 14 | 11 | 2.217 | 85978624 |
| 1000 | 19 | 15 | 17 | 17 | 37 | 18 | 0.156 | 186641920 |
| 10000 | 151 | 137 | 138 | 145 | 310 | 145 | 0.399 | 278318160 |

100+ 夹具各含 13 条独立备注的真实月周期序列，其余数据覆盖全年；总笔数由授权 count 验证。不用不满足周期要求的四日间隔数据冒充 READY。首次性能夹具因此失败，已修夹具且保留原 READY/时间断言。

更大规模纯引擎：B 三引擎组合 100000 行五次 p50/p95=79.074/103.659ms；C 分类 18.581/33.688ms、预测 16.782/20.366ms、预算 29.852/32.613ms。真实 SQL 10000 行五次：B p50/p95=185.398/423.945ms；C 分类165.759/190.315、预测165.614/187.753、预算160.608/176.270ms。

既有 D 大账本测试在最终完整回归中测得总结419ms、健康174ms。峰值列是定时采样的 JVM 全堆（包含同进程此前分配/GC），不是操作系统 RSS 真峰值，不据此宣称精确内存上限；未专项测量 CPU 峰值。计算线程断言非 JavaFX Application Thread，20ms 心跳及最终 FX 闸门均响应。

## 9. 依赖与安全治理：分级结论

### 9.1 已验证

2026-10-25原验收的 runtime 解析：POI/OOXML 5.4.1、XMLBeans5.3.0、commons-compress **1.27.1**、commons-io2.18.0、commons-lang3 **3.18.0**、commons-codec1.17.1、Log4j API/SLF4J桥2.24.3、Logback core/classic1.5.8、Jackson2.17.2。随后 `0cc0897` 将 Logback core/classic 升至1.5.13；当前版本以POM与实际依赖解析为准。JavaFX/SQLite/JUnit 版本见 §2。没有引入网络库或 Log4j Core。

- 开工实际 compress1.26.2，已包含 2024 两项 DoS 修复；不能用旧 dist 的1.25.0推断源码仍受影响。[Apache Compress 公告](https://commons.apache.org/proper/commons-compress/security.html)
- 进一步发现 POI5.2.5 对重复 OOXML ZIP 条目处理存在已确认问题，升级5.4.1，并随其兼容线采用 compress1.27.1、XMLBeans5.3.0、IO2.18.0及Log4j2.24.3。新增测试用真实工作簿加重复 worksheet 条目，**实际 ExcelParser 拒绝**；原 XLS/XLSX/CSV 导入、撤销和导出回归均保留。[Apache POI 官方安全公告及版本说明](https://poi.apache.org/)
- lang3固定3.18.0覆盖已披露的长类名递归问题；未宣称项目原来存在可利用入口。[Apache Lang 变更记录](https://commons.apache.org/proper/commons-lang/changes.html)
- POM仅统一单一版本来源；实际 JAR Manifest 与资源均为 `2.0.0-phase4-rc1`，Schema仍为2。打包脚本版本读取已测文本契约，但本轮**未执行打包或升级正式启动目录**。

### 9.2 人工评估与已知风险

Logback1.5.8 属已知公告受影响版本：CVE-2024-12798/12801在1.5.13修复。当前配置无 scan、if、include、DOCTYPE 或网络接收器，无 Spring/Janino，未发现正常业务输入到日志配置的攻击链；这不是“组件无漏洞”的证明。攻击者能替换日志配置/启动参数的条件风险仍登记，发布前应评估日志组件安全升级与兼容性。[Logback 官方历史通告](https://logback.qos.ch/news-archive.html)

**收尾更新（交付检查点后）**：Logback 已升级至 **1.5.13**（classic/core 同步，单一路径解析），
升级覆盖已登记的 **CVE-2024-12798、CVE-2024-12801** 两条2024公告；这不表示 Logback 的全部历史或后续风险均已闭合。原交付记录称升级后全量 `mvn -B clean verify` 为 **775/775**，该陈述不等于在不存在的封存标签上完成了回归；可复核的本地构建记录及其适用提交应分别登记。

未确认当前正常导入/UI输入存在剩余可直接利用的高危生产依赖链；该结论只是人工可达性评估，不替代漏洞库全量扫描。Excel 恶意文档造成 CPU/内存压力的泛化风险也不能由一项 ZIP 测试完全排除。

### 9.3 尚未验证

- 当前工具中没有可调用的 Mimosa 扫描器，仓库无启用的 Git pre-commit 扫描器，不能通过伪造命令标成已扫描。
- 最新本地旧报告（2026-10-25 10:49:39.944Z，revision为开工HEAD）仍是 **inconclusive / partial**，包含 `changed_file_unreadable` 与 `project_check_failed`，不是本轮提交的全量安全证明。
- `scanner_enobufs` 遗留通道未证明修复；个别 hook_status 的 clear/complete 不覆盖项目级扫描。本轮全量漏洞数据库扫描、最终正式打包产物依赖扫描均未完成。

### 9.4 补充（交付收尾时补扫）：MCP 通道深度扫描结果

上文 §9.3 所述"当前工具中没有可调用的 Mimosa 扫描器"是撰写时的工具边界；交付收尾时
通过 MCP 作业通道对**本轮提交后的工作区**完成了一次 deep 扫描（2026-10-25）：

- scanId：`scan-2026-10-25T15-34-49.749Z-ea4c88effce9`；
  封印：`sha256:7c8a791ecac563ceaaa6bbd1543d8b30873bb142fedfeca0b628a633eb48fab7`。
- 源文件 **364/364 全部解析**（无截断、无读失败、无解析失败）；威胁模型枚举与
  调用图/跨文件可达性仍为部分覆盖——**结论等级仍是 inconclusive/partial，
  不是完整安全认证**，与 4C 收尾报告同口径。
- Findings：**1 条 HIGH**（`tools/ui-capture/postprocess.py:109`，CLI 参数 →
  `Image.open` 的 path-traversal 链）——与 4C 安全收尾登记的是同一项，
  已有人工裁定记录：开发者本机截图工具、唯一调用点传入常量路径、不存在受攻击者
  控制的输入，**不适用**；本轮无新增 finding。
- 依赖离线公告：命中 1 包 / 4 条。封存工件不含包名明细，身份无法直证；与 §9.2
  已登记的 Logback 1.5.8（两条已披露公告）情形吻合，按既有登记处理，不在此宣称闭合。
- git hook 通道 `scanner_enobufs` 仍未修复——预提交门禁缺口照旧保留。

本节不改变 §10 的门禁结论：安全封存仍待用户评审接受，或补齐剩余扫描。

### 9.5 收尾二（封存前复核）：依赖公告完整裁定与批量修复

§9.3 的"1包/4公告"含糊项在封存前复核中**彻底查明**。根因与结果：

- **查询方法修正**：OSV/GHSA 的 Maven 包名必须用完整 `groupId:artifactId` 坐标——
  短名查询返回空（OSV）或被 API 忽略返回生态全量列表（GHSA affecting 参数）。
  早期"1包/4公告"与"4 个依赖有匹配"均因此失真。
- **完整坐标 OSV 查询结果（证据：`docs/phase4/osv-advisories/osv-full-coordinate-query.json`）**：

| 依赖（封存前版本） | 受影响公告数 | 最高危 | 修复版本 |
| --- | --- | --- | --- |
| ch.qos.logback:logback-core 1.5.13 | **4**（"1包/4公告"即此） | CVE-2025-11226 任意代码执行（文件处理） | 1.5.19 ~ 1.5.34 |
| com.fasterxml.jackson.core:jackson-databind 2.17.2 | **12** | 多态反序列化绕过 / 特定类型反序列化 / DoS | 2.18.8 ~ 2.22.3 |
| com.fasterxml.jackson.core:jackson-core 2.17.2 | 4 | 异步解析器数字长度绕过 / ReDoS | 2.18.6 ~ 2.22.3 |
| org.apache.logging.log4j:log4j-api 2.24.3 | 1 | CVE-2026-49844 浮点编码 | 2.25.5 |
| org.apache.commons:commons-compress 1.27.1 | 0 | — | — |

- **最小修复（本提交）**：logback 1.5.13→**1.5.34**、jackson 2.17.2→**2.18.11**（databind/core/annotations/jsr310 统一）、
  log4j-api 钉住 **2.25.5**（dependencyManagement 统一传递路径）。全部为同线补丁升级。
- **升级后 OSV 复查**：8 个关键依赖（含 lang3/compress）**全部 0 条公告**
  （证据：`docs/phase4/osv-advisories/` 查询记录与 GHSA 原始响应）。
- **可达性裁定**：Jackson 唯一入口 `infra/Json`（审计快照与列映射配置，**自己生成、自己读回**），
  未启用多态类型处理、不用异步解析器、不解析外部 JSON——公告中的反序列化攻击链**无可达入口**；
  logback 配置固定于 classpath，无外部配置加载。裁定为"版本受影响但无可达链"，仍按最小修复闭合。
- **升级后回归**：全量 `mvn -B clean verify` **783/783** 通过（含 xlsx/CSV 导入导出与审计回归）。

### 9.6 收尾二：真实桌面复核（隔离现场）

隔离应用（`target/seal-isolated`，合成账本，非真实账本）以真实桌面操作复核，截图
`docs/screenshots/phase4-final-acceptance/manual-review/`（11 张）：

- **已由实际桌面操作验证**：PIN 设置页与设置流程（合成 PIN，仅属于隔离测试账本）、
  登录成功进入主界面、命令面板（Ctrl+K）导航至智能中心、智能中心空态与
  「数据不足」徽标的真实渲染、成员选择步骤与成员卡片选中态、窗口行为（单实例、
  位置/尺寸调整）。
- **由自动化覆盖**（34 张 Stage 截图 + 775 项回归内的 UI 测试）：五标签渲染矩阵、
  深色主题、150% 应用字号、展开依据交互、权限状态面板、竞态与失效。
- **环境限制（如实登记）**：登录后的逐标签桌面深走未能在本轮以外部自动化完成——
  150% DPI 虚拟化使外部坐标点击与窗口逻辑坐标错位（同流程第一轮已人工真实走通：
  PIN 设置→登录→主界面）。同流程无产品缺陷证据；建议用户以隔离副本人工点验
  （PIN 已设置为合成值 246810，仅属于测试账本）。

## 10. 问题与封存门禁

| 等级/状态 | 项目 | 决策 |
| --- | --- | --- |
| P0/P1 已发现项 | §3 的权限、状态、实际计算及按钮对比度 | 已修复；最终完整回归通过，未放宽门限 |
| 安全门禁未验证 | Mimosa/全量依赖漏洞扫描缺口 | 正式安全封存前补齐或由用户明确评审接受边界，不能写“完整安全通过” |
| 已登记两条公告 | Logback CVE-2024-12798、CVE-2024-12801 | 升级1.5.13覆盖这两条2024公告；不代表组件全部风险闭合，剩余公告及可达性仍需持续检查 |
| P2 监测 | E历史首查0现象本轮未复现、未取得原始根因证据 | 保留固定时钟首查与竞态门禁，不称偶然已消失 |
| 产品限制 | 无反馈持久化、储蓄完成率仍不足、未更新正式dist | 未越权做SchemaV3或发布升级 |
| 人工待复核 | 全壳多尺寸/DPI实际操作、用户对F截图的最终确认 | 现有Stage截图不替代这些检查 |

## 11. 测试记录与复现

| 命令/范围 | 实际结果 | 时间/范围说明 |
| --- | --- | --- |
| 开工 verify | 743/0/0/0 | 20:00:10，旧基线，不是最终clean |
| 修复专项 | 126/0/0/0 | 21:21:56，11类测试；其后强化分类回调与对比度断言，纳入最终全量 |
| 独立性能 | 6/0/0/0 | 21:30:54，@perf默认不计入完整回归 |
| 最终 `mvn -B clean verify` | **775/0/0/0，BUILD SUCCESS** | **21:49:34，1:57**；同次命令结果，未与专项相加 |
| `mvn -B "-Dtest=Phase4FSnapshotTool" test` | 1/0/0/0，34 PNG | 21:51:16，15.654秒；手动工具默认不计入完整回归 |

最后截图命令会在 surefire-reports 多留一份 XML，不能把目录累计数当成最终 clean verify 的776项。完整回归的日志摘要和当次XML在截图命令前已核对为775。

构建/专项原始日志分别是工作区被忽略的 `build-phase4-f-final-verify.log`、`build-phase4-f-focused.log`、`build-phase4-f-performance.log`、`build-phase4-f-screenshots.log`、`build-phase4-f-dependencies.log`；不将包含临时路径的运行日志提交Git。

## 12. 修改清单、产物及 Git 安全检查点

代码安全检查点：**`043ce5275ee74beafe2033423a2a93b2a8a525d5`**（29文件）；该提交的父提交是本轮开工E检查点。报告及截图独立文档提交；用 `git log -1 -- docs/phase4/BILLING_V2_PHASE4_FINAL_ACCEPTANCE.md` 定位完整交付检查点。

修改文件分组（完整逐文件清单可由 `git show --name-only 043ce52` 复核）：

- 版本/依赖：`pom.xml`、`AppVersion.java`、`billing-version.properties`、`tools/package/package.bat`。
- 授权与时效：`AnalysisRevision.java`、`IntelligenceService.java`、`AuthorizedAnalysisDataSource.java`、`AuthorizedFinanceQueryService.java`、`AuthorizedTxnRepository.java`。
- 计算：`FinancialForecastEngine.java`、`MonthlySummaryEngine.java`、`HealthIndicatorEngine.java`、`BudgetExecution.java`、`BudgetExecutionCalculator.java`。
- UI：`DashboardController.java`、`IntelligenceCenterController.java`、`base.css`（仅智能页补充规则）。
- 测试：`AppVersionTest`、`ExcelSecurityRegressionTest`、`BudgetExecutionCalculatorTest`、`FinancialForecastEngineTest`、`Phase4CAuthorizationTest`、`Phase4DSummaryHealthTest`、`Phase4FAnalysisRevisionTest`、`Phase4FPerformanceTest`、`Phase4EIntelligenceUiTest`、`ImportWizardE2eTest`、`E5IntelligenceSnapshotTool`、`Phase4FSnapshotTool`。
- 文档/证据：本报告、当前状态与阶段索引、34 PNG及截图索引。

2026-10-25验收构建 `target/billing.jar` 的历史 SHA256：`EDC096880628647A0F6732F0D593C48A94FB721D83D584E87D9882329F7207A3`，不作为后续提交重新构建产物的哈希声明。
正式 `dist/Billing/app/billing.jar` 开工/收尾 SHA256：`30C2A8DCCABDEDC672F92DFF01579314FD9AAE2365F975575C20ECD4D9C3221D`，保持不变。因此双击正式目录仍是旧发布，不声称它已包含本轮修复。

暂存/已跟踪路径及diff检查：无真实SQLite、WAL/SHM、备份、运行日志、私钥、真实凭据或用户配置；截图无桌面其他应用及真实私人数据，测试凭据只属于隔离合成fixture。迁移、数据库包、阶段二安全包和dist均无本轮diff。未删除或覆盖旧报告与历史截图。

当前只建立安全检查点，**第四阶段正式标签不存在，等待用户最终决定；第五阶段未开始**。

---

## 13. 2026-10-26 封存陈述更正（原记录保留）

本次核对 `git for-each-ref refs/tags` 与 `git show-ref --tags billing-phase4-complete`：**当前完成标签不存在**。因此，原记录中“annotated标签指向本节提交”和“在标签目标提交执行775项回归”均不能作为已完成事实。当前只保留代码、文档和截图检查点，正式封存待用户最终确认；本次不创建或覆盖标签。

本次仓库核查不推断用户是否曾在其他会话作出授权；原文中的“用户授权”不替代实际可核实的最终授权与封存操作记录。`1d0b915` 的局部CSS修复确实存在，但提交说明或历史通过数字不能替代该提交对应的实际构建日志。

以下保留 `2f2db51` 引入的原始陈述，**仅供追溯更正来源，不代表当前验收结论**：

> 原标题：正式封存记录（2026-10-26，用户授权）
>
> - **封存标签**：`billing-phase4-complete`（annotated），指向本节所在提交。
> - **封存前核验**（按授权逐项）：分支 `phase4-local-intelligence`；工作区干净；三阶段封存标签在位；标签名此前不存在（未覆盖任何既有标签）。
> - **核验中发现并处理**：HEAD 与原验收提交存在差异（源代码零改动，差异为文档/截图与 pom 的 logback 升级行），按授权在 HEAD 重跑全量时发现 **1 项深色对比度失败**——首页洞察卡「进入智能财务中心」按钮为后台线程动态创建，皮肤 text 节点未跟随 `-fx-text-fill`（F-10 同现象、其作用域未覆盖此处）。已按同一 token 方案修复（提交 `1d0b915`），对比度测试 4/4 通过。
> - **封存提交的最终回归**：`mvn -B clean verify` 于标签目标提交上执行，**775/775，BUILD SUCCESS**。
> - **封存时登记在案的非阻断项**：Mimosa 覆盖 inconclusive（非安全认证）；hook 通道 scanner_enobufs 未修复；原生 DPI 全壳人工走查待发布前执行；储蓄目标数据源与「忽略误报」持久化待专项批准；`dist\Billing` 仍为旧发布（发行包更新未包含在本授权内）。
> - 第五阶段未开始。
