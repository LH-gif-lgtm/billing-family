# P4_BASELINE_AUDIT

- 起始 HEAD：`ccf8b144c2a8bfdc3b1f27bd14398709b223c7f9`
- 分支：`feature/trade-fusion-p4-ui`
- Schema：V12，82 表，未修改
- Java：21.0.11；JavaFX 21.0.12；SQLite JDBC 3.53.4.0；JUnit 5.12.2
- 现有 UI：家庭财务 15 个 NavItem，17 个 FXML；**此前没有商贸 UI**
- 现有商贸后台：75 个 Java 类；采购/销售/库存/资金/往来/成本/凭证服务已存在
- 现有入口：`Launcher` → `AppContext` → `AppServices`；商贸服务由 `TradeServices.create(Database)` 独立装配
- 现有测试：1125 / 0 / 0 / 2

## 关键发现

1. `AppServices` 未装配 `TradeServices`；P4 页面通过 `TradeServices.create(database)` 惰性装配。
2. 商贸 Repository 缺少列表查询（goods/parties/orders），P4 新增只读列表方法。
3. 商贸 UI 没有登录身份绑定；P4 工作台只读，不执行敏感写操作。
4. 原 Billing 视觉系统已有 `page-root/card/section-title` 等类，P4 复用，不另起一套主题。
5. `NavItem` 新增 `TRADE` 与 `NavGroup.TRADE`，加入现有侧边栏。
6. FXML 加载测试已把 `TRADE` 纳入已实现页面；未删除/跳过任何测试。

## 约束

- 未修改真实账本、发行物、旧 MDB。
- 未执行生产迁移。
- 未 push。
- P4 页面使用独立测试数据库（JUnit `@TempDir`），不连接 `%LOCALAPPDATA%\Billing`。

```text
P4-0 基线：PASS
商贸 UI 起点：无
商贸后台：已有
```
