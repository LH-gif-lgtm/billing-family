# P4_R2_SCREENSHOT_INDEX

目录：`docs/trade-fusion/p4-r2-sales/screenshots/`

来源：真实 JavaFX `Scene.snapshot`，由 `TradeGuiE2ETest#twoIdentitySalesClosureThroughRealWindows` 生成。
主窗口 1440×900，浅色主题，另有销售视觉矩阵。

## 1. 登录与基础资料

| # | 文件 | 内容 |
|---:|---|---|
| 1 | `s00-login-a.png` | A 真实登录窗口 |
| 2 | `s00-login-b.png` | B 真实登录窗口 |
| 3 | `s00-goods-management.png` | 商品管理 |
| 4 | `s00-customer-management.png` | 客户/供应商列表 |
| 5 | `s00-warehouse-management.png` | 仓库列表 |
| 6 | `s00-unit-management.png` | 单位列表 |
| 7 | `s00-fund-account.png` | 资金账户与净额 |
| 8 | `03-unit-new.png` | 新增单位 |
| 9 | `06-unit-edit.png` | 编辑单位 |
| 10 | `02-goods-new.png` | 新增商品/SKU |
| 11 | `03-goods-edit.png` | 编辑商品 |
| 12 | `03-goods-detail.png` | 商品详情 |
| 13 | `04-supplier-new.png` | 新增客户/供应商 |
| 14 | `04-supplier-detail.png` | 往来单位详情 |
| 15 | `05-warehouse-new.png` | 新增仓库 |
| 16 | `05-warehouse-detail.png` | 仓库详情 |

## 2. 销售订单与审核

| # | 文件 | 内容 |
|---:|---|---|
| 17 | `s01-sales-new.png` | 新建销售订单两行明细 |
| 18 | `s01-sales-list.png` | 销售订单列表 |
| 19 | `s01b-sales-filter.png` | 按销售订单编号筛选 |
| 20 | `s02-sales-edit.png` | 编辑销售草稿 |
| 21 | `s03-sales-self-reject.png` | A 自审失败，订单仍草稿 |
| 22 | `s04-sales-approval-b.png` | B 的销售审核页 |
| 23 | `s10-sales-completed.png` | 销售订单完成 |
| 24 | `s11-sales-order-detail.png` | 销售订单详情（出库后） |
| 25 | `s20-final-sales-order.png` | 最终详情：应收已结清 |
| 26 | `s20b-customer-sales-history.png` | 客户销售历史 |
| 27 | `s21-relogin-a.png` | A 重新登录窗口 |
| 28 | `s22-persisted-sales.png` | 重新登录后的销售列表 |

## 3. 销售出库、库存与成本

| # | 文件 | 内容 |
|---:|---|---|
| 29 | `s05-sales-ship-1.png` | 第一次出库 3/5 |
| 30 | `s06-sales-ship-2.png` | 第二次出库 4/10 |
| 31 | `s07-sales-ship-3.png` | 第三次出库 3/5 |
| 32 | `s12-inventory.png` | 销售后库存 |
| 33 | `s13-cost.png` | 销售成本池/分录 |

## 4. 应收、收款与核销

| # | 文件 | 内容 |
|---:|---|---|
| 34 | `s12-ar.png` | 三张应收（90/160/90） |
| 35 | `s13-receipt-1.png` | 新增收款 200.00，含备注 |
| 36 | `s14-allocation-1.png` | 核销 AR1 90.00 |
| 37 | `s15-allocation-2.png` | 核销 AR2 110.00 |
| 38 | `s16-allocation-3.png` | 收款 140.00 核销 AR2 50.00 |
| 39 | `s17-allocation-4.png` | 核销 AR3 90.00 |
| 40 | `s18-receipts-closed.png` | 两张收款全部核销 |
| 41 | `s19-ar-closed.png` | 三张应收全部结清 |
| 42 | `s19b-ar-detail.png` | 应收详情与来源订单 |
| 43 | `s19c-payment-detail.png` | 收款详情、备注、核销分配 |

## 5. 销售视觉矩阵

| # | 文件 | 视口/缩放 |
|---:|---|---|
| 44 | `sales-visual-1280x720-light.png` | 1280×720 浅色 100% |
| 45 | `sales-visual-1366x768-light.png` | 1366×768 浅色 100% |
| 46 | `sales-visual-1440x900-light.png` | 1440×900 浅色 100% |
| 47 | `sales-visual-1600x900-light.png` | 1600×900 浅色 100% |
| 48 | `sales-visual-1920x1080-light.png` | 1920×1080 浅色 100% |
| 49 | `sales-visual-1440x900-dark.png` | 1440×900 深色 100% |
| 50 | `sales-visual-1280x720-scale125.png` | 1280×720 浅色 125% 字号 |
| 51 | `sales-visual-1280x720-scale150.png` | 1280×720 浅色 150% 字号 |

说明：

- 矩阵只覆盖销售订单页。
- 125%/150% 是 JavaFX 根字号缩放，不是 OS DPI 切换。
- 1280×720 + 150% 有省略/滚动，无控件重叠。

## 6. 统计

```text
截图总数：51
真实 JavaFX Scene：51
静态设计稿：0
登录窗口：2
基础资料：14
销售/审核：12
出库/库存/成本：5
应收/收款/核销：10
视觉矩阵：8
```
