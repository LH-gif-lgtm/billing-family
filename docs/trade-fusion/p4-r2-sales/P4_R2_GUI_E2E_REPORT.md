# P4_R2_GUI_E2E_REPORT

## 1. 执行方式

测试类：

```text
src/test/java/com/billing/ui/trade/TradeGuiE2ETest.java
```

销售方法：

```text
twoIdentitySalesClosureThroughRealWindows
```

命令：

```bash
BILLING_P4_R2_GUI_DIR=docs/trade-fusion/p4-r2-sales/screenshots \
mvn -q -Dtest=TradeGuiE2ETest#twoIdentitySalesClosureThroughRealWindows test
```

本次结果：

```text
Tests run: 1, Failures: 0, Errors: 0, Skipped: 0
Time elapsed: 58.21 s
```

正常 `mvn verify` 未设置 `BILLING_P4_R2_GUI_DIR`，两个 GUI 方法都跳过；本方法已用显式命令单独执行并通过。

## 2. 真实性

- 真实 JavaFX 工具包与 Stage。
- 真实 `MemberLoginDialog` / `LoginController` 登录窗口。
- A、B 分别输入各自 PIN。
- 真实 `AuthenticationService` / `SecuritySession` / `TradeIdentityService`。
- 真实 `shell.fxml` / `trade_workbench.fxml`。
- 真实 JavaFX 控件事件（Button.fire、TabPane、DialogPane）。
- 所有写操作经 Service。
- 隔离临时 SQLite。
- 截图来自真实 `Scene.snapshot`。

边界：

- 控件级自动化，不是 OS 鼠标坐标点击，也不是人工点击。
- 没有使用静态设计稿。
- 没有连接真实账本。

## 3. 完整路径

1. 创建隔离账本。
2. 初始化 A，创建第二管理员 B 与独立 PIN。
3. A 真实登录窗口登录。
4. 进入商贸经营，绑定身份。
5. 基础资料：单位、SKU-A/B 商品、客户 CUST01、仓库 WH01、资金账户 RC-CASH。
6. 用正式采购收货服务备货 20/30（测试准备，不计作销售 GUI 操作）。
7. A 新建销售订单 9×10 + 20×12。
8. 按订单号筛选销售列表。
9. 编辑草稿为 10×10 + 20×12 = 340.00。
10. 提交审核。
11. A 在销售审核页自审，失败，订单仍为 DRAFT。
12. A 关闭窗口。
13. B 真实登录窗口登录。
14. B 在销售审核页审核通过。
15. B 分三次销售出库 3/5、4/10、3/5。
16. 订单 COMPLETED，库存 A10/B10。
17. 查看库存、成本、应收。
18. 收款 200.00，核销 90 + 110。
19. 收款 140.00，核销 50 + 90。
20. 应收余额 0，未分配 0，资金净额 340。
21. 查看应收详情、收款详情、客户销售历史。
22. 关闭 B，A 重新登录，验证订单和应收状态持久化。
23. 销售页面视觉矩阵。

## 4. 断言

- `submitted_by` = A 的 Billing identity。
- `approved_by` = B 的 Billing identity。
- 订单 COMPLETED。
- 库存 SKU-A = 100000（10.0000），SKU-B = 100000（10.0000）。
- 应收余额 = 0。
- 资金账户净额 = 34000 分。
- 收款单 = 2。
- 履约关联 = 6。
- 成本分录 = 8（2 备货入库 + 6 销售出库）。

## 5. 证据

51 张截图，见 `P4_R2_SCREENSHOT_INDEX.md`。

关键：

- `s00-login-a.png` / `s00-login-b.png`
- `s03-sales-self-reject.png`
- `s04-sales-approval-b.png`
- `s05/06/07-sales-ship-*.png`
- `s12-ar.png`
- `s13-receipt-1.png`
- `s14-17-allocation-*.png`
- `s18-receipts-closed.png`
- `s19-ar-closed.png`
- `s19b-ar-detail.png`
- `s19c-payment-detail.png`
- `s20-final-sales-order.png`
- `s22-persisted-sales.png`
- 9 张销售视觉矩阵。

## 6. 采购回归

采购 GUI E2E 在销售改动后再次执行：

```text
Tests run: 1, Failures: 0, Errors: 0, Skipped: 0
Time elapsed: 62.42 s
```

采购闭环未被销售改动破坏。

## 7. 未覆盖

- OS 级鼠标点击/人工点击。
- B 退回 → A 重新编辑 → A 再提交的 GUI 退回链路。
- 销售订单 UI 分页按钮真实翻页（服务测试 25 张覆盖）。
- OS 级 125%/150% DPI；使用根字号缩放。
- 销售页面视觉矩阵只覆盖销售订单页。

## 8. 结论

```text
真实 JavaFX 销售窗口：PASS
真实登录 A/B：PASS
双身份销售审核：PASS
三次销售出库：PASS
库存/成本/应收：PASS
两次收款与多应收核销：PASS
重新登录持久化：PASS
采购回归：PASS
人工点击：NOT_PERFORMED
```
