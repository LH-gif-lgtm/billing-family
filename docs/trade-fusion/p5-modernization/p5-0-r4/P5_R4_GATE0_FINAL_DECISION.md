# P5-0-R4 Gate 0 最终判定

2026-11-09。**R4 PARTIAL，P5 Gate 0 BLOCKED。**

| 项目 | 状态 | 证据边界 |
|---|---|---|
| 成本决策 | PASS | 采用移动加权平均、保留 FIFO，无历史重算或 Schema 变化 |
| 旧财务报表 | PASS（已修入口） | 保留 R3 当前会话检查，授权专项通过 |
| 首页全局统计 | PASS（本轮入口） | 采购、销售、往来分别授权，库存 SUM 限 OVERVIEW 仓 |
| 库存数量、成本、成本层 | PASS（本轮入口） | SQL 仓边界、显式 COST、移除应用装配暴露的原始读取入口 |
| 导出和分页 | PASS（服务层） | DETAIL/EXPORT 仓交集、COST 列及筛选权限、越仓拒绝保留原文件 |
| 撤销与缓存 | PASS（下一次操作） | 在原会话刷新或查询即重新检查；同进程通知清除页面和详情 |
| 其他工作台敏感读取 | PARTIAL | 部分旧业务仍是 UI 模块门禁加原始读取，统一服务链需继续收口 |
| 真实 JavaFX | PARTIAL | 16/16 已执行，四类身份与撤权截图齐全；Windows 文件选择器和旧财务报表完整操作未完成 |
| 自动化回归 | PASS | 1280 项，0 失败、0 错误、18 条件跳过；其中 GUI 16 项单独补跑通过 |
| Mimosa 深扫 | INCONCLUSIVE | 真实已封印、0 findings，覆盖 partial，调用路径覆盖不足 |
| 保护资产 | PASS（清单范围） | 正式文件 6/6，旧原件 112/112，根日志 31/31 个 |

P5 正式功能开发仍未准入。关闭 Gate 0 前需要把遗留的旧业务读取纳入会话授权、补齐实际桌面缺口，并取得覆盖足够的独立安全证据。

[测试报告](P5_R4_TEST_REPORT.md) · [GUI 报告](P5_R4_GUI_ACCEPTANCE_REPORT.md) · [独立扫描](P5_R4_INDEPENDENT_SCAN_REPORT.md) · [遗留事项](P5_R4_OPEN_ISSUES.md) · [Git 提交链](P5_R4_COMMIT_CHAIN.md)
