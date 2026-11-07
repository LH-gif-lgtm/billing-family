# P4_R3_GUI_E2E_REPORT

## 1. 本轮新增 GUI 门禁

`TradeGuiE2ETest#supplierPaymentClosureThroughRealWindows`：

```text
BILLING_P4_R2_GUI_DIR=docs/trade-fusion/p4-r3-settlement/screenshots \
mvn -Dtest='TradeGuiE2ETest#supplierPaymentClosureThroughRealWindows' test
```

结果：

```text
Tests run: 1, Failures: 0, Errors: 0, Skipped: 0
Time elapsed: 35.52 s
```

## 2. 路径

1. 隔离临时账本。
2. A 真实登录窗口登录。
3. 绑定商贸身份。
4. 通过真实 GUI 创建单位、商品/SKU、供应商、仓库。
5. 测试准备：用正式采购入库 Service 生成 1000/500 两张应付。
6. 应付中心：2 张应付、原额 1500、未付 1500。
7. 新增付款 800，核销 AP1 800。
8. 新增付款 500，核销 AP1 200、AP2 300。
9. AP1 结清，AP2 未付 200；未分配付款 0；资金净额 -1300。
10. 新增预付款 100，未分配付款 100。
11. 资金流水筛选“供应商付款”，3 笔 OUT。
12. 付款详情：备注、分配。
13. 往来中心：供应商角色、应付 200。
14. 对账页：应付原额 1500、已付 1300、未付 200、未分配付款 100、资金净额 -1300。
15. 视觉矩阵：AP 页 5 尺寸 + 深色 + 150% 字号。

## 3. 其他 GUI 回归

采购 GUI：

```text
Tests run: 1, Failures: 0, Errors: 0, Skipped: 0
Maven 总耗时 1:06
```

销售 GUI：

```text
Tests run: 1, Failures: 0, Errors: 0, Skipped: 0
Time elapsed: 60.40 s
```

销售 GUI 覆盖客户应收、两次收款、四次核销。

## 4. 五个门禁声明

| 门禁 | 状态 |
|---|---|
| 普通全量回归 | PASS（1155/0/0/5） |
| 采购 GUI | PASS（单独执行） |
| 销售 GUI | PASS（单独执行） |
| 采购付款 GUI | PASS（单独执行） |
| 统一结算 GUI | PASS（付款 GUI 覆盖 AP/付款/资金/往来/对账；销售 GUI 覆盖 AR/收款） |

普通 `mvn verify` 中三个 GUI 方法均跳过；均已显式执行，不把 skipped 当通过。

## 5. 真实性

- 真实 JavaFX 工具包、Stage、LoginController、DialogPane、Button 事件。
- 真实 Service 和隔离 SQLite。
- 截图来自 `Scene.snapshot`。
- 控件级自动化，不是 OS 鼠标坐标点击，也不是人工点击。

## 6. 截图

R3 目录：

- `r3-01-ap-center.png`
- `r3-01b-ap-detail.png`
- `r3-02-payment-*.png`
- `r3-03/04/05-allocate-*.png`
- `r3-05b-payment-detail.png`
- `r3-06-fund-flow.png`
- `r3-06b-fund-accounts.png`
- `r3-07-party-center.png`
- `r3-08-reconciliation.png`
- `r3-visual-*.png`

销售 AR/收款回归截图见 `p4-r2-sales/screenshots/`。

## 7. 限制

- 付款冲正 GUI 未开放。
- AP 页 E2E 只有 2 张，未点击下一页；Service 25 张分页测试覆盖。
- 统一资金流水 GUI 只有 3 笔；1000 笔性能由 Service 测试覆盖。
- OS DPI 未切换；使用根字号 150%。
- 人工点击：NOT_PERFORMED。

## 8. 结论

```text
采购付款 GUI：PASS
应付中心：PASS
付款/核销：PASS
资金流水：PASS
往来中心：PASS
对账页：PASS
采购/销售回归：PASS
```
