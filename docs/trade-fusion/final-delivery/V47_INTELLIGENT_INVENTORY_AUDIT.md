# V4.7 智能库存现状完整审计

- 日期：2026-11-17；基线 HEAD `dec90b4`（V4.6 已完成：d661c66/74cb1c3/dec90b4，reactor 270/0/0/0，证据链 3860 项 verify PASS）
- 审计对象：智能库存算法、数据来源、参数、数据集、UI、测试与业务闭环
- 性质：现状登记；不重复开发已实现部分

## 1. 算法现状（共享模块 `billing-inventory-intelligence`，纯 JDK，无 JavaFX/DB/网络）

| 算法 | 状态 | 实现要点 |
|---|---|---|
| 安全库存 | **已实现** | A·固定回退 20（样本不足）/ B·Z·σd·√L / C·Z·√(Lσd²+d̄²σL²)；充分性=样本≥28 且非零≥10；Z 为 Acklam 逆正态 |
| 需求预测 | **已实现** | MA(7)/WMA(7)/SES(α=0.3)/季节朴素（周期 7，需 ≥56 样本且 ≥28 非零）；自动选择=时间顺序回测得分 |
| 回测 | **已实现** | 时间顺序（末 1/5 且 ≥14 点）；MAE/WAPE/Bias；WAPE 分母 0 → NaN（已显式处理，未伪装） |
| 补货 | **已实现（基础版）** | ROP=d̄·L+SS；目标=d̄·(L+7)+SS；position<ROP 才建议；MOQ/包装倍数向上取整；仓库容量截断 |
| 风险 | **已实现** | 12 类确定性规则（LOW-SAFETY/STOCKOUT/OVERSTOCK/SLOW-MOVING/TURNOVER/DEMAND-SHIFT/CAPITAL/INSPECTION/UNSALEABLE/IN-TRANSIT/PRICE-UP/CONCENTRATION/IMBALANCE），证据/阈值/建议齐全 |
| 调拨 | **已实现（基础版）** | 富余=onHand−max(目标,SS)；短缺=ROP−position；包装倍数；调拨成本 vs 采购成本对比 |
| 资金/ABC | **已实现（基础版）** | 总/呆滞（近 60 天零需求）/不可售/在途金额；ABC 分级；top1/top5；年化周转 |
| 数据质量 | **未实现** | 无质量检测/拒绝机制（V4.7 补） |
| 参数治理 | **未实现** | 仅 DecisionParameters 单值临时参数（V4.7 补） |
| 决策追溯 | **未实现** | 无决策 ID/快照/采纳/重算历史（V4.7 补） |
| 预测区间/覆盖率 | **未实现** | 仅点预测 + MAE（V4.7 补） |
| 呆滞天数（按最后销售日） | **部分** | 仅"近 60 天零需求"规则；无最后销售日/呆滞天数（V4.7 补） |

算法验证：`InventoryIntelligenceTest` 9 项 + `ModuleIsolationTest` 2 项（共享金标准）；R10 原型与 R11 共享同一实现。

## 2. 数据来源现状

| 数据 | 来源 | 状态 |
|---|---|---|
| 库存现状（onHand/待检/破损/不可售） | `TradeInventoryLedgerService.overview`（正式） | ✅ 正式 |
| 库存成本 | overview 成本池（正式 `TradeCostService` MAVG/FIFO，D-08 批准口径） | ✅ 正式 |
| 历史销量 | inventory ledger 的 OUT 流水（正式），90 天窗口按 documentDate 归位 | ✅ 正式（有日期的 OUT） |
| 采购在途 | `TradeOrderRepository.searchVisible(PURCHASE)` 未完成行（正式） | ✅ 正式 |
| 供应商 | 采购订单 party（正式） | ✅ 正式 |
| 采购提前期/波动 | **DecisionParameters 固定 7/2.0（无供应商交货统计）** | ⚠ 固定参数 |
| 服务水平/MOQ/包装 | DecisionParameters 固定 0.95/1/1 | ⚠ 固定参数 |
| 锁定/预留库存 | `OverviewRow.reservedScaled`（正式总览字段，经核实存在） | ✅ 正式可用（初稿误判为缺失，已更正） |
| 最后销售/采购时间 | **未采集** | ❌（V4.7 补） |
| 采购价格变化 | 适配器 `priceChangePct` 恒传 0 | ❌（V4.7 补：从采购订单行价基线计算） |
| 数据质量 | 无 | ❌（V4.7 补） |
| SyntheticWorld | 仅 ShowcaseView 决策演示页（合成演示壳）；正式隔离侧（适配器/DatasetBrowser/FormalWorkspaceView）**不依赖** SyntheticWorld | ✅ 无伪装 |

## 3. 数据集接入现状（六个决策集，`FormalIsolatedReportAdapter`）

| 数据集 | 输入 | 输出 | 状态 |
|---|---|---|---|
| safety-stock | decisionInputs（正式库存+流水+在途+供应商名） | Safety（固定 20 或 Z 公式）+样本不足标记 | ✅ 正式接入，⚠ 参数固定 |
| replenishment | 同上 + COST | Suggestion（数量/金额/优先级） | ✅ 正式接入，⚠ 无日期/原因/预算/停用判断 |
| forecast | decisionInputs | Forecast（模型/总量/充分性标签） | ✅ 正式接入，⚠ 无区间/覆盖率/样本数 |
| forecast-error | decisionInputs | 每模型 MAE/Bias（仅有效回测） | ✅ 正式接入 |
| transfer | decisionInputs | Transfer 建议 | ✅ 正式接入（V4.6 两仓夹具验证），⚠ 无运输时间/调拨后预测 |
| inventory-risk | decisionInputs(cost) | 12 类风险 | ✅ 正式接入 |

## 4. UI 现状

| 界面 | 内容 | 评估 |
|---|---|---|
| ShowcaseView 决策演示页 | 合成会话 + 共享算法快照（风险表/补货表） | dev 演示壳（SyntheticWorld，如实标注） |
| DatasetBrowser（正式隔离） | 25 数据集逐集浏览（含 6 决策集） | 数据正确，但只是"数据集表格"，无决策中心聚合/解释/操作 |
| FormalWorkspaceView | 商贸 FXML + 财务分析 + 数据集浏览器 3 Tab | 无智能库存决策中心 Tab |

**缺少**：库存健康总览、补货建议解释页、预测准确性视图、呆滞/资金视图、异常视图、决策历史/追溯、采纳→采购草稿流程、参数版本展示。

## 5. 业务闭环现状

- ✅ 已有：正式库存 Service → 适配器 → 数据集/GUI 展示；权限（MODULE/COST/EXPORT/仓库）在适配器边界强制；调拨真实执行有正式流程（人工）。
- ❌ 缺少（V4.7 目标）：建议→解释→采纳→采购草稿（隔离）→追溯链；参数版本→结果变化解释；数据质量→拒绝建议；数据变化→旧建议过期标记；A–H 八场景端到端。

## 6. 测试现状与缺口

| 层 | 现状 | 缺口 |
|---|---|---|
| A 算法单元 | InventoryIntelligenceTest 9 | 动态安全库存分级/参数边界/异常分类/区间 |
| B 参数边界 | DecisionParameters 测试（正式模块） | 参数治理（版本/过期/差异解释） |
| C 数据质量 | 无 | 全部 |
| D 正式 Service 隔离集成 | 适配器 23 项（含 V4.6 六夹具） | 决策引擎经正式数据的端到端 |
| E 跨模块业务 | V4.6 夹具（采购→销售→退货→调拨） | 建议→采纳→采购草稿闭环 |
| F 权限正反例 | 模块/COST/EXPORT/仓库 | 运行中撤权即时生效（H 场景） |
| G GUI E2E | DatasetBrowserStage/UnifiedIsolatedStage | 决策中心 Stage |
| H 大数据 | 适配器 206/1005（订单） | 2000 SKU 决策计算性能 |
| I 回测 | backtest 单测（共享 9 项内） | 区间覆盖率/基线对比 |
| J 安全门禁 | BSG/R7/Semgrep 全库 | 本轮提交实跑 |

## 7. 财务口径约束（本轮必须遵守）

- 成本：`TradeCostService` MAVG/FIFO 成本池（已批 D-08 口径）；智能库存只读成本池结果，不改口径。
- 周转/平均库存：D-10=A 口径（期初+期末平均、期间显式）已在正式服务实现；健康分析沿用同口径展示，不另行造数。
- 不得把临时参数升级为正式政策（Q9 未决）。

## 8. V4.7 实施决定（基于本审计，不重复开发）

1. 保留共享算法模块既有 API 与行为（兼容 R10/R11），新增引擎与模型（数据质量/参数治理/追溯/区间/解释）为**增量**。
2. 数据基础在 `billing-formal-isolated` 增设正式数据事实构建器（最后销售日/价格基线/质量核查），全部来自正式 Service/Repository。
3. 参数治理以 DecisionParameters 为起点：PROVISIONAL-1 临时参数保持临时状态；APPROVED 仅在用户批准（Q9）后可达。
4. 决策中心 UI 建在 `billing-formal-isolated`（dev/验收模块），接入 FormalWorkspaceView 第 4 Tab；正式载荷零改动。
5. 采纳建议 = 经正式 `TradeOrderService.create` 生成**采购草稿**（权限+幂等键+用户确认），不自动提交审核/过账。
6. 场景 C（供应商延迟）通过参数版本切换实现（正式模型无供应商交货统计 → 如实标注"参数不足"）。
