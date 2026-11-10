# P5-R8 智能经营分析与全局搜索报告

## 范围

智能经营分析中心与全局搜索扩展只存在于 `p5-prototype` 内存原型。不访问正式 SQLite、正式业务 Service、真实账本、用户数据目录、发行目录或网络。

## 智能经营分析中心

新增 `Model.Center.INTELLIGENCE`（"智能经营分析"），位于经营驾驶舱之后、业务执行区之前。仓库角色（A/B 仓操作员）也可阅读该中心，与 `SyntheticPermissionProvider.canRead` 一致。

页面结构：

1. 汇总统计：高风险、关注、观察三项计数与规则命中总数。
2. 口径说明：声明所有结论由固定规则与当前可见演示数据计算，没有联网模型、没有隐藏输入、不生成正式单据。
3. 洞察卡片列表：每张卡片展示标题、严重度徽章、结论、触发数据、计算规则、阈值，并提供"查看建议动作"按钮。

规则清单（全部为固定阈值规则，输入只来自当前可见合成数据）：

| 规则 ID | 名称 | 严重度 | 触发条件 | 路由 |
|---|---|---|---|---|
| `low-stock` | 低库存补货 | 高风险 | 可用库存 < 16 件 | 库存 · 异常 |
| `overstock` | 库存积压 | 关注 | 可用库存 >= 80 件 | 库存 · 异常 |
| `overdue-receivable` | 应收风险 | 高风险 | 未收余额 >= 8,000 元 | 资金 · 应收 |
| `quality` | 质量隔离 | 关注 | 破损 + 不可售 > 0 | 库存 · 质量 |
| `return` | 退货集中 | 关注 | 单笔退货 >= 5 件且命中 >= 2 单 | 退货 · 质量 |
| `sales-fulfillment` | 销售履约滞后 | 关注 | 未完成订单占比 > 50% | 销售 · 出库 |
| `customer-concentration` | 客户集中度 | 观察 | 单客户销售占比 >= 50% | 销售 · 排行 |
| `capital` | 库存资金占用 | 观察 | 库存总成本 >= 10,000 元 | 库存 · 异常 |
| `cost-hidden` | 成本权限受限 | 观察 | COST 权限关闭 | 库存 · 异常 |

权限联动：`overdue-receivable`、`return` 仅在对应中心可读时计算；`capital` 与 `cost-hidden` 互斥，由 `repo.costsVisible()` 决定，无成本权限身份只会看到权限提示而看不到金额类结论。

"查看建议动作"打开右侧抽屉：标题为洞察名称，副标题固定为"规则解释 · 合成数据"，正文为路由按钮（跳转到对应中心子页）与"不会自动创建正式单据"提示。

## 全局搜索扩展

顶栏搜索从"订单 + 库存"扩展到七类对象：采购/销售订单、库存、调拨单、退货单、未结往来、资金流水、往来单位。命中结果按类型分组，点击直接打开对应详情（调拨详情、退货详情、往来核销详情、供应商/客户详情）。所有结果仍受当前身份仓库与中心权限过滤。

## 测试

离线原型测试：11 项全部通过。真实 Stage 测试：17 项全部通过（`P5_PROTOTYPE_STAGE=true`），BUILD SUCCESS。

新增/更新测试：

- `PrototypeStageTest.intelligencePageExplainsRulesAndRoutesSuggestedAction`：真实 JavaFX 导航到智能经营分析，断言页面标题、洞察卡片标题、"规则分析口径"区块存在；触发 `insight-low-stock` 按钮打开抽屉，断言抽屉标题与关闭按钮，并截图。
- `PrototypeStageTest.visualMatrixRunsEightRoutesAtThirtyWindowConfigurations`：因 `Center.values()` 新增 INTELLIGENCE，视觉矩阵自动覆盖该页面，30 种窗口配置下无空状态。
- `SyntheticBoundaryTest`：11 项隔离边界测试全部通过，原型仍无正式类路径、SQL、网络、文件 IO。

## 证据

- `docs/trade-fusion/p5-r8/evidence/stage-captures/intelligence/insight-drawer.png`：智能经营分析页面与低库存补货动作抽屉。
- `docs/trade-fusion/p5-r8/evidence/stage-captures/intelligence/overview.png`：抽屉关闭后的完整页面。

## 边界声明

- 智能分析结论是演示口径，不是正式经营建议或审计结论。
- 阈值固定写死在原型中，仅用于解释规则如何工作。
- 全局搜索结果同样只来自内存合成数据。
