# R4 测试证据

分支 `feature/trade-fusion-p4-r1-closure`，最终被验证的代码 `790e16ac92cce8bd3ed1808a266e572675d154cd`，测试与最终截图 `6acf78f533ac428e00f322c5a954d8af10f3da4e`。

| 运行 | 测试总数 | 通过 | 失败 | 错误 | 跳过 | 结果 |
|---|---:|---:|---:|---:|---:|---|
| R3 历史 | 1269 | 1252 | 0 | 0 | 17 | BUILD SUCCESS |
| R4 修复前复现，`-Dtest=InventoryLedgerTest` | 10 | 6 | 4 | 0 | 0 | 四条新断言实际失败，验证漏洞存在 |
| R4 最终授权与架构专项 | 44 | 44 | 0 | 0 | 0 | BUILD SUCCESS |
| R4 `mvn -B clean verify` | 1280 | 1262 | 0 | 0 | 18 | BUILD SUCCESS，6 分 47 秒 |
| R4 另启真实 `TradeGuiE2ETest` | 16 | 16 | 0 | 0 | 0 | BUILD SUCCESS，8 分 17 秒 |

专项命令：`mvn -B '-Dtest=ArchitectureTest,InventoryLedgerTest,TradeFinancialReportAuthorizationTest,QualityWorkflowTest,ReturnRefundReconciliationTest' test`。完整回归与 166 份 Surefire XML 汇总一致。GUI 在只复制源码与 POM 的临时目录运行，设置 `BILLING_P4_R2_GUI_DIR` 指向该目录的新截图文件夹，再运行 `mvn -B '-Dtest=TradeGuiE2ETest' test`。两次计数独立。

18 个跳过含 GUI 默认门控 16 个（历史 15 个加本轮权限用例），独立 GUI 已全部实跑。剩余两个是 `t12InternalSymbolicLinkWithMatchingShaIsRejected` 与 `t12ExternalSymbolicLinkWithMatchingShaIsRejected`，本机创建 Windows 符号链接返回“客户端没有所需的特权”。此限制与 R3 一致，仍待在具备该权限的测试机复测。

中间全量曾有两项架构检查失败，现有规则把 UI 局部变量名 `update` 当作 SQL 标记。重命名后在保留原规则的情况下复验通过。

| 本地原始日志（Git 忽略） | SHA-256 |
|---|---|
| `target-p5-r4-reproduction.log` | `A473E259E994AA0BBDF1C14A27F226DFC43C4CFE954BDE8060533E79F96EE4A6` |
| `target-p5-r4-focused-final.log` | `F399D59368365814A045B7FFB628D2C30E3E45891D6D362408FF9978DA57E637` |
| `target-p5-r4-verify-final.log` | `C3EE7A2F66001D12C4161A329B490EA51F0BA99DC58FB5243140715F3FE9D52C` |
| `target-p5-r4-gui-all-final.log` | `3DE0A21303F237E6C54F1F4249022A052349EE1B48060F9543DD1684023DB7CE` |
