# P5-0 R5：实际回归

目标源/测试提交：`f5ad8a43c6f55407afabc64dbddd87e642d0351e`。所有新验证使用隔离副本；完整构建包含两个正式入口脚本的**源码副本**供夹具验证，不启动发行 EXE，不拷贝数据、配置或发布目录。

## 完整 Maven 回归

`mvn -B clean verify`，2026-11-10 18:31:15（UTC+08:00）结束，**1297 总计 / 1276 通过 / 0 失败 / 0 错误 / 21 跳过，BUILD SUCCESS，06:52，退出 0**。167 份 Surefire XML 独立汇总一致，正常生成隔离 `target/billing.jar`。

跳过项：`BackupPathMigrationReconciliationTest` 2（本机不能创建所需符号链接，NOT_VERIFIED）；`TradeGuiE2ETest` 19（默认没有启用真实 GUI；本轮其中 8 组下列单独运行，其余 11 组不记为本轮复测）。历史 1288 到本次 1297 的差额：上轮四项文件服务验证，本轮四项权限矩阵和一个 GUI 方法。未通过删除、降级断言或新增回避条件取得通过。早期试跑的镜像遗漏两个根启动脚本导致该夹具失败；最终镜像补齐构建输入并完整重跑，未改动启动器或其测试。

## 真实 GUI 单独执行

```text
mvn -o -B -Dtest=TradeGuiE2ETest#inventorySourceLinkAuthorizationThroughRealWindows+twoIdentityPurchaseClosureThroughRealWindows+twoIdentitySalesClosureThroughRealWindows+supplierPaymentClosureThroughRealWindows+returnRefundClosureThroughRealWindows+inventoryLedgerThroughRealWindows+transferPartialThroughRealWindows+qualityPartialScrapThroughRealWindows test
8 / 0 / 0 / 0; BUILD SUCCESS; 04:57
```

已设隔离截图输出目录。方法分别完成采购、销售、付款、退货退款、库存台账、部分调拨、部分质量报损以及新关联权限场景；见 [GUI 证据](P5_R5_GUI_E2E_REPORT.md)。

## 库存性能单独执行

`mvn -o -B "-Dtest=InventoryPerformanceTest" "-Dperf.groups=perf" "-Dperf.excluded.groups=" test`：1 / 0 / 0 / 0，BUILD SUCCESS。保持原性能断言；该组原本不在默认回归内。

| 合成 SKU | 总览首页（服务） | 组合查询 | SKU 卡片 | 流水页 | JavaFX 首开/滚动 |
| ---: | ---: | ---: | ---: | ---: | ---: |
| 1,000 | 48 ms | 12 ms | 9 ms | 13 ms | 512 ms |
| 5,000 | 217 ms | 58 ms | 9 ms | 12 ms | 128 ms |
| 10,000 | 415 ms | 102 ms | 8 ms | 10 ms | 145 ms |

该夹具验证现有基线，不能代替未来大量调拨链专项。专项权限 80/0/0/0 另见 [专项报告](P5_R5_SECURITY_TEST_REPORT.md)；不会加到 Maven 完整测试总数。
