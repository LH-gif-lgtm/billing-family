# P5-0-R3 授权负向测试

隔离 SQLite、真实 `AppServices` 登录/会话、真实 TradeOperator 绑定与仓授权；测试凭据由随机值生成并立即从字符数组清除。未连接正式账本，未用权限 Mock。

`TradeFinancialReportAuthorizationTest` 共 8 项；`TradeLedgerCloseTest.financialReportsUsePostedVouchers` 1 项正向回归。专项命令和最终计数见 `P5_R3_REGRESSION_REPORT.md`。

| 场景 | 断言与实际证据 |
|---|---|
| 未登录 / 无家庭服务装配 | 五种财务报表与两种成本分录查询均抛 `TradeAccessDeniedException` |
| 伪造/冒用 operatorId | 当前会话 B 提交 D ID、当前会话 C 提交 B ID 均拒绝；成本池 2 行不变 |
| A–G 权限矩阵 | A OVERVIEW、B DETAIL、E EXPORT 无 COST、G 无动作均拒估值；C/F 仅仓1、D 仓1+2；D 汇总 400 元，C/F 仅 100 元 |
| COST 与 EXPORT 分离 | E 可通过已有 EXPORT 动作检查但不能读成本；F 可读成本但 EXPORT 动作被拒 |
| 报表 BROWSE 独立 | 撤销旧报表 BROWSE 后五类读与成本分录入口均拒绝 |
| COST 授权/撤销 | C 先读、撤销功能后拒、恢复后再读、撤销最后一个成本仓后立即拒绝；数据库原成本池两行不变 |
| 会话无效 | 退出、认证会话吊销、固定时钟超过 12 小时、停用成员均拒；停用身份也不能再切换进当前会话 |
| 身份切换/并发 | C 的多次并发读取只返仓1；切到 D 后 C 的操作员被拒、D 返回两仓 |
| 正向凭证/分录 | 已过账凭证的试算、损益、资产与现金数值保持一致。仅获第一仓授权的身份在最近分录和第二仓单据查询中看不到其成本。撤销第一仓后，两种成本分录查询均被拒绝 |

**边界**：现有旧报表服务没有成本导出、分页 COUNT、仓维度趋势等 API，所以不能宣称这些不存在的接口已逐项通过。SQL 先过滤的证据是 `TradeCostRepository.costPoolsForOperator/recentCostEntriesForOperator/costEntriesForOperatorDocument` 的参数化 `EXISTS` 子查询和 C/D/F 的真实结果。并发测试验证隔离结果，不等同于可控后台晚回调/撤销竞态的全部 GUI E2E。业务成本池无未授权写入；权限管理和拒绝审计自身可能写入权限/审计表，不把全库零写入作为断言。
