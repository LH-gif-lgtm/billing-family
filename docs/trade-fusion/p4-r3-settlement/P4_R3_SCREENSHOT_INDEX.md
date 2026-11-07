# P4_R3_SCREENSHOT_INDEX

目录：`docs/trade-fusion/p4-r3-settlement/screenshots/`

来源：真实 JavaFX `Scene.snapshot`，`TradeGuiE2ETest#supplierPaymentClosureThroughRealWindows`。
主窗口 1440×900 浅色，另含 AP 页视觉矩阵。

## 1. 主数据与付款基础

| # | 文件 | 内容 |
|---:|---|---|
| 1 | `03-unit-new.png` | 新增单位 |
| 2 | `06-unit-edit.png` | 编辑单位 |
| 3 | `02-goods-new.png` | 新增商品/SKU |
| 4 | `03-goods-edit.png` | 编辑商品 |
| 5 | `03-goods-detail.png` | 商品详情 |
| 6 | `04-supplier-new.png` | 新增供应商 |
| 7 | `04-supplier-detail.png` | 供应商详情 |
| 8 | `05-warehouse-new.png` | 新增仓库 |
| 9 | `05-warehouse-detail.png` | 仓库详情 |

## 2. 应付中心

| # | 文件 | 内容 |
|---:|---|---|
| 10 | `r3-01-ap-center.png` | 两张应付、原额 1500 |
| 11 | `r3-01b-ap-detail.png` | 应付详情、付款核销历史 |

## 3. 供应商付款与核销

| # | 文件 | 内容 |
|---:|---|---|
| 12 | `r3-02-payment-800_00.png` | 新增付款 800 |
| 13 | `r3-02-payment-500_00.png` | 新增付款 500 |
| 14 | `r3-02-payment-100_00.png` | 预付款 100 |
| 15 | `r3-03-allocate-1.png` | 核销 AP1 800 |
| 16 | `r3-04-allocate-2.png` | 核销 AP1 200 |
| 17 | `r3-05-allocate-3.png` | 核销 AP2 300 |
| 18 | `r3-05b-payment-detail.png` | 付款详情、备注、分配 |

## 4. 资金、往来、对账

| # | 文件 | 内容 |
|---:|---|---|
| 19 | `r3-06-fund-flow.png` | 统一资金流水，供应商付款 3 笔 |
| 20 | `r3-06b-fund-accounts.png` | 资金账户与净额 |
| 21 | `r3-07-party-center.png` | 供应商往来中心 |
| 22 | `r3-08-reconciliation.png` | 应收/应付/资金对账 |

## 5. AP 页视觉矩阵

| # | 文件 | 视口/缩放 |
|---:|---|---|
| 23 | `r3-visual-1280x720-light.png` | 1280×720 浅色 |
| 24 | `r3-visual-1366x768-light.png` | 1366×768 浅色 |
| 25 | `r3-visual-1440x900-light.png` | 1440×900 浅色 |
| 26 | `r3-visual-1600x900-light.png` | 1600×900 浅色 |
| 27 | `r3-visual-1920x1080-light.png` | 1920×1080 浅色 |
| 28 | `r3-visual-1440x900-dark.png` | 1440×900 深色 |
| 29 | `r3-visual-1280x720-scale150.png` | 1280×720 150% 字号 |

## 6. 关联回归截图

- 采购：`docs/trade-fusion/p4-r1-closure-r2/screenshots/`
- 销售应收/收款/核销：`docs/trade-fusion/p4-r2-sales/screenshots/`

## 7. 说明

- 29 张 R3 截图 + 前两阶段回归截图。
- 矩阵只覆盖应付中心页。
- 125% 字号未单独截图；150% 有截图。
- 静态设计稿：0。
