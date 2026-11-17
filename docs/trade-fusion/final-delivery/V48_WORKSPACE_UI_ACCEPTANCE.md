# V4.8 统一工作台 UI 验收（外壳 / 首页驾驶舱 / UX / 数据安全）

- 日期：2026-11-17；结论：**统一壳导航、首页驾驶舱、页面切换与数据安全页在真实 Stage 可用；
  视觉基线沿用正式 CSS；空状态/错误态/权限态明确**
- 边界：隔离候选（dev）；正式载荷零改动

## 1. 外壳（`UnifiedProductShell`）

| 元素 | 实现 | 验收 |
|---|---|---|
| 顶部应用栏 | 产品标识 + 隔离账套标签 + 当前用户/角色 + COST/EXPORT 徽标 + 主题切换 + 退出 | Stage 测试渲染断言 |
| 全局导航 | 首页 / 商贸经营 / 财务分析 / 数据集（25）/ 智能库存中心 / 数据安全 / 家庭中心 | 逐项导航 + 正式页面锚点断言（#monthLabel/#tabs/#periodBox/#backupTable/#identityLabel） |
| 统一通知 | 底部状态栏（成功/拒因/页面失败） | 导航状态断言；失败路径显示"页面加载失败：<原因>" |
| 统一退出 | `Platform.exit()` → App.stop() 关闭数据库 | 壳测试 + 重启持久化测试 |

## 2. 首页驾驶舱（真实数据，遵守权限）

| 卡片 | 数据来源 | 权限语义 |
|---|---|---|
| 采购待办/销售待办 | 正式订单 searchVisible（未取消/未关闭计数） | 无模块 BROWSE → "—" |
| 库存行 | 正式 inventory overview.total | 无 INVENTORY BROWSE → "—" |
| 库存金额 | 成本池合计（≤1000 行扫描） | 无 COST → "—" |
| 应收未结/应付未结 | `sumOpenReceivableBalance` / `sumOpenPayableBalance` | 无往来 BROWSE → "—" |
| 账户净额 | `fundLedger.netForAccount` 合计 | 无资金 BROWSE → "—" |
| 补货建议/库存异常 | 决策中心最近快照（未计算则"未计算"提示） | 不触发隐藏计算；参数版本可见 |
| 家庭收支区 | 正式 `dashboard.fxml` 嵌入 | 正式页面自身权限语义 |

- 无演示数据；不虚构实时数字；未计算状态明确提示。

## 3. UX 一致性

- 表格/分页/筛选：数据集浏览器沿用 V4.6（7/页、多字段排序、导出预览）；商贸/报表页面沿用正式控件。
- 空状态：数据集浏览器 placeholder；决策中心各页 placeholder（"暂无数据：请点击重新计算"）。
- 错误态：决策中心计算失败保留旧快照并提示（无半成品）；壳页面失败显示横幅。
- 无权限：数据集/决策中心页面拒绝态（沿用 V4.5/V4.7）；首页 "—"；导出按钮置灰 + 服务二次拒绝。
- 二次确认：决策采纳弹确认框（测试注入钩子）；正式备份/恢复沿用正式 PIN/确认词流程。
- 主题：正式 CSS 基础；壳提供深色切换（最小实现，见差距登记）。

## 4. 数据安全页（P9 整合）

- 直接嵌入正式 `security.fxml`：备份列表/恢复/数据库检查/余额体检——与家庭财务共享同一备份机制；
  候选不另造备份系统；不会把未授权用户数据混入备份（正式备份按账套/权限实现）。
- 独立安装隔离：候选数据目录显式（`billing.isolated.home`），不触碰真实 `%LOCALAPPDATA%\Billing`；
  V3 便携双部署证据（A/B 账本/备份/导出/日志独立）沿用。

## 5. 页面清单与加载结果（真实 Stage）

| 页面 | 资源 | Stage 断言 |
|---|---|---|
| 首页 | 组合：摘要卡片 + `/fxml/dashboard.fxml` | `#monthLabel` 存在；摘要卡片渲染 |
| 商贸经营 | `/fxml/trade_workbench.fxml` | `#tabs`（TabPane）存在 |
| 财务分析 | `/fxml/reports.fxml` | `#periodBox` 存在 |
| 数据集 | dev `DatasetBrowser`（25 集） | datasetCount=25、sales-orders 行数 |
| 智能库存中心 | dev `DecisionCenterView` | `#decision-center-recompute`/`#decision-center-status` |
| 数据安全 | `/fxml/security.fxml` | `#backupTable` 存在 |
| 家庭中心 | `/fxml/family_center.fxml` | `#identityLabel` 存在 |

注：正式页面位于 ScrollPane 内，测试在导航后执行 applyCss/layout 再断言（与正式 Shell 的页面切换行为一致）。

## 6. 残余

- 深色主题为壳级内联切换（正式主题管理器未接入候选，落 V4.9）；
- 真实 DPI/多分辨率矩阵：沿用正式 V3 证据；候选壳未做逐尺寸截图矩阵（V4.9）；
- 首页"家庭收支"区依赖正式 dashboard 页面加载，候选未重排其布局。
