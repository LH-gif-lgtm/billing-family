# P4_COMPONENT_SPEC

## 1. 已使用组件

| 组件 | 实现 | 用途 |
|---|---|---|
| AppShell / 侧边栏 | 现有 `ShellController` + `NavItem.TRADE` | 一级入口 |
| 页面容器 | `StackPane.page-root` + `ScrollPane` + `VBox` | 统一页面 |
| 页面标题 | `page-title/page-subtitle/page-body` | 标题/说明 |
| 统计卡 | `VBox.card` + `card-label/card-value/card-hint` | 7 个指标 |
| Tab 容器 | JavaFX `TabPane` | 7 个模块 |
| 表格 | `TableView<Row>` + `CONSTRAINED_RESIZE_POLICY` | 只读数据 |
| 空状态 | `Label("暂无数据")` | 空表 |
| 刷新 | `Button.secondary-button` | 重新读取 |
| Toast | `ToastCenter.show` | 错误提示 |
| 金额 | `Money.ofMinor().format()` | `¥1,234.56` |
| 数量 | `Quantity.ofScaled().toDecimal()` | 4 位小数 |

## 2. 表格约定

- 所有列文本只读；不使用可编辑单元格。
- 金额列右对齐尚未实现（后续统一 `Tables.rightAligned`）。
- 不加载全量 10k 订单；当前 `listRecent(200)` / 凭证 50。
- 不做客户端排序/分页；后续大表使用虚拟化。

## 3. 表单约定（未实现）

P4-2+ 写页面必须：

- 使用 `MoneyInput`/`QuantityField`/`DateInput` 现有控件；
- 提交前调用 Service 校验；
- 防重复提交；
- 错误写回字段；
- 不在 Controller 拼 SQL。

## 4. 主题

- 继承 `theme-light.css` / `theme-dark.css`；
- 未新增硬编码颜色；
- 未新增不可显示图标字符；导航图标使用现有 `txn`。

## 5. 限制

```text
写表单：NOT IMPLEMENTED
DocumentLinesEditor：NOT IMPLEMENTED
Customer/Product Picker：NOT IMPLEMENTED
分页/虚拟化：NOT IMPLEMENTED
视觉截图：NOT VERIFIED
```
