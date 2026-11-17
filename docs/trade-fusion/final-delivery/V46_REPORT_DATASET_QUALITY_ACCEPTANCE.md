# V4.6 报表与数据集质量收口验收（多字段排序 / 25 数据集过滤 / 大数据 / 导出一致性）

- 日期：2026-11-17；分支：`feature/trade-fusion-p4-r1-closure`
- 基线 HEAD：`8a8d654`（本轮代码提交后以 `git log -1` 为准）
- 结论：**多字段排序 VERIFIED；六个空夹具数据集升级 VERIFIED；1005 行大数据 VERIFIED；
  导出值级/隐藏列/CSV 契约 VERIFIED；实机打印维持 NOT_VERIFIED；正式载荷未接线**
- 状态保持：`B1=PENDING_USER_DECISION` / `FORMAL_ACCESS=DISABLED` / `GATE0=NOT_APPROVED` /
  `FINAL_RELEASE=PENDING_USER_APPROVAL`（本轮零变更）

## 1. 多字段排序设计（P0）

- 模型：`ReportWorkspace.SortSpec(field, direction, nullOrder)` + `SortDirection{ASC,DESC}` +
  `NullOrder{DEFAULT, NULLS_FIRST, NULLS_LAST}`；优先级 = 在 `Plan.sorts()` 列表中的位置（0 = 第一级）；
  数据类型与字段合法性执行时来自 `FieldMeta` 契约，不建第二套排序模型。
- `Plan` 新增 `sorts` 组件；10/11 参兼容构造器保留（25 处既有调用点零改动）；
  构造即拒绝同字段重复（IllegalArgumentException）。
- 语义：排序在 `ReportWorkspace.prepare()` 内存完成（先完整授权读取 → 条件 → 排序 → 分页），
  **不下推 SQL ORDER BY** —— 不存在排序注入面，R7/Semgrep 无需放行任何新 SQL 拼接。
- 空值：DEFAULT 保持旧自然序（兼容）；NULLS_FIRST/NULLS_LAST 显式控制空单元格位置，
  方向只作用于非空值。
- 稳定性：`List.sort` 稳定 + `thenComparing` 链 —— 所有排序字段相等的记录保持引擎返回顺序
  （业务主键序），配合 readAll 全量读取保证跨页无重复无遗漏（`equalKeysKeepEngineOrderAcrossPagesWithoutDuplicates`，201 行 × 5 页）。
- 未显示/未知/重复排序字段：逐级告警并跳过该级，不静默（`排序字段无法识别` / `排序字段未显示` / `排序字段重复`）。

## 2. 旧单字段方案兼容（P2）

- 旧 10/11 参构造的 Plan（sortLabel/descending）：含义不变 —— sorts 为空时回退旧单字段（`legacySingleSortLoadsAndBehavesAsFirstLevel`：升序/降序均与新第一级逐行一致）。
- 保存即迁移：`normalize()` 把旧单字段迁入 sorts 第一级并清空 sortLabel；
  新结构保存后原样重载一致（`legacySchemeSaveMigratesSingleFieldIntoSortList`）。
- 保存拒绝：未知排序字段（`方案包含无法识别的排序字段`）与语义重复（label vs key 同字段）
  均拒绝保存，不静默忽略。

## 3. 多字段排序测试矩阵（P0/P2/P7）

`ReportMultiSortTest` 15/0/0/0（预期全部由测试独立比较器计算）：

| 用例 | 覆盖 |
|---|---|
| legacySingleSortLoadsAndBehavesAsFirstLevel | 旧单字段兼容（升/降） |
| twoLevelSortAppliesInStrictPriorityOrder | 二级（日期 DESC → 客户 ASC） |
| threeLevelSortPartyThenDateThenAmountDesc | 三级 |
| fourLevelSortStillFollowsPriorityList | 四级 + 显式稳定键 |
| explicitNullOrderPlacesBlanksRegardlessOfDirection | NULLS_FIRST/NULLS_LAST 与方向解耦 |
| numericDateAndChineseTextOrderIndependently | 数值（非字典序）/ISO 日期/中文（契约字符串序） |
| equalKeysKeepEngineOrderAcrossPagesWithoutDuplicates | 201 行同值跨页无重复无遗漏 |
| unknownSortFieldWarnsAndValidLevelsStillApply | 未知字段告警 + 其余级生效 |
| hiddenSortFieldIsSkippedPerLevelWithWarning | 未显示字段逐级告警 |
| duplicateSortFieldsRejectedAtConstructionAndSave | 构造拒绝 + 语义重复/未知拒绝保存 |
| legacySchemeSaveMigratesSingleFieldIntoSortList | 保存迁移 + 重载一致 |
| directionChangeOnlyAffectsItsOwnLevel | 单级方向更换只影响该级 |
| multiSortCombinesWithFilterPaginationGroupAndExport | 排序×筛选×分页×分组小计×全表合计×导出（独立期望逐行一致） |
| multiSortAppliesWithinPermissionScopeWithoutChangingTotals | 排序不得改变权限可见范围/合计口径 |
| collectionsStableSortDocumentsEngineOrderFallback | 稳定排序语义守卫 |

## 4. 多字段排序 UI（P1/P8 真实 Stage E2E）

- 设计器（`ShowcaseView`）：多级排序编辑器 —— 添加/移除/上移下移（优先级 1｜2｜3…可见）、
  升序/降序、空值默认/在前/在后、恢复默认排序；预览摘要显示告警（⚠）；
  方案保存/恢复完整还原排序配置。
- 修复两处真实 UI 缺陷（由本轮 Stage E2E 抓出）：
  1. `ComboBox.getItems().setAll()` 会清空选择值 —— 渲染循环改为先取值再恢复
     （该缺陷曾导致优先级调整后字段被静默改写）；
  2. 渲染层对重复字段去重，用户下拉重复选择不再使整页渲染抛异常。
- `ShowcaseStageTest` 6/0/0/0（真实 JavaFX Stage），新增
  `reportDesignerMultiSortConfigureSaveRestoreAndClear`：三级配置 → 优先级调整 →
  方向/空值保持 → 查询/翻页/合计不变 → 保存 → 恢复（排序配置逐项还原）→ 删除一级 →
  恢复默认 → 撤权后页面拒绝；截图 `build/gui-e2e/v46/report-multisort-*.png`（capture 环境变量开启时）。

## 5. 25 数据集过滤夹具补全（P3/P4）

新测试类 `FormalIsolatedDatasetQualityTest` 7/0/0/0（隔离 SQLite + 正式 Service，全部真实业务流程）：

| 数据集 | V4.5 状态 | V4.6 状态 | 夹具（正式服务路径） |
|---|---|---|---|
| funds-settlements | N/A（夹具空） | **VERIFIED** | recordReceipt ×2 + recordDisbursement ×1 |
| funds-writeoff | N/A（夹具空） | **VERIFIED** | 收款 30/40 核销（75.00%）+ 付款 20/100 核销（20.00%） |
| funds-unallocated | N/A（夹具空） | **VERIFIED** | 收款 100.00 未分配 + 付款剩余 5.00 |
| inventory-anomaly | N/A（夹具空） | **VERIFIED** | 销售退货（PENDING_INSPECTION→质检仓）+ 破损处置（DAMAGED→分仓） |
| transfer | N/A（单仓空） | **VERIFIED** | 期初 30 + 采购 20 − 销售 12 − 调拨 10 → 主仓富余 8 → 短缺仓建议 |
| forecast-error | N/A（无有效回测） | **VERIFIED** | 90 天窗口 5 天真实出库历史 → ≥3 模型有效回测（MAE 非负） |

- 每个数据集执行完整管线：全量读取（翻页至 total）→ 搜索（首文本列）→ 组合条件（工作区"等于"）
  → 多字段排序（文本 ASC + 数值 SUM DESC）→ 分页（7/页：页数、末页行数、越界钳制、跨页行数和=总数）
  → 汇总（SUM 列独立求和=合计；分组小计和=全表合计）→ 导出（独立解析 CSV：表头=契约、
  行数=完整结果、逐行与预览一致）。
- `settlementAmountsMatchFormalRepositoryExactly`：数据集金额与正式收付款仓储逐笔一致、合计一致。
- 不强行加无意义搜索字段：未给"确实没有文本过滤面"的数据集编造过滤器；升级仅限实际通过项。

## 6. 25 数据集大数据量（P5）

| 数据集 | 规模 | 结果 |
|---|---|---|
| purchase-orders | **1005 行**（1005 张采购订单草稿，金额 10–16 元 7 档） | 21 页（50/页）；首/中/末页行数；越界页空且 total 不变；跨页 1005 个单号无重复无遗漏；导出 1006 行；现代报表多字段排序（金额 DESC→单号 ASC）与独立期望 **1005 行逐行一致**；首页金额数值降序 |
| sales-orders | 206 行（V4.5 沿用） | 读取/50 行分页/导出 207 行/现代报表 5 页 PASS（主源码未变） |
| 其余 23 集 | PARTIAL（契约共享） | 分页/大数据读取走同一 `readAll` 代码路径（206/1005 已验证）；行数由业务基数（SKU×仓库、账户数）决定，构造 1000 行业务数据不适用，未制造违反业务约束的数据 |

- 性能抽查：1005 行预览/排序/导出在同 JVM 秒级完成；UI 层查询走预览分页（10/页）不阻塞 FX 线程
  （渲染在同线程但数据集 ≤1005 行，无卡顿；正式大库场景仍以分页读取为准）。

## 7. 导出完整性（P6）

- 六数据集导出逐行与预览一致（`assertFullPipeline` 内独立解析 CSV，含 RFC4180 引号与
  公式中和契约的独立实现比对 —— `forecast-error` 的 `+0.00` 导出为 `'+0.00` 属中和行为，已按契约验证）。
- 金额精度：导出金额两位小数、与源数据一致（`settlementAmountsMatchFormalRepositoryExactly`）。
- 负数：排序按数值序（`numericDateAndChineseTextOrderIndependently` 夹具含负金额）。
- 中文/特殊字符：夹具含中文往来单位/仓库名；CSV 契约（逗号/引号/换行）由 `CsvTest` 4/0/0/0 沿用。
- 权限遮蔽/隐藏字段：`exportNeverLeaksHiddenColumns`（只选 2 列 → 导出仅 2 列、未选列内容不泄露）；
  EXPORT/COST 拒绝沿用 V4.5 适配器测试（本轮回归通过）。

## 8. 打印现状复核（P9）

- 分页/页眉页脚/跨页重复表头/续页标记/页码/当前页签范围：`ReportPrintLayoutTest`（真实 JavaFX 节点）、
  `ReportPrintPaginatorTest`、`TradePrintPaginationTest` 全部 PASS（正式 src/main 本轮零变更）。
- 实机打印机走纸/页边距/驱动：**NOT_VERIFIED（无硬件，保持 BLOCKED，不标 PASS）**；
  PDF 输出 NOT_IMPLEMENTED（详见 `V46_REPORT_PRINT_ACCEPTANCE.md`）。

## 9. 安全回归（P10）

- 排序不下推 SQL → 无新增 SQL/ORDER BY 拼接面；R7/Semgrep/门禁规则零改动。
- 门禁控制套件在本轮提交时由 BillingSecurityGate 实跑（结果见提交记录）：
  `Test-BillingSecurityGate.mjs` 22/22、`Test-G0V2-14Taint.mjs`、`Test-CveExceptionGate.mjs` 10/10（沿用）。
- 权限负例回归：模块/COST/EXPORT 拒绝、撤权同会话拒绝在 billing-integration 186 项与
  formal-isolated 23 项中全部通过。

## 10. 测试证据（本轮实测）

- 全 reactor（`P5_PROTOTYPE_STAGE=true mvn -o -B -f p5-modern/pom.xml verify`）：
  **UI Kit 2 + inventory-intelligence 11 + billing-integration 186 + billing-formal-isolated 23
  + prototype 48 = 270 / 0 fail / 0 error / 0 skip，BUILD SUCCESS**（`build/v46-reactor3.log`）。
  - billing-integration 186 = 既有 168 + 新增 `ReportMultiSortTest` 15 + 新增 GUI E2E 1 + 上轮杂项 2；
  - billing-formal-isolated 23 = 既有 16 + 新增 `FormalIsolatedDatasetQualityTest` 7。
- 正式模块（root `mvn test`）：`src/main` 本轮零变更 → 1297+ 全量历史证据沿用，未重跑。

## 11. 工作区与提交状态

- 本轮变更文件：
  - `p5-modern/billing-integration/src/main/java/com/billing/integration/synthetic/ReportWorkspace.java`（多字段排序模型/执行/保存迁移）
  - `p5-modern/billing-integration/src/main/java/com/billing/integration/showcase/ShowcaseView.java`（多级排序 UI + 2 处缺陷修复）
  - `p5-modern/billing-integration/src/test/java/com/billing/integration/ReportMultiSortTest.java`（新增 15 项）
  - `p5-modern/billing-integration/src/test/java/com/billing/integration/ShowcaseStageTest.java`（新增 1 项 GUI E2E）
  - `p5-modern/billing-formal-isolated/src/test/java/com/billing/formal/isolated/FormalIsolatedDatasetQualityTest.java`（新增 7 项）
  - 本文档 + `V45_DATASET_FULL_ACCEPTANCE_MATRIX.md` + `V46_REPORT_PRINT_ACCEPTANCE.md` + 主控台账
- 受保护 3 文件（`TradeGuiE2ETest.java`、`native-save-picker.ps1`、`R6CallGraph.java`）维持未提交修改，零触碰。
- 用户未跟踪文件未清理；未执行 git reset/clean/checkout/restore/push；未使用 --no-verify。

## 12. 下一项任务

1. 方案跨重启持久化：正式报表中心与设计器方案均为内存态。正式侧接线 = 修改正式应用载荷
   （BLOCKED，需 B1/C 审批 + ZIP 重建）；现代设计器侧为 dev 工具，价值有限。解除方式：
   批准载荷变更后按"定义→存储→重启恢复→回归"实现；
2. 其余 23 数据集如需逐集超大数据，先扩展业务夹具基数（当前契约共享已验证，优先级低）；
3. V4.8 正式载荷接线仍需 B1/C 审批（`FormalWorkspaceView` 就绪，差异见 V41 审计 §5）；
4. Q1–Q10 用户决策收敛（`V4_FINAL_USER_DECISIONS.md`）；
5. 2026-11-23 09:00 后复核 CVE 周触发。

## 13. 诚实边界

- V4.6 完成 ≠ V4.8 正式应用载荷接线已批准；
- V4.6 完成 ≠ 真实家庭账本可以接入；
- V4.6 完成 ≠ 最终发行已经批准；
- `ISOLATED_E2E_PASS` 不得当作 `PRODUCTION_USER_DATA_VERIFIED`；
- 决策集参数仍为 `NON_PRODUCTION_PROVISIONAL_PARAMETERS`，不得用于生产采购/预测。
