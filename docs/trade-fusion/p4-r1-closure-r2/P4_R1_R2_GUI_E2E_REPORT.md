# P4_R1_R2_GUI_E2E_REPORT

## 1. 执行方式

测试类：

```text
src/test/java/com/billing/ui/trade/TradeGuiE2ETest.java
```

命令：

```bash
BILLING_P4_R2_GUI_DIR=docs/trade-fusion/p4-r1-closure-r2/screenshots \
mvn -q -Dtest=TradeGuiE2ETest test
```

本次结果：

```text
Tests run: 1, Failures: 0, Errors: 0, Skipped: 0
Time elapsed: 61.75 s
```

正常 `mvn verify` 中该测试因未设置 `BILLING_P4_R2_GUI_DIR` 跳过；它是显式的手动 GUI 门禁，不是普通单测。

## 2. 真实性说明

本测试：

- 启动真实 JavaFX 工具包与真实 `Stage`。
- 使用真实 `MemberLoginDialog` / `LoginController` 登录窗口。
- A、B 分别通过登录窗口输入各自 PIN。
- 使用真实 `AuthenticationService`、`SecuritySession`、`TradeIdentityService`。
- 使用真实主窗口 `shell.fxml` 与真实 `trade_workbench.fxml`。
- 通过真实 `Button.fire()`、`TabPane` 选择、`DialogPane` 控件完成交互。
- 所有写操作经 Service，写入隔离临时 SQLite 数据库。
- 截图来自真实 `Scene.snapshot`。

**边界：**

- 这是 JavaFX 控件级自动化，不是操作系统级鼠标坐标点击，也不是人工点击。
- 没有使用静态设计稿或伪造图片。
- 没有连接真实家庭账本。

## 3. 完整路径

1. 创建隔离临时账本。
2. 初始化默认管理员 A，创建第二管理员 B 与独立 PIN。
3. 打开真实登录窗口，选择“我”，输入 A 的 PIN。
4. 打开主窗口，进入商贸经营，点击“绑定当前身份”。
5. 基础资料：
   - 新增单位 PCS/件。
   - 编辑单位名称为“件（已改）”。
   - 新增 SKU-A / SKU-B 两个商品。
   - 打开商品编辑、商品详情。
   - 新增供应商 SUP01，打开详情与最近采购。
   - 新增仓库 WH01，打开详情。
6. 采购：
   - 新建两行采购订单：9×5.00、20×7.00。
   - 按订单编号筛选，断言 1 行。
   - 编辑草稿为 10×5.00、20×7.00，总额 190.00。
   - 提交审核。
7. A 在“采购审核”点击审核通过，填写“A 自审”。
8. Service 拒绝；界面显示“审核失败：审核人不能与制单人或提交人相同”；订单仍为草稿。
9. 关闭 A 窗口。
10. 打开真实登录窗口，选择“审核人B”，输入 B 的 PIN。
11. B 打开新主窗口，进入商贸经营，绑定身份。
12. B 在“采购审核”审核通过，填写“B 复核通过”。
13. 采购列表显示：状态“已审核”，制单人“商贸用户 1”，审核人“商贸用户 2”。
14. 采购入库三次：
    - 3 / 5
    - 4 / 10
    - 3 / 5
15. 订单完成，库存 10/20，应付 190.00。
16. 查看库存、成本、应付页。
17. 查看最终订单详情：提交人 A、审核人 B、审核意见、三次入库单。
18. 停用商品并确认，再启用。
19. 视觉矩阵：5 个窗口尺寸、深浅主题、125%/150% 字号。

## 4. 断言

测试直接断言：

- 订单 `COMPLETED`。
- `submitted_by` 对应 A 的 Billing identity。
- `approved_by` 对应 B 的 Billing identity。
- SKU-A 库存 100000（10.0000）。
- SKU-B 库存 200000（20.0000）。
- 应付合计 19000 分。
- 3 张应付。
- 6 条履约关联。
- 6 条成本分录。

## 5. 证据

截图 45 张，见 `P4_R1_R2_SCREENSHOT_INDEX.md`。

关键证据：

- `12-login-a.png` / `12-login-b.png`：两个真实登录窗口。
- `11-self-approve-rejected.png`：A 自审失败且订单仍为草稿。
- `12-b-approved.png`：B 审核后采购列表显示审核人为 B。
- `20-final-order-detail.png`：最终订单详情、收货历史、审核留痕。
- `17-inventory.png` / `18-cost.png` / `19-payable.png`：三项对账。

## 6. 未覆盖

- 未使用 OS 级鼠标/键盘 Robot 点击；使用 JavaFX 控件事件。
- 未人工逐页点击。
- 未把系统 DPI 实际切到 125%/150%；使用根字号缩放模拟。
- 审核退回未纳入本 E2E 主链路；由 `TradeOrderManagementTest` 覆盖。
- 供应商/仓库/单位编辑未全部纳入 GUI 主链路；服务测试覆盖。

## 7. 结论

```text
真实 JavaFX 窗口：PASS
真实登录窗口 A/B：PASS
双身份异人审核：PASS
三次部分收货：PASS
库存/成本/应付 GUI 对账：PASS
截图：45 张
OS 级鼠标自动化：NOT_USED
人工点击：NOT_PERFORMED
```
