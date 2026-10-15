# Billing 桌面首页高保真复刻材料包

## 首页第二轮精修

- [验收记录](refinement-round2/HOMEPAGE_REFINEMENT_ROUND2.md)
- [1586×992 JavaFX 实现图](refinement-round2/javafx-dashboard-final-1586x992.png)
- [参考图与实现图并排对照](refinement-round2/reference-left-javafx-right-3172x992.png)

整理时间：2026-10-13

分支：`phase3-ui-upgrade`

基线提交：`d62d199`（标签 `billing-phase3-dashboard-v1`）

本目录只保存桌面首页视觉复刻所需的参考图、真实 JavaFX 截图、对照图、显示环境和源文件清单。
本轮没有修改业务逻辑、权限模型、数据库结构或页面样式，也没有进入阶段三 D/E/F。

## 1. 原始参考图

原始 1586×992 桌面参考图位置：

`docs/screenshots/phase3-final/reference/reference-desktop-1586x992.png`

材料包内副本：

`docs/ui-reference/reference/reference-desktop-1586x992.png`

参考图属性：

- 像素尺寸：1586×992
- 图片 DPI：96×96
- SHA-256：`75FA357D7CB072C8461E7471193DAF535BE701EAE32424A0935233116CC3B766`

## 2. 真实 JavaFX 截图

本轮使用真实入口和隔离测试账本运行 JavaFX，并执行真实成员登录、授权数据加载和首页渲染。
截图不是 FXML 预览，也不是生成式图片。

| 文件 | 尺寸 | 用途 |
| --- | ---: | --- |
| `captures/javafx-dashboard-physical-2379x1488.png` | 2379×1488 | JavaFX 窗口在 150% 缩放下的原始物理像素裁图 |
| `captures/javafx-dashboard-normalized-1586x992.png` | 1586×992 | 折算回 CSS 像素，与参考图同尺寸比较 |
| `compare/reference-left-javafx-right-1586x992.png` | 3188×992 | 左侧参考图、16px 间隔、右侧真实实现 |

截图账本位置为 `C:\BillingUiReference\fixture\rich\prog`，由 `UiSnapshotTool` 通过现有 Service
创建合成测试数据。截图没有使用或打开真实用户账本。

### 截图过程

1. `UiSnapshotTool#renderAllPages` 在 `C:\BillingUiReference\fixture` 创建隔离的 Schema V2 测试账本。
2. `UiSnapshotTool#captureLiveLoginAndDashboard` 启动真实 `com.billing.Launcher`。
3. 自动完成成员选择、错误 PIN 提示、正确登录和首页真实数据加载。
4. 窗口逻辑尺寸固定为 1586×992。
5. 抓屏进程工作在 2560×1600 原始物理桌面；JavaFX 保持 Windows 150% 渲染。
6. 原始窗口物理裁图为 2379×1488，再按 1.5 缩放折算为 1586×992。

第一次系统级抓图被 Codex 悬浮层遮挡，已经判定为无效且未作为交付物。最终截图在抓图前重新
确认 Billing 的前台和置顶顺序，并人工检查画面，不含悬浮层和其他窗口。

截图专项测试真实结果：`Tests run: 1, Failures: 0, Errors: 0, Skipped: 0`，`BUILD SUCCESS`。
本轮只整理材料，因此没有重复执行此前已经通过的 589 项完整回归。

## 3. 显示与 DPI 环境

| 项目 | 实测值 |
| --- | --- |
| 主显示器物理分辨率 | 2560×1600 |
| Windows 逻辑桌面 | 1707×1067 |
| Windows AppliedDPI | 144 DPI |
| Windows 缩放 | 150% |
| 参考图 | 1586×992，96 DPI |
| JavaFX 主窗口逻辑尺寸 | 1586×992 |
| JavaFX `outputScale` | 1.5 |
| JavaFX 窗口原始物理尺寸 | 2379×1488 |
| JavaFX Scene 内容逻辑尺寸 | 1572×955 |
| 同尺寸比较图 | 1586×992 |

`capture-environment.properties` 保存了同一组机器可读参数。

## 4. 首页源文件清单

### FXML

| 文件 | 作用 |
| --- | --- |
| `src/main/resources/fxml/shell.fxml` | 侧边栏、品牌区、顶部场景、身份区、主题按钮、内容容器和状态栏 |
| `src/main/resources/fxml/dashboard.fxml` | 月份主卡、提醒区、指标卡容器、图表、最近交易、目标、加载和错误状态 |

### CSS

| 文件 | 作用 |
| --- | --- |
| `src/main/resources/css/base.css` | 几何尺寸、间距、圆角、卡片、导航、图表和现有几何插画 |
| `src/main/resources/css/theme-light.css` | 奶油白、青绿、语义色和浅色场景令牌 |
| `src/main/resources/css/theme-dark.css` | 深色主题令牌及场景颜色 |

### Controller 与视图模型

| 文件 | 作用 |
| --- | --- |
| `src/main/java/com/billing/ui/shell/ShellController.java` | 侧栏导航、身份切换、主题、状态栏、品牌和页面装载 |
| `src/main/java/com/billing/ui/dashboard/DashboardController.java` | 首页数据加载、状态呈现、KPI/提醒卡构建、图表、下钻和快捷记账 |
| `src/main/java/com/billing/ui/viewmodel/DashboardViewModel.java` | 经授权 Service 获取并整理首页金额、趋势、分类、余额和目标 |
| `src/main/java/com/billing/ui/control/AppIcon.java` | JavaFX `SVGPath` 功能图标，不依赖图片文件 |

`source-manifest.sha256` 固定了上述文件和视觉证据的 SHA-256，可用于确认后续复刻是否基于同一版源码。

## 5. 现有插画资源与可替换性

当前 `src/main/resources` 中没有 PNG、JPG、SVG、GIF 或 WebP 插画文件。现有“插画”分为两类：

1. `AppIcon` 在 Java 代码中生成 `SVGPath`，用于导航和功能图标。
2. `shell.fxml` 与 `dashboard.fxml` 中的 `Region` 节点，通过 `base.css` 画云、山、太阳、房屋和树。

可替换性结论：

- 顶部场景位于 `shell.fxml` 的 `landscape-art` Pane，装饰节点没有 `fx:id`，Controller 不读取它们；
  可以整体替换为本地 `ImageView` 或分层图片，不影响导航和身份逻辑。
- 月份主卡场景位于 `dashboard.fxml` 的 `dashboard-hero-art` Pane，装饰节点同样不参与 Controller；
  可以独立替换，不影响金额、权限、按钮或图表。
- 侧边栏 `brandMark` 会由 `ShellController` 动态放入 `AppIcon`。替换品牌插画时需要调整这一行 UI
  初始化代码，范围明确，但不需要改业务服务。
- 提醒卡和指标卡由 `DashboardController` 动态创建。要加入独立插画，需要在卡片构建方法中增加
  纯展示节点；金额和统计仍继续使用现有 ViewModel。
- 图表使用原生 JavaFX `LineChart`、`BarChart` 和 `PieChart`。卡片装饰可以独立替换，图表本体应
  继续由真实授权数据驱动。

## 6. 对照结论

并排图确认当前差距主要来自视觉素材，而不是业务数据：

- 顶部缺完整蓝天、小屋、树丛、猫咪和前后景层次。
- 侧边栏品牌仍是线框图标，宽度和导航节奏比参考图紧。
- 月份卡的日历、植物背景和右侧离线信息布局未达到参考图表现力。
- 提醒卡缺功能图标、下钻箭头和右下装饰。
- 四张指标卡缺圆形语义图标及植物、钱包、金币、建筑装饰。
- 图表标题缺图标；空数据状态缺饼图和植物插画。
- 当前卡片更平、更密，圆角、阴影和内边距弱于参考图。

具体缺失资源、建议尺寸和替换点见 `MISSING_ILLUSTRATIONS.md`。

## 7. 安全边界

- 未修改数据库迁移、财务算法、权限或 Service。
- 未读取或写入真实账本。
- 没有把全屏原始抓图纳入材料包，避免记录桌面上的其他程序。
- 成品图只包含 Billing 窗口，数据目录为专用测试路径，不包含 Windows 用户名。
- 下一步只有在用户确认后，才制作插画并修改首页 FXML/CSS。
