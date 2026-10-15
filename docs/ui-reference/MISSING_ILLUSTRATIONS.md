# 桌面首页缺失插画素材清单

本清单以 1586×992 桌面参考图为目标，只覆盖首页。建议源尺寸按 2×制作，透明素材使用 PNG-32；
简单功能图标使用 24×24 SVG 路径。所有资源必须放在项目内部并完全离线加载。

| 编号 | 缺失素材 | 建议源尺寸 | 背景 | 建议资源路径 | 目标位置 | 替换方式 |
| --- | --- | ---: | --- | --- | --- | --- |
| A01 | 顶部蓝天、白云与远山底图 | 2692×256 | 不透明 | `images/dashboard/top-sky-2x.png` | 顶部内容区 1346×128 | 替换 `landscape-art` 的 CSS 色块背景 |
| A02 | 红顶小屋、树丛与前景枝叶 | 1120×256 | 透明 | `images/dashboard/top-house-garden-2x.png` | 顶栏右侧约 560×128 | 作为独立 `ImageView` 右下对齐 |
| A03 | 趴卧猫咪 | 240×128 | 透明 | `images/dashboard/top-cats-2x.png` | 小屋前方约 120×64 | 独立图层，避免与小屋绑定 |
| A04 | 侧边栏品牌小屋 | 176×120 | 透明 | `images/brand/sidebar-home-2x.png` | 品牌区显示约 88×60 | 替换 `brandMark` 中的线框 `AppIcon` |
| A05 | 月份日历和叶片 | 300×260 | 透明 | `images/dashboard/month-calendar-2x.png` | 月份主卡左侧 150×130 | JavaFX 继续叠加动态月份文字 |
| A06 | 月份主卡远景植物 | 1200×240 | 透明 | `images/dashboard/month-landscape-2x.png` | 主卡背景右侧 | 替换 `dashboard-hero-art` 几何节点 |
| A07 | 待确认账单文件/票据装饰 | 240×160 | 透明 | `images/dashboard/alert-pending-2x.png` | 提醒卡右下 120×80 | 动态卡片增加只读 `ImageView` |
| A08 | 预算提醒铃铛和植物 | 240×160 | 透明 | `images/dashboard/alert-budget-2x.png` | 预算卡右下 120×80 | 同上 |
| A09 | 收入卡嫩芽 | 192×144 | 透明 | `images/dashboard/kpi-income-2x.png` | 收入卡右下 96×72 | 不进入金额安全区 |
| A10 | 支出卡钱包 | 192×144 | 透明 | `images/dashboard/kpi-expense-2x.png` | 支出卡右下 96×72 | 同上 |
| A11 | 结余卡金币 | 192×144 | 透明 | `images/dashboard/kpi-net-2x.png` | 结余卡右下 96×72 | 同上 |
| A12 | 资产卡银行建筑/金库 | 192×144 | 透明 | `images/dashboard/kpi-assets-2x.png` | 资产卡右下 96×72 | 同上 |
| A13 | 图表空状态饼图与植物 | 320×240 | 透明 | `images/dashboard/chart-empty-2x.png` | 分类图中央 160×120 | 只在无支出时显示 |

## 功能图标补充

以下不是手绘插画，但参考图中缺少后会明显降低完成度。建议统一放在
`src/main/resources/icons/dashboard/`，使用 24×24 SVG 路径并由 CSS 主题色着色：

- 待确认账单图标
- 预算提醒铃铛
- 收入上箭头
- 支出下箭头
- 结余等号
- 资产饼图/银行
- 收支趋势柱形图
- 分类饼图
- 刷新
- 下钻箭头

## 制作限制

- 不直接从第三方素材站下载版权不明资源。
- 不把参考图整张裁切后当作应用背景；每个素材应当独立、透明、可替换。
- 插画不得包含金额、月份或用户身份文字；动态文字继续由 JavaFX 渲染。
- 素材应预留安全区，不能遮挡金额、权限说明、按钮和图表交互。
- 深色主题至少需要可调透明度或单独的深色变体，不能简单整体降低亮度。
