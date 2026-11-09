# P5-0-R4-CLOSURE-R1：Gate 0 判定

**本轮部分完成（PARTIAL）；P5 Gate 0：BLOCKED。** 订单、资金和凭证读取已整改，现有凭证页有新桌面证据；安全扫描、链接与完整旧报表门禁仍不满足。不得进入 P5 正式功能开发。

| 门禁 | 结论 |
|---|---|
| 成本算法决策 | 保持 R3：正式 MOVING_AVERAGE，保留 FIFO，不重新引入 weighted_fifo |
| 订单、资金、凭证读取 | 对已审计入口使用当前会话和模块边界；详情、来源穿透、仓与成本按适用范围校验 |
| Repository / SQL | 目标 UI 敏感读改走服务；订单和退货的仓过滤在 SQL 分页/计数前；不将此结论扩大至所有旧模块 |
| 撤权与缓存 | 已验证同会话重查及凭证窗口刷新，外部跨文件回调覆盖未获完整静态证明 |
| 原生导出和 EXPORT | 实际保存、取消、成员单仓/无成本、同会话撤权均通过；[原生异常矩阵](P5_CLOSURE_NATIVE_EXPORT_REPORT.md)未全覆盖 |
| 旧财务报表桌面 | 现有会计凭证页通过；完整报表 UI 链缺入口，未验证 |
| Mimosa 跨文件 | **PARTIAL / INCONCLUSIVE**，不准入 |
| 符号链接 | 2/2 SKIPPED / NOT_VERIFIED，不准入 |
| Maven 与真实 JavaFX | 见[测试报告](P5_CLOSURE_FINAL_TEST_REPORT.md)，两类结果不混算 |
| 保护资产 | 6/6 正式资产与 112/112 旧文件 SHA-256 相同；根日志 31/31 数量一致 |
| 文档与 Git | [证据索引/提交链](P5_CLOSURE_COMMIT_CHAIN.md)；不改变历史判定、标签和远程 |

完整未闭环项见[问题清单](P5_CLOSURE_OPEN_ISSUES.md)。
