# P4_R5_TEST_REPORT

## 1. 全量回归

```text
mvn -B clean verify
Tests run: 1182, Failures: 0, Errors: 0, Skipped: 10
BUILD SUCCESS
Total time: 5:20
```

10 个跳过：8 个 GUI E2E + 2 个既有备份迁移测试。

## 2. 新增测试

- `InventoryOperationsTest`：3 个
  - 调拨部分调出/调入、在途、成本、冲正
  - 领料部分发料/退料、超发/超退拒绝
  - 报损、盘点盘盈、快照过期拒绝
- `ClosureV14MigrationTest` 更新为 V15/91 表。
- Schema/Integrity/AppVersion/MasterData 测试更新。

## 3. GUI 单独执行

```text
调拨 GUI：1/1 PASS，18.56 s
旧采购/销售/付款：3/3 PASS，153.0 s
R4/R1 + 调拨：5/5 PASS，175.3 s
合计 8/8 GUI 方法通过
```

## 4. 失败与修复

1. 成本调整事件把仓库 ID 当资金账户 ID，触发 FK 失败；已改为 null。
2. V15 系统在途仓改变默认仓库顺序，导致采购/销售 GUI 写入错误仓库；仓库列表已把 SYS-TRANSIT 排到最后。

## 5. 未完成

- 盘点/报损/领料 GUI E2E。
- 库存性能。
- 全库库存独立复算脚本。
- 细粒度权限矩阵。
