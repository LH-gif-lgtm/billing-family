# P5-R10 架构与数据口径

## 分层

```text
JavaFX Views/Pages（DecisionPages / AnalysisPages / ReportDatasets）
        ↓
DecisionEngine（风险/安全库存/补货/调拨/资金/数据集投影）
        ↓
DecisionMath + DecisionForecast（纯函数算法）
        ↓
DecisionData（确定性需求历史、库存位置输入）
        ↓
SyntheticBusinessRepository / PrototypeStateStore（可见合成数据）
```

- 计算与 UI 分离：`DecisionPages` 不包含算法；页面只收集参数并展示 `DecisionEngine` 结果。
- 复用：报表数据集通过 `DecisionEngine.datasetRows` 投影到 R9 的 `ReportEngine`，不新建查询器。
- 权限：仓库先按 `SyntheticPermissionProvider` 过滤可见行，决策层不拼接全量数据。

## 需求历史（确定性）

对每个 `(SKU, 仓库)` 生成 365 天日需求：

```text
需求_d = 基础量_SKU × 仓库系数 × 周内系数_d%7 × (1 + 0.25·sin(2π·d/365 + 0.4))
        × (1 + 增长·d/365) × 突发系数 × 滞销系数 × 噪声_d
噪声_d = 0.6 + 0.8 × splitmix64(seed = SKU序号×97 + 仓库序号×7919 + 20261110)
seed 固定；同一商品/仓库任何时候得到同一序列。
```

场景修正：季节性增长 120%、突发近 10 天 ×2.5、供应商提前期 ×2、间歇每 4 天一次、低历史仅 20 天、滞销 ×0.05。

## 库存位置

```text
IP = OnHand + OnOrder − Backorders
OnHand   = Stock.available（不含待检/破损/不可售）
OnOrder  = 已审核/部分执行/待审核采购订单的未履约数量（按 SKU+仓库聚合）
Backorders = 0（原型不模拟真实欠交）
```

在途调拨不进入 OnOrder，避免与调拨页重复计数；不可售库存不计入可售。

## 提前期与供应商

| 供应商 | 基准提前期 | 标准差 | MOQ | 包装倍数 |
|---|---|---|---|---|
| 北屿物料（演示） | 7 天 | 1.5 | 10 | 5 |
| 澄禾包装（演示） | 12 天 | 2.5 | 20 | 10 |
| 栖湾器具（演示） | 5 天 | 1.0 | 5 | 1 |

## 成本口径

- 库存金额 = 实物数量（可用+待检+破损+不可售）× `Stock.unitCost`。
- 采购金额、销售成本、销售收入、现金流、应收应付分开，不互相替代。
- 金额 `BigDecimal`，展示两位小数，HALF_UP；无 COST 权限时金额字段不进入决策输入（`unitCost=null`）。

## 异常与降级

- 样本不足：安全库存回退固定 20 件并标注；预测回退保守模型并标注。
- 全零序列：MAPE/WAPE 不可用，仅保留 MAE 与“无有效需求历史”。
- 容量/预算越界：建议数量截断并给出说明；预算超限在页面标注，不静默通过。
- 禁止空 catch；UI 捕获 `SecurityException`/`IllegalArgumentException` 并显示可诊断文案。
