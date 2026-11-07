# P4_NAVIGATION_SPEC

## 一级导航

```text
商贸（新增分组）
└── 商贸经营  -> /fxml/trade_workbench.fxml
```

- 使用现有 `NavItem`/`NavGroup` 机制；`TRADE` 加入 `IMPLEMENTED` 测试集合。
- 图标复用现有 `txn`，未新增无法显示的字符。
- 侧边栏分组测试动态统计，未跳过组非空断言。

## 页面内导航

```text
商贸工作台
├── 工作台
├── 基础资料
├── 采购
├── 销售
├── 库存
├── 往来资金
└── 会计
```

## 状态

- 当前模块高亮：由 `TabPane` 负责。
- 面包屑：未实现；页面标题承担一级定位。
- 未保存离开提醒：本页只读，`canLeave()` 默认 true。
- 页面缓存：`PageLoader` 缓存，`onShow()` 刷新数据。

## 未来拆分

P4-2+ 可把每个 Tab 拆为独立 NavItem/FXML；当前不拆，避免生成空壳页面。

```text
导航：IMPLEMENTED
Tab：IMPLEMENTED（只读）
面包屑：NOT_IMPLEMENTED
写页面路由：NOT_IMPLEMENTED
```
