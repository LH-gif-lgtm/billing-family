# P4_WORKBENCH_REPORT

## 实现

- 新增一级导航 `商贸经营`（分组“商贸”），FXML：`trade_workbench.fxml`
- 控制器：`TradeWorkbenchController`
- 7 个 Tab：工作台、基础资料、采购、销售、库存、往来资金、会计
- 工作台统计来自真实仓储：
  - 商品数、往来单位数
  - 最近 200 张采购/销售订单
  - 库存数量合计
  - 应收/应付未核销
- 最近业务表：订单号、类型、日期、往来单位、金额、状态

## 验证

- `mvn -q -DskipTests compile`：PASS
- `FxmlLoadTest` 加载 `TRADE` 页面：PASS
- `DesignSystemTest` 导航分组/图标：PASS
- `CommandPaletteTest` 动态命令数：PASS
- `ShellUiTest` 分组标题：PASS

## 未完成

- 无写操作、无单据编辑、无图表、无筛选/分页。
- 未做真实 GUI 截图。
- 未做 125%/150% DPI。

```text
工作台只读：IMPLEMENTED
写操作：NOT_IMPLEMENTED
视觉验收：NOT_VERIFIED
```
