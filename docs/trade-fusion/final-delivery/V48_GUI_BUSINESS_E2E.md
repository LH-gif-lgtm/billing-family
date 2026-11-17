# V4.8 全系统 JavaFX GUI E2E 验收

- 日期：2026-11-17；结论：**统一壳真实 Stage 验收完成（导航/跨模块/重启/撤权/决策中心）；
  正式业务闭环沿用既有真实窗口证据链；测试分层如实记录**
- 环境：Windows 11 / Java 21 / JavaFX 21 / 隔离 SQLite（`@TempDir` 或 `build/formal-isolated-*`）

## 1. 本轮新增真实 Stage 测试（全部真实控件，非 API 模拟）

### 1.1 `UnifiedProductShellStageTest` 3/0/0/0

| 测试 | 操作（真实控件） | 断言 |
|---|---|---|
| shellNavigatesAllModulesInOneStage | 单 Stage 上依次点击 7 个导航项 | 首页 `#monthLabel`、商贸 `#tabs`、报表 `#periodBox`、数据集 25 集、决策中心 `#decision-center-recompute`、数据安全 `#backupTable`、家庭 `#identityLabel` 逐项存在；状态栏同步 |
| crossModuleConsistencyAndRestartPersistence | 点击数据集导航 → 选择 sales-orders → 经正式服务创建订单 → 刷新；点击首页 → 摘要；点击重新计算 → 后台任务；关闭 Stage → 重启同一账套 | 数据集 1→2 行；首页销售待办=2（同源）；决策计算完成且首页摘要可读；重启后订单仍 2 行、用户身份正常渲染 |
| revocationTakesEffectImmediatelyInShell | 首页摘要与 COST 徽标 → 运行期撤销 COST → 重新进入首页 → 重建壳检查徽标 | 初始库存金额有值；撤权后首页金额 "—"、新壳 COST 徽标 "—" |

### 1.2 `UnifiedIsolatedStageTest` 1/0/0/0

统一壳承载正式商贸 FXML（`#tabs`）+ 25 数据集浏览器；正式写入 → 数据集刷新（1→2 行）。

### 1.3 `DecisionCenterStageTest` 2/0/0/0

- 决策中心全流程（V4.7）：真实按钮触发后台计算 → 解释对话框 → 延后 → 重算（旧决策过期）→ 采纳（正式采购草稿）→ 决策历史。
- 经统一壳导航进入决策中心并返回首页（`#decision-center-recompute` 存在）。

## 2. 正式业务闭环（继承既有真实窗口证据，主源码本轮零变更）

| 闭环 | 证据 |
|---|---|
| 期初建账→试算平衡→冲销→重建 | `TradeGuiE2ETest#openingBalanceLoopThroughRealWindows`（真实窗口，V1/V2 证据） |
| 采购→入库→应付→付款→核销；销售→出库→应收→收款→退货 | `TradeGuiE2ETest` 20 项（V3.1 历史证据）+ `TradeBusinessFlowTest` 10 项（服务层） |
| 审核/入库/退货/调拨/盘点/报损/质量/凭证穿透 | `TradeGuiE2ETest` + 正式工作台 FXML（本轮通过壳嵌入复核 `#tabs` 加载） |
| 报表中心（商贸 Tab/分页打印/导出） | V3.1 证据 + V4.6 报表 29 项 |

**诚实说明**：本轮未重跑 `TradeGuiE2ETest` 全套（受保护文件保持未提交修改；正式主源码自 1291d45 零变更，
历史真实窗口证据仍对应同一官方代码；受保护测试文件本身的本地修改不参与提交）。候选壳的嵌入加载
已由 Stage 测试复核。

## 3. 异常业务闭环（映射到既有验证）

| 场景 | 证据 |
|---|---|
| 库存不足/超额退货/超额核销 | 正式服务负例测试（`TradeBusinessFlowTest`、`ReceiptAllocationTest`、`SupplierPaymentLifecycleTest`） |
| 重复提交/破幂等 | 同上 + 决策二次采纳拒绝 |
| 部分入库/部分核销 | 正式服务测试（部分执行/部分核销用例） |
| 退款/冲销/事务回滚 | 正式 V14/V3 测试沿用 |
| 数据库只读/损坏 | V3 便携验收（损坏库 exit 2、坏 data.dir exit 5） |
| 无权限/撤权/会话过期 | V4.5/V4.7 适配器负例 + 场景 H + 壳撤权测试 |
| 报表 1000+ 行 | V4.6（1005 行 21 页/导出 1006 行/排序逐行一致） |

## 4. 测试分层记录（不得跨层推导）

| 层 | 本轮状态 |
|---|---|
| Service（正式模块） | 1297+ 历史证据沿用（主源码未变，未重跑全量） |
| SQLite 集成（p5-modern） | **322/0/0/0**（UI 2 / 引擎 48 / 集成 186 / formal-isolated 38 / 原型 48） |
| ViewModel/Stage（隔离） | 壳 3 + 统一入口 1 + 决策中心 2 + 数据集浏览器 1（均真实 Stage） |
| GUI E2E（正式工作台） | 历史 20 项证据沿用（本轮未重跑整套，见 §2 说明） |
| ZIP 候选 | V4.9 范围（本轮候选为 dev 运行入口，非发行包） |

## 5. 结论

- 统一壳在真实 Stage 可导航/可操作/可重启/可撤权；跨模块事实一致；
- 正式业务 GUI 证据链保持（未变代码沿用），本轮未伪造重跑；
- 剩余 GUI 缺口：正式壳事件的候选实时推送（无事件总线，按指令不建）、深色主题严格接入、DPI 矩阵（V4.9）。
