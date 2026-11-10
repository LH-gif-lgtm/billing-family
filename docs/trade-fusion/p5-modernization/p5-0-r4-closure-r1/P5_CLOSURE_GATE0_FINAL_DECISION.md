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


## 2026-11-10 R2 最终复核

实际基线已不再是 `0d7ddf7`：读取整改、测试、原生修复和 11 份文档已经提交，最终代码 HEAD 为 `c551314`。R2 重新执行结果：

```text
全量 Maven：1288 / 1268 pass / 0 fail / 0 error / 20 skip / BUILD SUCCESS
真实 JavaFX：18 / 17 pass / 0 fail / 0 error / 1 skip
Windows 原生保存框：1 / 1 pass
新仓默认拒绝负向测试：PASS
Mimosa deep：0 findings，但 coverage=partial、runStatus=inconclusive、callEdges=0
符号链接：2/2 SKIPPED / NOT_VERIFIED
```

因此：

```text
P5-0-R4-CLOSURE-R1/R2 业务与桌面验收：PARTIAL（大部分已通过）
P5 GATE 0：BLOCKED
```

阻断原因不是本轮 GUI/原生保存回归，而是：

1. Mimosa 跨文件调用路径覆盖仍为 partial/inconclusive；
2. 2 个真实 Windows 符号链接用例无创建特权；
3. 旧财务报表完整桌面链没有对应页面，不能为验收临时造 UI；
4. 原生保存框异常矩阵（空文件名、无效/不可写路径、覆盖、IO 失败清理）未完整覆盖；
5. Git Hook `scanner_enobufs` 仍 NOT_VERIFIED。

按任务书规则，以上任一项未满足都不得宣布 Gate 0 PASS。未进入 P5 正式功能开发。
