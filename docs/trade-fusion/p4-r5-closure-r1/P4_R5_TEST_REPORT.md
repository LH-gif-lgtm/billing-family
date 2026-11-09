# P4-R5 测试报告

## 1. 全量回归

```text
mvn -B clean verify
Tests run: 1261, Failures: 0, Errors: 0, Skipped: 17
BUILD SUCCESS
Total time: 05:12
```

17 个跳过：15 个真实 JavaFX GUI 方法需要 `BILLING_P4_R2_GUI_DIR`，已单独执行 15/15 通过；2 个 Windows 符号链接备份测试（环境不支持创建符号链接）。

## 2. 新增/扩展测试

| 测试 | 覆盖 |
|---|---|
| `InventoryLedgerTest` | 台账筛选/分页/卡片/流水/导出/仓范围/成本掩码/无会话/独立复算负例 |
| `InventoryPerformanceTest` | 1k/5k/10k 性能（perf tag，单独执行） |
| `InventoryAccessFoundationTest` | 会话绑定、动作/仓权限、撤销、拒绝审计 |
| `InventoryDefaultPermissionTest` | 绑定/V17 默认不授予仓范围、不派生 COST/EXPORT |
| `InventoryOperationsTest` | 调拨/领料/退料/报损/盘点/冲正/幂等 |
| `InventoryTransitCostTest` | 在途来源成本、分片、尾差、冲正、并发 |
| `QualityWorkflowTest` | 3+2+5、并发、超量、冲正、通用过账绕过、质量来源 |
| `TradeGuiE2ETest` | 15 组真实 GUI（7 R5 + 8 既有） |
| 迁移测试 | V15→V17 数据保留、视图、权限种子、FK |

## 3. GUI 单独执行

```text
Tests run: 15, Failures: 0, Errors: 0, Skipped: 0
Time: 427.0s
```

## 4. 断言特点

- 库存/成本/应收/应付/资金均为真实 SQLite 事实。
- 幂等键重放不重复扣库/记账。
- 失败事务回滚，不留下半套状态。
- 双身份审核分离；只读身份越权拒绝。
- 独立复算篡改负例能报差异。

## 5. 证据

- `evidence/r3-final-after/full-regression.txt`
- `evidence/r3-final-after/gui-all.txt`
- `evidence/r3-final-after/performance.txt`
