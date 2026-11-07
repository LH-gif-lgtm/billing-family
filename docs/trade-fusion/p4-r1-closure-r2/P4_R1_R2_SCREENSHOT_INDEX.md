# P4_R1_R2_SCREENSHOT_INDEX

截图目录：`docs/trade-fusion/p4-r1-closure-r2/screenshots/`

来源：真实 JavaFX `Scene.snapshot`，由 `TradeGuiE2ETest` 生成。
除特别注明外，主窗口为 1440×900、浅色主题。

## 1. 登录与双身份

| # | 文件 | 内容 |
|---:|---|---|
| 1 | `12-login-a.png` | A 的真实登录窗口（成员选择） |
| 2 | `12-login-b.png` | B 的真实登录窗口（成员选择） |
| 3 | `01-workbench-a.png` | A 的工作台，身份“商贸用户 1” |
| 4 | `01-workbench-b.png` | B 的工作台，身份“商贸用户 2” |

## 2. 基础资料

| # | 文件 | 内容 |
|---:|---|---|
| 5 | `03-unit-new.png` | 新增单位对话框 |
| 6 | `06-unit-edit.png` | 编辑单位对话框 |
| 7 | `06-unit-management.png` | 单位管理列表 |
| 8 | `02-goods-new.png` | 新增商品/SKU 对话框 |
| 9 | `02-goods-management.png` | 商品管理列表（SKU-A / SKU-B） |
| 10 | `03-goods-edit.png` | 商品编辑对话框 |
| 11 | `03-goods-detail.png` | 商品详情与关联 SKU |
| 12 | `04-supplier-new.png` | 新增供应商对话框 |
| 13 | `04-supplier-management.png` | 供应商/客户列表 |
| 14 | `04-supplier-detail.png` | 供应商详情与最近采购 |
| 15 | `05-warehouse-new.png` | 新增仓库对话框 |
| 16 | `05-warehouse-management.png` | 仓库列表 |
| 17 | `05-warehouse-detail.png` | 仓库详情 |
| 18 | `21-goods-disable-confirm.png` | 停用商品确认 |
| 19 | `21-goods-disabled.png` | 停用后的商品列表 |

## 3. 采购与审核

| # | 文件 | 内容 |
|---:|---|---|
| 20 | `07-purchase-new.png` | 新建采购订单，两行明细 |
| 21 | `07-purchase-list.png` | 采购列表，草稿 |
| 22 | `07b-purchase-filter.png` | 按订单编号筛选结果 |
| 23 | `09-purchase-edit.png` | 编辑采购草稿 |
| 24 | `08-order-detail.png` | 订单详情（提交后） |
| 25 | `10-approval-a.png` | A 的独立采购审核页 |
| 26 | `11-self-approve-rejected.png` | A 自审失败，订单仍为草稿 |
| 27 | `12-approval-b.png` | B 的独立采购审核页 |
| 28 | `12-b-approved.png` | B 审核后采购列表，审核人=商贸用户 2 |
| 29 | `20-final-order.png` | 最终采购列表，已完成 |
| 30 | `20-final-order-detail.png` | 最终订单详情、三次收货、审核留痕 |

## 4. 分批收货与对账

| # | 文件 | 内容 |
|---:|---|---|
| 31 | `14-receipt-1.png` | 第一次部分收货 3 / 5 |
| 32 | `15-receipt-2.png` | 第二次部分收货 4 / 10 |
| 33 | `16-receipt-3.png` | 第三次部分收货 3 / 5 |
| 34 | `17-inventory.png` | 库存 10/20、累计入库、流水 |
| 35 | `18-cost.png` | 成本池与成本分录 |
| 36 | `19-payable.png` | 三张入库单应付，合计 190.00 |

## 5. 尺寸、主题、字号矩阵

| # | 文件 | 视口/缩放 |
|---:|---|---|
| 37 | `visual-1280x720-light.png` | 1280×720，浅色，100% |
| 38 | `visual-1366x768-light.png` | 1366×768，浅色，100% |
| 39 | `visual-1440x900-light.png` | 1440×900，浅色，100% |
| 40 | `visual-1600x900-light.png` | 1600×900，浅色，100% |
| 41 | `visual-1920x1080-light.png` | 1920×1080，浅色，100% |
| 42 | `visual-1440x900-dark.png` | 1440×900，深色，100% |
| 43 | `visual-1280x720-dark.png` | 1280×720，深色，100% |
| 44 | `visual-1280x720-scale125.png` | 1280×720，浅色，125% 字号 |
| 45 | `visual-1280x720-scale150.png` | 1280×720，浅色，150% 字号 |

说明：

- 矩阵只截图“商贸工作台”；不是每个业务页在所有尺寸下都单独截图。
- 125%/150% 是 JavaFX 根字号缩放，不是操作系统 DPI 切换。
- 1280×720 @150% 下统计卡片和页签出现省略/滚动，未出现控件重叠；这是开放项。

## 6. 结论

```text
截图数量：45
截图来源：真实 JavaFX Scene
静态设计稿替代：无
登录窗口：2 张（A/B）
主窗口/基础资料/采购/审核/收货/对账：34 张
视觉矩阵：9 张
合计：45 张
```
