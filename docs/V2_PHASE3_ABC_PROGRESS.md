# Billing V2.0 阶段三 A/B/C 当前进度记录

记录时间：2026-10-12

当前分支：`phase3-ui-upgrade`

阶段二基线：`58578cd`
阶段二回滚标签：`billing-phase2-complete`

> 当前工作已按用户要求暂停。本文记录暂停点，不代表阶段三 A/B/C 已最终验收完成。

## 1. 已完成事项

### A. 视觉规范与首页布局拆解

- 已读取并测量桌面参考图（1586×992）和移动参考图（941×1672）。
- 已建立阶段三设计规范：品牌色、语义色、字体、8px 间距、圆角、阴影、卡片、图表、表格、状态、深色主题、大字号和插画规则。
- 已建立首页可执行布局规范：默认窗口 1440×900、侧边栏目标 220px、顶部场景 112px、内容外边距 24px、主图表 55/45、最近交易与目标 62/38。
- 规范文档：
  - `docs/V2_PHASE3_UI_DESIGN_SPEC.md`
  - `docs/V2_PHASE3_DASHBOARD_LAYOUT.md`

### B. 首页第一版实现

- 首页已重排为“家庭财务驾驶舱”：
  1. 家庭月历窗景与当前月份。
  2. 当前成员、角色、离线状态和隐私口径。
  3. 待确认账单与预算提醒。
  4. 本月收入、支出、结余和当前可见账户总资产。
  5. 近 12 个月收支趋势和本月支出分类。
  6. 最近交易和家庭/个人储蓄目标。
  7. 近 30 日支出与可见账户余额分布。
- 储蓄目标来自 `FamilyFinanceService.savingsGoals(actor)`，继续受阶段二授权边界保护；没有使用模拟 UI 数据。
- 新增加载、空数据、未登录/无权、失败重试等状态。
- 图表可安全进入授权账单页面；快速记账进入现有真实记账服务。
- 四张原有图表能力全部保留，其中两张主要图表置于首屏，两张次级图表置于首屏之后。
- 浅色和深色主题增加同名语义 token，未在业务 CSS 中写死颜色。
- 默认窗口由 1180×720 调整为 1440×900；最小窗口仍保留 980×620 兼容性。

### 桌面外壳校正

- 侧边栏现在从窗口顶部贯穿，与桌面参考图结构一致。
- 顶部场景只属于右侧内容区，不再横跨品牌侧边栏。
- 品牌与当前身份使用内置 `AppIcon` 矢量图标，未使用 Emoji 作为主要产品图标。
- 未改变页面导航、阶段二权限服务或财务算法。

### 启动稳定性修复

实机启动时发现一个此前自动测试未覆盖的问题：应用首次登录发生在主 Scene 创建之前，旧代码把这个无 Scene 的 Stage 设为对话框 owner，当前 JavaFX 会触发空指针并阻断启动。

已做最小修复：

- `MemberLoginDialog` 只在 owner 已具备 Scene 时绑定 owner。
- `UiErrors` 使用相同保护，避免首次登录凭据错误时再次触发空指针。
- 应用内成员切换、二次验证和错误弹窗在主 Scene 存在时仍正常绑定窗口。

该修复已通过编译和相关自动测试，但暂停前尚未完成第二次完整的可见窗口登录截图确认。

## 2. 已生成的视觉证据

截图目录：`docs/screenshots/phase3-dashboard-v1/`

重点文件：

- `03-shell-dashboard-large.png`：1600×1000、浅色、有真实临时账本数据。
- `01-shell-dashboard-light.png`：1280×800、浅色、有数据。
- `02-shell-dashboard-dark.png`：1280×800、深色、有数据。
- `04-shell-dashboard-150pct-light.png`：150% 字号走查。
- `10-shell-empty-light.png`：空账本外壳状态。
- `empty-dashboard.png`：空账本首页状态。
- `_failures.txt`：本轮 JavaFX 渲染异常清单，当前为“无渲染异常”。

这些 PNG 来自真实 JavaFX FXML、CSS、Controller 和临时 SQLite 账本的运行时渲染，不是生成图片。为了符合“可见桌面程序启动截图”的更严格验收，仍需在恢复后完成一次登录成功后的窗口级截图。

## 3. 已执行测试及真实结果

### 阶段三开始前基线

- 命令：`mvn -B test`
- 结果：588 项通过，0 失败，0 错误，0 跳过，`BUILD SUCCESS`。

### 首页、布局、设计系统与对比度

- 命令：`mvn -B "-Dtest=DashboardAndReportUiTest,LayoutGeometryTest,DesignSystemTest,FxmlLoadTest,ColorContrastTest" test`
- 结果：43 项通过，0 失败，0 错误，`BUILD SUCCESS`。

### 外壳校正回归

- 命令：`mvn -B "-Dtest=ShellUiTest,LayoutGeometryTest,DesignSystemTest,FxmlLoadTest,ColorContrastTest" test`
- 结果：41 项通过，0 失败，0 错误，`BUILD SUCCESS`。

### 截图渲染

- 命令：设置 `BILLING_SNAPSHOT_DIR` 后执行 `mvn -B "-Dtest=UiSnapshotTool" test`
- 结果：1 项通过，0 失败，0 错误，`BUILD SUCCESS`；有数据、空数据、浅色、深色和 150% 字号截图均已生成。

### 登录修复相关回归

- 命令：`mvn -B "-Dtest=FamilySecurityTest,FxmlLoadTest,ShellUiTest" test`
- 结果：21 项通过，0 失败，0 错误，`BUILD SUCCESS`。

### 尚未执行

- 尚未在当前最终代码状态执行 `mvn -B clean verify`。
- 因此不能宣称当前最终版本 588+ 全量测试已经通过。

## 4. 当前修改文件

### 业务/UI 源码

- `src/main/java/com/billing/BillingApplication.java`
- `src/main/java/com/billing/ui/UiErrors.java`
- `src/main/java/com/billing/ui/dashboard/DashboardController.java`
- `src/main/java/com/billing/ui/security/MemberLoginDialog.java`
- `src/main/java/com/billing/ui/shell/ShellController.java`
- `src/main/java/com/billing/ui/viewmodel/DashboardViewModel.java`
- `src/main/resources/css/base.css`
- `src/main/resources/css/theme-light.css`
- `src/main/resources/css/theme-dark.css`
- `src/main/resources/fxml/dashboard.fxml`
- `src/main/resources/fxml/shell.fxml`

### 测试与截图工具

- `src/test/java/com/billing/support/UiSnapshotTool.java`
- `src/test/java/com/billing/ui/DashboardAndReportUiTest.java`
- `src/test/java/com/billing/ui/LayoutGeometryTest.java`

### 文档与截图

- `docs/V2_PHASE3_UI_DESIGN_SPEC.md`
- `docs/V2_PHASE3_DASHBOARD_LAYOUT.md`
- `docs/V2_PHASE3_ABC_PROGRESS.md`
- `docs/screenshots/phase3-dashboard-v1/`

## 5. 数据安全状态

- 未修改 `V1__init.sql`，未新增数据库迁移，Schema 仍为 V2。
- 未修改财务核心算法、金额精度、余额推导或阶段二权限模型。
- 开发和截图只使用 `target/phase3-runtime-20261012/` 下的临时测试账本。
- 未对真实用户账本执行恢复、覆盖、清空或测试写入。
- 临时账本、日志和构建产物位于 Git 忽略范围，当前 Git 变更清单中没有 SQLite、日志、PIN、密钥或用户配置。

## 6. 当前尚未完成

1. 完成可见桌面程序登录后的窗口级截图，并与参考图做最终并排复核。
2. 根据最终截图确认是否微调：顶部插画细节、卡片高度、身份区密度和首屏信息量。
3. 执行 `mvn -B clean verify`，报告最终测试总数。
4. 检查 Git 敏感文件排除情况，建立阶段三 A/B/C 安全检查点提交。
5. 输出正式首轮交付说明并暂停等待用户确认 D。

## 7. 当前差异与已知风险

- 当前插画由 JavaFX 本地形状构成，较参考图的手绘房屋、树叶和猫更简洁；优点是完全离线、高 DPI 清晰、无素材授权风险。
- 参考图在单屏内展示更多内容；JavaFX 版将次级洞察和最近交易放入滚动区域，以保证 980×620 和大字号下不挤压关键数字。
- 图表目前提供页面级下钻，尚未将具体分类或月份筛选上下文带到账单页；这应在用户确认首页视觉后再做，不应在本轮扩大范围。
- 首次登录 owner 空指针已修复并通过相关测试，但仍需要恢复工作后完成一次真实登录成功验证。

## 8. 恢复工作时的顺序

1. 确认仍在 `phase3-ui-upgrade` 分支且工作区内容未丢失。
2. 使用临时测试账本启动程序，完成登录和 1440×900 窗口截图。
3. 只针对截图明显偏差做一轮首页微调。
4. 执行完整 `mvn -B clean verify`。
5. 创建 Git 检查点并输出阶段三 A/B/C 首轮交付，随后暂停等待用户确认。
