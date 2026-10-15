# Billing 首页插画接入第一轮验收记录

日期：2026-10-15

分支：`phase3-ui-upgrade`

范围：仅桌面首页装饰插画层，不涉及业务逻辑、权限、数据库、图表数据源或其他页面。

## 1. 接入结果

13 类素材已全部建立稳定的 classpath 路径，并按 `top / brand / month / alerts / kpi / chart` 分类保存于：

`src/main/resources/images/dashboard/`

具体来源、拆分方式、运行时文件名与尺寸见 `ILLUSTRATION_RESOURCE_MAPPING.md`。运行时路径同时登记于：

`src/main/resources/images/dashboard/asset-manifest.properties`

本轮实际替换区域：

- 顶部天空远山底图、小屋花园和独立猫咪；
- 侧边栏品牌小屋；
- 月份日历与月份卡远景；
- 待确认账单、预算提醒装饰；
- 收入、支出、结余、资产四张 KPI 卡片；
- 分类图空数据插画。

A05 原图中的固定“10月”已从插画层移除，月份仍由现有 JavaFX 数据绑定动态显示，避免月份变化后出现错误文字。A09～A12 从四宫格源图中独立拆分，运行时不加载整张素材表。

## 2. 真实 JavaFX 渲染证据

- 实际 JavaFX Scene 渲染：`integration/javafx-dashboard-illustrations-actual-1600x1000.png`
- 空账本/分类图空状态：`integration/javafx-dashboard-empty-state-actual.png`
- 归一化至参考图尺寸：`integration/javafx-dashboard-illustrations-normalized-1586x992.png`
- 并排对照（左参考、右实现）：`integration/reference-left-implementation-right-3172x992.png`

截图由项目内 `UiSnapshotTool#renderAllPages` 启动 JavaFX、连接隔离的临时演示账本并加载真实 FXML、Controller、Service 与 CSS 后输出，不是生成图或静态页面。为逐像素并排比较，1600×1000 原始渲染仅在对照副本中归一化为 1586×992；原图完整保留。

截图数据来自 `C:\BillingUiReference\fixture-illustrations-20261015` 专用临时账本，仅用于验收，未读取、复制或提交真实用户账本；截图内不包含 Windows 用户目录。

## 3. 与参考图的当前差异

本轮目标是“插画资源接入”，并未越界进行第二轮首页布局重构，因此仍有这些结构差异：

- 当前侧边栏宽约 220px，参考图约 260px；品牌区、导航间距和主按钮比例仍偏紧。
- 顶部插画已具备蓝天、远山、小屋、树木和猫咪，但当前头部高度较低，小屋与猫咪在横向区域内显得更扁。
- 月份卡的日历、远景已接入，现有月份动态文字与插画比例还需在下一轮精调。
- 提醒卡与 KPI 卡已有对应插画和柔和底色；参考图的圆形功能图标、箭头、阴影层次尚未在本轮增加。
- 图表保持真实业务数据与原控件实现；参考图的卡片留白、标题图标和网格细节尚未统一。
- 当前字体、窗口装饰和页面整体密度仍受既有布局约束，与参考图的舒展比例存在差距。

这些差异不影响插画资源独立替换，也不涉及财务数据或权限链。

## 4. 验证结果

执行：

```text
mvn -B clean verify
```

真实结果：

```text
Tests run: 589, Failures: 0, Errors: 0, Skipped: 0
BUILD SUCCESS
```

执行 JavaFX 实际渲染：

```text
BILLING_SNAPSHOT_DIR=target/ui-snapshots-integration
BILLING_SNAPSHOT_FIXTURE_HOME=C:\BillingUiReference\fixture-illustrations-20261015
mvn -B -Dtest=UiSnapshotTool#renderAllPages test
```

真实结果：

```text
Tests run: 1, Failures: 0, Errors: 0, Skipped: 0
BUILD SUCCESS
```

## 5. 安全边界

- 未修改数据库结构或迁移文件。
- 未修改财务计算、授权服务、图表数据来源与缓存策略。
- 未接入网络资源；所有插画均随应用离线打包。
- 未提交临时账本、日志、备份、凭据或用户配置。
- `docs/ui-reference.zip` 是本地冗余归档，不纳入本次提交。

## 6. 下一轮建议（本轮不实施）

待用户确认本轮插画风格后，再单独调整侧边栏比例、顶部高度、月份卡布局、卡片阴影/圆角和图表留白。不得据此自动扩展到其他页面。
