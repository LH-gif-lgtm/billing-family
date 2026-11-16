# V4.7 V4 智能库存集成验收（算法与正式输入）

- 日期：2026-11-16；结论：**共享算法完整且 25/25 数据集已在隔离适配器实现；6 个决策集使用正式库存/在途/供应商数据 + 固定保守参数，并标注数据不足，暂不得用于生产决策**

## 1. 已完成的算法与演示集成

- 共享模块：`p5-modern/billing-inventory-intelligence`（纯 JDK，隔离测试禁止 java.sql/JavaFX/网络/文件）。
- 覆盖能力：安全库存（z 值）、补货点/建议量、MOQ/包装约束、需求预测（移动平均/季节）、
  回测与误差、调拨建议、风险、资金占用、ABC。
- 演示/契约集成：`SyntheticAdapters.DecisionAdapter` → `InventoryIntelligence.snapshot`；
  `SyntheticReportEngine` 的 safety-stock/replenishment/forecast/forecast-error/transfer/inventory-risk/abc 均调用共享算法。
- 测试：`InventoryIntelligenceTest` + `BusinessFlowTest` + `ShowcaseStageTest` + `AllDatasetsTest`，
  全量 p5 203 项 0 失败（2026-11-16）。

## 2. 正式输入分层（V4 实现）

已接入：库存现状/流水、采购在途、供应商、成本（COST）。
仍缺政策配置：采购提前期分布、MOQ、包装倍数、服务水平/预算/仓库容量。
当前处理（V4.7 结构化）：`DecisionParameters`（版本 PROVISIONAL-1，来源“固定保守参数（无正式配置）”，
状态 `NON_PRODUCTION_PROVISIONAL_PARAMETERS`，生效日 2026-11-16）承载提前期 7 天/σ 2/MOQ 1/
包装 1/服务水平 0.95/历史 90 天/预测 30 天；输出模型列标注“样本不足/无有效需求历史”；
共享算法在样本不足时回退固定安全库存 20；参数越界失败关闭（测试覆盖）。
**不得把 6 集结果当作生产补货/预测决策依据。**

| 输入 | 正式现状 | 影响数据集 |
|---|---|---|
| 历史日需求序列 | 只有库存流水/订单事实，无按 SKU×仓×日聚合读模型 | safety-stock、replenishment、forecast、forecast-error、transfer、inventory-risk |
| 供应商提前期/波动 | 无采购提前期配置表 | 同上 |
| MOQ/包装倍数 | 无商品/供应商采购约束字段 | 同上 |
| 服务水平/预算/仓库容量 | 无策略配置 | 同上 |
| 成本 | 有成本池（COST 权限） | 已用于 ABC/资金占用 |

未使用 `SyntheticWorld.demand`；固定参数在代码与数据集矩阵中明确标注为非政策配置，待用户确认。

## 3. 可复用的正式事实（已具备）

- 现有量/在途/待检/破损/不可售：`TradeInventoryLedgerService.overview`；
- 单位成本/库存金额：成本池（COST 门）；
- 采购在途：采购订单/履约；
- 供应商/商品/仓库主数据：`TradeMasterDataRepository`。

## 4. 建议的最小正式读模型（不改 Schema V17）

1. `DemandHistoryReadModel`：从库存流水 OUT 方向按 SKU×仓×日聚合（只读 SQL）；
2. `LeadTimeReadModel`：从采购订单审核时间与入库单据日期计算历史提前期（样本不足标记 INSUFFICIENT）；
3. 采购约束与服务水平的配置来源：需产品/财务政策确认（可先用应用设置键，不新增表）；
4. 输出必须带 `dataSufficiency`/`window`/`algorithmVersion`/`evidenceDocuments`，否则 UI 不得显示高置信度。

以上 1–2 可在隔离 SQLite 上先实现并用合成采购/库存事实验证；3 需用户政策确认。
在完成前，现代数据集浏览器不展示这 6 集（`DEFINITION_ONLY`），避免把演示算法结果冒充正式业务。

## 5. 验收状态

| 项 | 状态 |
|---|---|
| 算法单元/金标准 | VERIFIED |
| 演示/合成业务流 | VERIFIED |
| 正式输入读模型（历史需求/在途/供应商） | IMPLEMENTED（隔离）；提前期/MOQ/服务水平配置 NOT_IMPLEMENTED |
| 正式决策数据集（6） | ADAPTER_IMPLEMENTED_WITH_PROVISIONAL_PARAMETERS（非生产决策，参数结构化可审计） |
| 用合成数据冒充正式决策 | 未发生（历史需求来自正式库存流水；缺失配置明确标注） |
