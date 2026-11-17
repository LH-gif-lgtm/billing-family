# V4.9 真实 JavaFX GUI E2E 报告

- 日期：2026-11-17
- 入口：隔离集成候选 `UnifiedIsolatedApp`（单 Stage `UnifiedProductShell`）
- 结果：`UnifiedProductShellStageTest` **4 / 0 / 0 / 0**、`UnifiedIsolatedStageTest` 1 / 0 / 0 / 0、`DecisionCenterStageTest` 2 / 0 / 0 / 0、`DatasetBrowserStageTest` 1 / 0 / 0 / 0
- 环境：Windows 11 / Java 21 / JavaFX 21 / 真实 Stage（非 ViewModel 模拟）

## 1. 全流程用例（本轮新增）

`UnifiedProductShellStageTest#fullWorkflowThroughRealControlsAndRestart`：

| 步骤 | 实际执行方式 | 断言 |
|---|---|---|
| 启动/登录 | `UnifiedIsolatedApp.build()`（隔离账套，正式认证） | 壳与 7 页可渲染；`#shell-user` 显示用户 |
| 采购/销售业务事实 | 正式订单服务写入（1 张采购 + 1 张销售） | 数据集与首页同源 |
| 数据集浏览 | 真实导航 + 数据集选择控件 | 采购订单 2 行、销售订单 2 行 |
| 导出 | 真实“导出预览”按钮 `#dataset-browser-export` | 提示“导出预览生成：3 行”（表头+2 数据行） |
| 首页驾驶舱 | 真实导航 | 销售待办 2、采购待办 2 |
| 财务分析 | 真实导航 | 正式 `#periodBox` 加载 |
| 智能库存 | 真实“重新计算”按钮 `#decision-center-recompute` | 后台完成，状态“完成…” |
| 数据安全 | 真实导航 | 正式 `#backupTable` 加载 |
| 家庭中心 | 真实导航 | 正式 `#identityLabel` 加载 |
| 退出→重启 | `stop()` → 同一隔离目录重新 build | 采购/销售各 2 行、首页待办 2，数据持久 |

## 2. 既有多页/跨模块用例（本轮回归）

- `shellNavigatesAllModulesInOneStage`：7 页逐项导航 + 正式页面锚点；
- `crossModuleConsistencyAndRestartPersistence`：正式写入 → 数据集/首页同源 → 决策计算 → 重启持久；
- `revocationTakesEffectImmediatelyInShell`：运行期撤销 COST → 首页金额“—”、徽标“—”。

## 3. 关闭竞态修复（D49-02）

- 现象：全类首轮运行出现 JavaFX Application Thread `DbException: 数据库连接已关闭`（后台智能分析成功回调在数据库关闭后查询）。
- 修复：`UnifiedIsolatedApp.stop()` 先向正式单线程后台队列提交哨兵并等待既有任务完成，再从 FX 线程关闭数据库。
- 复测：连续两轮全类执行，**0 次**该异常，均 4/0/0/0。

## 4. 测试分层（不得跨层推导）

| 层 | 本轮状态 |
|---|---|
| 隔离候选真实 Stage | **当前执行通过**（4 + 1 + 2 + 1） |
| 正式工作台 `TradeGuiE2ETest` | **本轮已重跑：21 / 0 / 0 / 0**（574.4s；真实窗口；`BILLING_P4_R2_GUI_DIR`/`BILLING_P5_NATIVE_EXPORT_DIR` 指向隔离输出目录；受保护文件未修改、未提交） |
| ViewModel/服务层 | 55 项 formal-isolated + 正式全量 1329 项（含本 GUI 21 项） |

## 5. 残余

- 采购/销售单据录入步骤在隔离候选用例中经正式服务完成；正式 `TradeGuiE2ETest` 本轮已用真实窗口覆盖填表/审核/入库/退货/付款/盘点/报损/凭证等 21 项。
- 深色主题仍为壳级最小实现；多显示器/混合 DPI 未验证（当前单显示器 150% 缩放下通过）。
- 实际打印设备未验证（NOT_VERIFIED）。
- 受保护文件 `TradeGuiE2ETest.java` 仍有本地修改未提交；本轮仅执行，未覆盖/未提交，处置仍需用户决定。
