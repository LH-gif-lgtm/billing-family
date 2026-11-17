# V4.7 智能库存系统完整化验收

- 日期：2026-11-17；基线 HEAD 起点 `dec90b4`（本轮提交后以 `git log -1` 为准）；分支 `feature/trade-fusion-p4-r1-closure`
- 结论：**智能库存六大功能 + 数据质量 + 参数治理 + 决策追溯 + 决策中心 GUI 全部隔离实现并验收；
  A–H 八场景端到端通过；临时参数状态保持 NON_PRODUCTION_PROVISIONAL_PARAMETERS**
- 状态维持：`FORMAL_ACCESS=DISABLED` / `GATE0=NOT_APPROVED` / `FINAL_RELEASE=PENDING_USER_APPROVAL` / Q9 未决
- 审计：`V47_INTELLIGENT_INVENTORY_AUDIT.md`（20 项现状 + 缺口；锁定库存字段经核实存在，已更正初稿）

## 1. 算法完成情况（共享模块 `billing-inventory-intelligence`，纯 JDK）

| 功能 | 状态 | 实现要点 | 验证 |
|---|---|---|---|
| 动态安全库存 | **DONE** | 波动/提前期联合公式（保持既有）+ 分级服务水平（`service.level.<A/B/C>` 优先回退全局）+ 供应商统计优先 → 参数回退（来源记录）+ 逐步解释（steps）+ 状态 COMPUTED/INSUFFICIENT_DATA/FAILED + 参数过期→FAILED | DecisionEnginesTest 6 项 |
| 智能补货 | **DONE** | 可用=在库−锁定、位置=可用+在途（在途一次）；停用不补；MOQ/包装；预算截断（包装倍数向下）+ 容量截断；下单日/预计到货（提前期来源）；原因/风险等级/依据列表/参数版本/数据截止；数据不可靠或安全库存不可计算→拒绝数量 | DecisionEnginesTest 8 项 + A/B 场景 |
| 需求预测 | **DONE** | MA/WMA/SES/季节朴素 + 自动选择 + 时间顺序回测；预测区间（Z(0.80)·MAE·√horizon）；区间覆盖率；样本量/非零天数；冷启动/间歇需求状态；WAPE 分母 0 → 不用 NaN 冒充准确率 | DecisionEnginesTest 4 项 |
| 预测误差数据集 | **DONE** | forecast-error 聚合器（V4.5 已接）+ 引擎 Backtest 输出 | V4.5/V4.6 测试沿用 |
| 异常识别 | **DONE** | 11 类型（负库存/流水不一致/覆盖不足/交货统计缺失/交货波动/突增/骤降/长期零销量/成本异常），4 分类（真实异常/季节波动/数据错误/数据不足）+ 依据/严重度/发现日 | DecisionEnginesTest 4 项 |
| 呆滞与资金占用 | **DONE** | 最后销售日/呆滞天数/呆滞阈值/过量库存/周转天数/资金占用（正式成本池结果）；无销售记录→NOT_ENOUGH_DATA（不虚构） | DecisionEnginesTest 2 项 + E 场景 |
| 多仓调拨 | **DONE** | 富余/短缺（锁定扣除）/运输天数/调拨后库存预测/逐条不变量校验（失败关闭）/每源只一条避免重复调拨 | DecisionEnginesTest 3 项 + F 场景 |
| 参数治理 | **DONE** | Parameter（名称/值/单位/范围/版本/来源/生效期/批准状态/修改说明）+ Pack（不可变/版本 +1/差异解释/过期检测）+ 四级来源 + APPROVED 仅显式批准可达且已批准不可改 | DecisionEnginesTest 4 项 |
| 决策追溯 | **DONE（隔离内存）** | DecisionTrace（ID/快照/参数版本/算法版本/输入摘要/摘要/原因/风险/操作/过期代次）+ 追加式 Store（重算不覆盖/操作登记/代次过期/摘要稳定）；持久化跨重启 OUT_OF_SCOPE（正式侧需载荷审批） | DecisionEnginesTest 3 项 + GUI E2E |

算法版本 `V47-1`；输入摘要 SHA-256 前 16 hex。

## 2. 数据来源（正式 Service / Repository，全部隔离 SQLite）

| 数据 | 来源 | 状态 |
|---|---|---|
| 库存/锁定/待检/破损/不可售 | `TradeInventoryLedgerService.overview`（含 reservedScaled） | 正式 ✅ |
| 成本（unitCost/capital） | overview 成本池（MAVG/FIFO，D-08 已批口径） | 正式 ✅ |
| 需求历史 + 覆盖天数 + 最后销售日 | `ledger` 全量扫描（OUT 按 documentDate 归位；覆盖=有记录日） | 正式 ✅ |
| 采购在途 | `TradeOrderRepository.searchVisible(PURCHASE)` 未完成行 | 正式 ✅ |
| 采购价格基线 | 采购订单行价（中位数 vs 最新 → priceChangePct） | 正式 ✅ |
| 商品停用 | `masterData.listGoods().status` | 正式 ✅ |
| 供应商 | 采购订单 partyId → 名称 | 正式 ✅ |
| 供应商交货统计 | 正式模型无此数据 → Facts 传 null，引擎标注"参数不足" | 如实缺失 ⚠ |
| 分级（ABC） | 成本池金额累计 70/90 | 正式 ✅ |

不依赖 SyntheticWorld；正式适配器的 6 个决策数据集（V4.5/V4.6）保持原路径。

## 3. 参数状态

- 决策中心参数包：`PROVISIONAL-1` / `NON_PRODUCTION_PROVISIONAL_PARAMETERS`（与 DecisionParameters.provisionalDefaults 对齐：0.95/7/2.0/1/1/90/30）。
- 参数修改产生新版本（场景 C：PROVISIONAL-2），差异可解释（`lead.days：7.0 → 14.0`）。
- `APPROVED_POLICY_PARAMETERS` 只能经 `approve(批准人, 依据)` 显式产生；已批准包不可直接修改。Q9 未决 → 生产参数未升级；临时参数不得用于真实采购决策。
- 采纳建议生成的采购**草稿**描述携带参数版本，供人工复核。

## 4. GUI 完成情况（`DecisionCenterView`，billing-formal-isolated dev 候选）

- 8 个区：补货建议（采纳/忽略/延后/解释）、安全库存、需求预测、呆滞与资金、异常、多仓调拨、决策历史 + 顶部状态栏（数据截止/参数版本+临时标记/质量计数/计算耗时/重新计算/导出预览）。
- 每条建议可打开解释（数据质量→安全库存步骤→补货依据→预测→异常→健康，含算法版本/参数版本/输入摘要）。
- 后台计算（`Task` + 守护线程），FX 属性只在 Platform 线程更新；计算中的按钮禁用与状态提示；empty/error 状态；COST 撤权后金额为 null（页面不显示旧数字）；EXPORT 撤权导出拒绝。
- 决策历史展示 决策ID/快照/参数版本/操作/过期；重算产生新代次（旧决策 stale，不覆盖）。
- 集成：`FormalWorkspaceView` 第 4 Tab（`workspace-decision-tab`）；`UnifiedIsolatedApp` 统一入口。

## 5. 真实业务 Service 集成（第十二阶段 A–H，`FormalDecisionCenterTest` 10/0/0/0）

| 场景 | 验证 | 独立期望 |
|---|---|---|
| A 正常补货 | 期初+采购+14 销售日 → 位置 6 < ROP 7 → 建议 3 件；SS=5 真实计算（非固定回退）；追溯登记 | 目标 9 − 位置 6 = 3 |
| B 在途采购 | 采购订单 10 件 → 在途 10 → 位置 16 ≥ ROP → 建议正确消失（在途只算一次） | position = 可用 + incoming |
| C 供应商延迟 | 参数版本 PROVISIONAL-2（lead 14）→ SS 7 / ROP 11 / 预计到货 +14 天；差异解释 | 目标 = ceil(0.2667×21)+7 = 13 − 6 = 7 |
| D 需求突增 | 追加销售 3 件 → 位置 3、σ 上升 → SS 7 / ROP 10 / 建议 9；重算新决策不覆盖旧决策 | 目标 = ceil(0.3×14)+7 = 12 − 3 = 9 |
| E 长期无销售 | 最后销售 2026-01-10 → 呆滞（≥60 天）+ 资金占用 + LONG_ZERO 异常 + 冷启动预测 + 补货拒绝 | 天数≈320 |
| F 多仓调拨 | 富余 40/缺口 15 → 建议 15；真实执行调拨（正式库存作业）→ 重算后建议消失 | min(40,15)=15 |
| G 数据不足 | 无期初/无历史/无成本 → 覆盖不足+成本缺失提示 → 安全库存回退且状态如实 → 补货拒绝、预测冷启动、金额 null | quantity 0 |
| H 权限撤销 | 撤 COST → 重算金额 null；撤 INVENTORY EXPORT → 数据集导出拒绝 | 即时生效 |
| 采纳→草稿 | adopt → 正式 `TradeOrderService.create` 采购草稿；二次采纳拒绝 | draft>0 |
| 性能 | 全量 compute 计时（<60s 守卫） | 实测见 §7 |

## 6. 测试执行结果（实测）

- 引擎模块 `billing-inventory-intelligence`：**48/0/0/0**（新增 DecisionEnginesTest 37 + 既有 11）。
- `billing-formal-isolated`：新增 `FormalDecisionCenterTest` **10/0/0/0**、`DecisionCenterStageTest` **2/0/0/0**（真实 Stage：后台计算→解释→延后→重算→采纳→历史过期）。
- 全 reactor 回归：以 reactor 日志为准（`build/v47-reactor2.log`）。
- 既有 23 项适配器/质量测试 + UnifiedIsolated/DatasetBrowser Stage 测试回归通过（Tab 数 3→4 已更新）。

## 7. 性能结果（实测）

- 2000 SKU 全量建议（安全库存+补货+预测+异常+健康+摘要）：`adviseAllHandlesTwoThousandSkusQuickly` 通过（守卫 <15s；引擎单测类 37 项整体耗时 <1s 量级）。
- 决策中心真实计算：A–H 夹具（8 条输入）compute 秒级；GUI 后台计算不阻塞 FX（Task/守护线程）。
- 全 reactor 计时以日志为准。

## 8. 安全检查结果

- 本轮新增代码无新 SQL：全部经既有参数绑定 Repository/Service；R7/Semgrep/门禁规则零改动。
- 提交经 BillingSecurityGate 实跑（结果随提交记录：BSG_OK 与 sink 统计）。
- 权限负例：模块/仓库/COST/EXPORT/撤权即时生效（H 场景 + 既有适配器负例）。

## 9. 剩余风险（如实）

1. 决策追溯为隔离内存存储：重启丢失；正式侧持久化=载荷变更，需 B1/C 审批。
2. 供应商交货统计缺失（正式模型无此数据）：提前期来自参数（来源已标注，参数不足）。
3. 预测基于 90 天窗口；间歇需求仅保守回退（无专用 Croston 类模型）——不虚报精度。
4. 临时参数（Q9 未决）：建议不得用于真实采购决策；草稿仍携参数版本供复核。
5. 采纳 → 采购草稿在 FX 线程内校验与创建（dev 工具可接受；正式版应移至后台任务）。
6. 成本异常阈值（25%）/滞销阈值（60 天）等为临时参数，随参数治理可调。

## 10. 下一阶段依赖

- V4.8：决策中心接入统一产品壳（已完成 4-Tab 集成；V4.8 需要统一导航/首页/备份恢复整合）。
- Q9 用户批准：生产参数与正式政策升级的唯一前置。
- B1/C 审批：正式载荷/正式数据接入。
- 真实供应商交货数据：需要正式业务录入后统计（或保持参数回退并标注）。
