# P5-R8 合成场景管理报告

## 范围

场景管理只存在于 `p5-prototype` 内存中。启动命令仍为：

```bash
mvn -f p5-prototype/pom.xml javafx:run
```

不访问正式 SQLite、正式业务 Service、真实账本、用户数据目录、发行目录或网络。

## 实现

| 类 | 作用 |
|---|---|
| `DemoScenario` | 10 个演示场景的标题和口径 |
| `SyntheticScenarioProvider` | 只在内存保存当前场景 |
| `SyntheticDataProvider.fresh(DemoScenario)` | 按场景重建隔离状态 |
| `SyntheticBusinessRepository.switchScenario` | 管理员专用切换，重建当前内存数据 |
| `Workbench.buildScenarioMenu` | 顶栏“场景”菜单，展示当前场景并切换 |

场景清单：

1. 全新空账本。
2. 正常经营。
3. 销售旺季。
4. 库存积压。
5. 低库存补货。
6. 应收逾期。
7. 供应商付款。
8. 大量退货。
9. 多仓调拨。
10. 财务异常排查。

## 权限与隔离

- 只有 `ADMIN` 可切换场景；A/B、业务员、只读、无成本身份切换会拒绝。
- 切换会重建内存演示数据，清空当前会话内的新建订单、库存流水、方案等改动。
- 不保存方案到磁盘；退出应用即重置。
- 不使用随机数字拼凑；每个场景仍使用同一套合成商品、往来单位和业务关联。

## 测试

`SyntheticBoundaryTest.demoScenariosResetIsolatedStateAndRemainAdminOnly` 覆盖：

- 非管理员切换拒绝。
- 管理员切换到低库存补货后，库存 <= 6、历史方案清空、旧调拨引用不再存在。
- 切回正常经营后，基础库存和调拨演示数据恢复。

离线原型测试：15 项，0 失败，0 错误，4 项真实 Stage 按环境变量跳过。

真实 Stage 测试：16 项，16 通过，0 失败，0 错误，0 跳过，BUILD SUCCESS。

新增 `scenarioMenuRebuildsIsolatedDemoStateAndRestoresNormalData` 通过真实 JavaFX 控件事件切换场景，断言库存、方案和调拨状态重建，并恢复 NORMAL 基线数据。截图：`scenarios-reorder.png`、`scenarios-normal-restored.png`。

## 2026-11-11 R8-R2 数字复核

智能分析与全局搜索合入后（提交 887019e），原型测试基线更新为：

```text
离线（默认）：11 边界 + 6 真实 Stage 跳过 = Tests run 17, Skipped 5, BUILD SUCCESS
真实 Stage（P5_PROTOTYPE_STAGE=true）：17 项全过，0 跳过，BUILD SUCCESS
```

上文的 15/16 为当时树状态的记录，保留不改写；以本节为最终口径。
