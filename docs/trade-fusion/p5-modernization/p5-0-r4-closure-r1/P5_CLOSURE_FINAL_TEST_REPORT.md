# 测试与复现

2026-11-10，所有业务数据由隔离测试夹具生成。

| 执行 | 实际结果 | 证据 |
|---|---|---|
| 初始权限负例 | 2 个预期拒绝断言失败：订单跨仓、操作员冒用 | `target-p5-closure-repro.log` |
| 初始库存负例 | 1 个预期拒绝断言失败：可按跨仓调拨 ID 读流水 | `target-p5-closure-move-repro.log` |
| 第一次权限全量 | 1282 项，49 个错误；无登录夹具不再能读取面向登录用户的 Service | `target-p5-closure-verify-first.log`；保留原业务断言并适配测试取证 |
| 中间商贸专项及备份链接 | 265 项，263 通过，0 失败、0 错误、2 跳过 | `target-p5-closure-targeted3.log` |
| 最终代码和测试 `mvn -B clean verify` | **1287 项，1267 通过，0 失败、0 错误、20 跳过，BUILD SUCCESS**，07:01；166 份 XML 汇总同值 | `target-p5-closure-verify-checkpoint.log`、`target/surefire-reports` |
| 真实会计页专项 | 1/1，通过 | `target-p5-closure-voucher-gui.log`、[截图及步骤](P5_CLOSURE_LEGACY_REPORT_GUI_REPORT.md) |
| 真实 Stage 整组 | 18 项，17 通过，0 失败、0 错误、1 跳过，BUILD SUCCESS，用例耗时 624.2 秒 | `target-p5-closure-all-gui-final.log`；16 组历史场景加会计页；原生专用环境未开启 |
| Windows 原生保存框 | 1/1，通过，0 跳过，44.26 秒 | `target-p5-closure-native-final-r2.log`、[原生验收报告](P5_CLOSURE_NATIVE_EXPORT_REPORT.md) |

R4 的基线是 1280 项；本轮新增 5 项 Service 授权回归及 2 项独立启动的 GUI 用例。没有删除既有用例。完整运行的 20 项跳过是 `TradeGuiE2ETest` 的 18 个显式启用项（16 组历史 Stage、1 组会计、1 组 Windows 原生保存）和备份真实符号链接 2 项。其他测试未跳过。真实 GUI 及原生独立结果不加到 Maven 总数。

历史 16 组真实 GUI 的首轮新代码执行发现 2 个失败、2 个错误：采购、销售、采购退货及合并退款的夹具在账号绑定后新增仓库，没有显式授予该测试身份新仓的读取权。已修正夹具授予测试仓权限，未放宽产品规则；独立复跑结果与全量回归分开。


## 2026-11-10 R2 复核

- 代码 HEAD：`c551314`（在 `d8f9995` 基础上新增“新仓未显式授权不可见”负向测试）。
- 全量：`mvn -B clean verify`，1288 项，1268 通过，0 失败，0 错误，20 跳过，BUILD SUCCESS；日志 `evidence/r2-verification/full-regression.txt`。
- 真实 JavaFX 整组：18 项，17 通过，0 失败，0 错误，1 跳过，479.5 秒；日志 `evidence/r2-verification/gui-all.txt`。
- Windows 原生保存框单独：1 项，0 失败，0 错误，0 跳过，55.62 秒；日志 `evidence/r2-verification/native-export.txt`。
- 新增负向测试验证：新建仓库不会自动进入旧操作员 DETAIL 范围；显式通过管理员授权服务授予后才可见。
- 20 个跳过仍为 18 个 GUI 显式门控（含原生专用环境）与 2 个真实符号链接。
- 不将 GUI/原生单独结果重复计入 Maven 总数。
