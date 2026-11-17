# V4.8 跨模块业务一致性（唯一事实源 / 事务 / 幂等 / 刷新）

- 日期：2026-11-17；结论：**采购/销售/库存/资金/凭证/报表/智能库存共享同一正式业务事实；
  跨模块刷新策略明确；事务与幂等由正式服务保证；未发现第二套状态机**
- 边界：隔离 SQLite；正式服务；不接真实账本

## 1. 唯一事实源映射

| 业务事实 | 唯一来源 | 消费方（只读派生） |
|---|---|---|
| 订单/审核/履约 | `TradeOrderService/TradeOrderRepository` | 商贸 FXML、数据集（sales/purchase-orders）、首页待办、在途计算 |
| 库存余额/流水/成本池 | `TradeStockRepository` + `TradeCostService`（MAVG/FIFO，D-08 已批） | 库存中心 FXML、库存数据集、决策输入、ABC/资金 |
| 应收/应付/核销 | `TradeSettlementRepository` / `TradePayableRepository` | 资金/往来 FXML、账龄、核销明细、未分配、首页未结合计 |
| 资金流水 | `TradeFundLedgerRepository` | 资金页、资金数据集、首页账户净额 |
| 凭证 | `TradeVoucherService` + 来源穿透 | 凭证 Tab、报表中心、数据集 |
| 报表聚合 | `ReportWorkspace`（授权后读取，先过滤再聚合） | 25 数据集/专业报表 |
| 智能库存 | `InventoryIntelligence` 引擎 + `FormalDecisionInputs`（正式事实） | 决策中心/6 决策数据集 |

**不存在**：现代 UI 自算库存、报表自算余额、智能库存绕过正式库存服务。SyntheticWorld 仅存在于
`billing-integration` 的合成演示壳（明确标注），候选/正式路径无 SyntheticWorld 回退。

## 2. 跨模块一致性测试（本轮实测）

| 验证 | 结果 |
|---|---|
| 正式写入销售订单草稿 → 数据集 sales-orders 行数 +1（同一事实） | UnifiedProductShellStageTest PASS |
| 同一写入 → 首页"销售待办"计数 = 2（与数据集同源） | PASS |
| 采购过账 → 库存+应付+凭证：V4.2 `TradeBusinessFlowTest`（10 项）沿用 | PASS（历史证据） |
| 销售出库 → 应收+成本+毛利：V1/V2 金向量测试沿用 | PASS |
| 智能库存输入来自同一库存/订单/成本事实（在途扣除、锁定扣除） | FormalDecisionCenterTest 场景 A/B PASS |
| 调拨执行（正式库存作业）→ 两仓库存一致 → 建议消失 | 场景 F PASS |
| 决策中心重算不覆盖历史；旧决策 stale | 场景 D + GUI E2E PASS |

## 3. 事务边界

- 跨模块写入由正式服务内部事务保证（单据过账=库存+成本+凭证+往来在同一服务事务内）；
- UI 从不分散执行跨模块写入（保留下单 → 审核 → 过账等既有受控流程）；
- 候选的"采纳建议"仅调用 `TradeOrderService.create` 创建草稿（单事务、幂等键 UUID）；
- 未发现"库存成功但订单失败""资金扣减但核销失败"类半成品路径（正式服务既有测试覆盖回滚）。

## 4. 幂等性

| 场景 | 结论 | 证据 |
|---|---|---|
| 重复点击提交/双击 | 幂等键拒绝重复（正式服务） | 正式测试沿用；`adoptPurchaseDraft` 二次采纳被拒绝（场景采纳测试） |
| 重复过账 | 同幂等键不重复变动 | `TreeBusinessFlowTest.purchasePostingIsIdempotent` |
| 决策重算 | 新决策 ID，不覆盖历史 | 场景 D + GUI E2E |
| 后台重复任务 | 计算期间按钮禁用，不允许并行重算 | `DecisionCenterView.compute()` 运行中直接返回 |
| 应用卡顿后重新操作 | 正式服务幂等键保护 | 同上 |

## 5. 刷新策略（P7）

- 页面显示即刷新：候选调用正式 `PageController.onShow()`；数据集页每次进入 `refresh()`；
- 首页每次进入重建 `HomeSummary`（无缓存旧数字）；
- 智能库存：手动"重新计算"；重算推进代次 → 旧决策 stale（数据变动后的过期语义）；
- 撤权：页面重建摘要/重算后金额 null（不依赖缓存）；
- 用户/账套切换：候选为单账套隔离实例；切换=重开账本（重开幂等，见架构文档）；
- 恢复（正式安全页）：正式恢复流程关闭旧连接并重建（既有 V3 测试）；候选重开账本重新认证。

## 6. 残余

- 页面缓存复用（正式 PageLoader 语义）：同一页面在切换间保留筛选状态，数据由 onShow 刷新——陈旧快照风险已由 onShow 覆盖，但"页面打开期间后台数据变化"不推送（无事件总线，按指令不强行建设）。
- 长时运行/并发一致性属 V4.9 验收。
