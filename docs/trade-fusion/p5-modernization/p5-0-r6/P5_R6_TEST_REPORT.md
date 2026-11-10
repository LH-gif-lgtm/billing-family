# R6-07：完整构建和真实窗口回归

- 隔离镜像 `mvn -B clean verify`，2026-11-10 19:59:16 +08:00，耗时 06:46，退出 0，BUILD SUCCESS。Surefire：**1297 项发现，1276 通过，0 失败，0 错误，21 跳过**。跳过恰为 19 个需显式开启的商贸 GUI 和 2 个原 Windows 符号链接测试；不把专项数字加进全量。
- 独立商贸 Stage：19 项发现，18 通过、1 原生保存场景按开关跳过，514.2 秒。该原生场景单独 1/1 通过，故共 **19 个不同窗口用例有执行结果**。全量使用同一 Java 测试更新；最后一项 PowerShell 拒绝备用目录加固只在专门原生用例运行，默认回归不执行该脚本。
- P5-1 独立模块 14/14，另独立实际启动、正常关闭，见[隔离报告](P5_R6_PROTOTYPE_ISOLATION_REPORT.md)。GUI 均使用合成账本、真实 Stage 控件自动化；没有把截图或逻辑缩放冒充人工原生 DPI 验收。

| 分组 | 实际通过的方法（独立窗口执行） |
|---|---|
| 采购/销售/付款 | twoIdentityPurchaseClosureThroughRealWindows、twoIdentitySalesClosureThroughRealWindows、supplierPaymentClosureThroughRealWindows |
| 退货与资金 | returnRefundClosureThroughRealWindows、returnRefundPaginationThroughRealWindows、mergedRefundQualityClosureThroughRealWindows、fundFlowPerformanceThroughRealWindows |
| 库存 | inventoryLedgerThroughRealWindows、inventoryVisualMatrixThroughRealWindows、materialIssueThroughRealWindows、materialReturnThroughRealWindows、stocktakeThroughRealWindows、transferPartialThroughRealWindows、qualityPartialScrapThroughRealWindows、scrapAndReversalThroughRealWindows |
| 授权与凭证 | workbenchWarehousePermissionsThroughRealWindows、inventorySourceLinkAuthorizationThroughRealWindows、legacyPostedVoucherPageThroughRealWindows |
| Windows 原生 | nativeInventorySaveThroughWindowsPicker（单独进程） |

[代表窗口截图](evidence/gui/)；[原生保存](P5_R6_NATIVE_SAVE_DIALOG_REPORT.md)。没有删除既有测试、放松断言或改用假账本替代正式逻辑。
