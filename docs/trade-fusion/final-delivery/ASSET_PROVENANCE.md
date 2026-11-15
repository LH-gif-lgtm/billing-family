# 应用素材来源与许可登记（G0V2-18）

STATUS: UNCONFIRMED_PENDING_OWNER

- 日期：2026-11-15
- 用途：登记发行物内非依赖类素材（图片/图标/字体）的来源与许可状态；本文件由
  `tools/security/LicenseAudit.mjs --asset-provenance` 读取 `STATUS:` 行。
- 当前结论：**待项目所有者确认来源**（不得由工程自动标记 CONFIRMED）。

## 1. 事实清单

- 图片素材：13 个 PNG，全部位于 `src/main/resources/images/dashboard/**`，
  于提交 `fbe2063`（"integrate dashboard illustration assets"）一次性引入；
  PNG 内无 tEXt/iTXt/zTXt 元数据（无作者/来源/版权字段）。
- 字体：发行物与资源目录内**没有**捆绑任何字体文件（无 ttf/otf/woff/woff2）；
  UI 仅通过 CSS 引用系统字体族 `Microsoft YaHei UI / Microsoft YaHei / Segoe UI /
  PingFang SC / sans-serif`，不构成字体再分发。
- 图标：未引入第三方图标库；界面图标由上述 PNG 或 JavaFX 内置形状/文本绘制。
- 仓库与文档中未检索到 Unsplash/Pexels/Flaticon/iconfont/CC0/attribution 等
  第三方素材署名或许可线索。

## 2. 逐文件哈希（用于冻结与复核）

| SHA-256 | 路径 |
|---|---|
| b140c7ee094d3afa82c0933e39a9845ced13e23bd1580b7dc7d1a5ffebdf3c4b | src/main/resources/images/dashboard/alerts/alert-budget-2x.png |
| 90f0c43d609612b0a169c4977974cc72313736b8f9b787a47efd23df0f25b945 | src/main/resources/images/dashboard/alerts/alert-pending-2x.png |
| 91599cb0d2173c0dd8ca23913d960d8e292665940e0da8bc8b7a953cdc4a6c2d | src/main/resources/images/dashboard/brand/sidebar-home-2x.png |
| fed303ca0c1686e097c1f579f3dde456ee139df63433daf2c10482a1aad7cb6f | src/main/resources/images/dashboard/chart/chart-empty-2x.png |
| add06e7bd28e6ddfb8e4d6eb758937df6ed197a46fba537bace32b6ba553e533 | src/main/resources/images/dashboard/kpi/kpi-assets-2x.png |
| 15a7cb9b2d1daa2836c734b66c94b2c35a8d80e1c320a24513b00762d70cb555 | src/main/resources/images/dashboard/kpi/kpi-expense-2x.png |
| 10728affe66e4e436ceda2265fd9f038f99cd8343e95b27976025313baaaadff | src/main/resources/images/dashboard/kpi/kpi-income-2x.png |
| d11730e9615e8952f76487d93051509dd6691ab8f194258e046d9c850fa6cfc1 | src/main/resources/images/dashboard/kpi/kpi-net-2x.png |
| 18293f0af493471f81e080f444aca88fc639bd15d33b4952eb519dad96a7a32e | src/main/resources/images/dashboard/month/month-calendar-2x.png |
| c200dda895b9a71610c62e659d85b9ad5ec0ea728621ef81f6dd070816460d39 | src/main/resources/images/dashboard/month/month-landscape-2x.png |
| 3c8988ae84bd2f6186e1cc39cb98f4619eb4b6edd741b4d509f0df7254308f8b | src/main/resources/images/dashboard/top/top-cats-2x.png |
| 813fa843cb12742d4ae46042913ba2926e836b3bb9494be08cdac168de08d898 | src/main/resources/images/dashboard/top/top-house-garden-2x.png |
| ae2b2b3c924ea71bdbe40f3ca8c0b18e16a338f9023b7b2e7884e3d99c9ea3f9 | src/main/resources/images/dashboard/top/top-sky-mountains-2x.png |

## 3. 确认方式（唯一可关闭路径）

由项目所有者书面确认以下之一后，将首行 STATUS 改为 `STATUS: CONFIRMED` 并记录日期：

1. 上述 13 个图片为本项目自产（或委托设计且已获再分发授权）；或
2. 说明外部来源并附可再分发许可（需允许离线打包分发）。

在确认前，`LicenseAudit.mjs` 将素材项保持 `REVIEW_REQUIRED`，发行物不声称"许可全部闭合"。
