# P5-0-R3 回归证据

2026-11-09，Windows 本地 Maven，隔离 SQLite 测试库。代码提交 `3bc8d106a4c36cf6be73815e584136bdd45e05a7`，测试提交 `ad4e9c8fd34a80c7f790332f9a963d6199100644`。两次最终运行覆盖撤销最后一个授权仓后明确拒绝查询的版本。

| 验证 | 实际结果 | 退出码 |
|---|---|---:|
| `mvn -B clean verify` | 1269 项，1252 通过、0 失败、0 错误、17 跳过，`BUILD SUCCESS`，5 分 33 秒 | 0 |
| `mvn -B '-Dtest=TradeFinancialReportAuthorizationTest,TradeLedgerCloseTest#financialReportsUsePostedVouchers' test` | 9 项，0 失败、0 错误、0 跳过，`BUILD SUCCESS`，9.161 秒 | 0 |

全量构建完成后、专项复跑前，从 166 份 Surefire XML 独立汇总，计数与 Maven 汇总一致。17 个跳过来自 `TradeGuiE2ETest`（15）和 `BackupPathMigrationReconciliationTest`（2）。未修改其启用条件。专项 9 项包含 8 个授权测试和 1 个已过账凭证回归，不额外加到全量数。采购、销售、付款、退货、退款、库存作业的既有用例随完整构建运行。

| 本地原始输出（Git 忽略） | SHA-256 |
|---|---|
| `target-p5-r3-verify-final-scope.log` | `E0D7D53661D422F83704BF90BDA7D556DCF8BE5240DA8B07A9808D39A81FA75D` |
| `target-p5-r3-targeted-final-scope.log` | `E63E6133964A13BE0416F5CEC01A6F0E6BFB459CFD2246461C767F1E50371B57` |

未新增本轮商贸桌面操作证据。独立 Mimosa 扫描状态见 [安全复核](P5_R3_SECURITY_REVIEW.md)。
