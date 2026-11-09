# 商贸工作台全局统计授权

| 入口 | 原路径与风险 | R4 路径及权限 |
|---|---|---|
| 首页库存数量 | Controller → `TradeStockRepository.balances()` → 全仓合计 | `TradeWorkbenchReadService.summary` → `TradeInventoryLedgerService.totalQuantity` → OVERVIEW 动作与授权仓 `EXISTS` → SQL SUM，排除系统在途仓 |
| 最近业务及采购/销售计数 | `TradeOrderRepository.listRecent` 混取全部订单 | 当前会话与操作员绑定。仅查询有 PURCHASE 或 SALES BROWSE 的类型，再取最近 200 张授权订单 |
| 首页应收、应付 | 直接读全账套未核销余额 | 仅在 RECEIVABLE_PAYABLE/BROWSE 下查询。无权限标为无查看权限 |
| 基础资料计数 | 无绑定也读商品、往来单位 | 有效绑定和 MASTER_DATA/BROWSE；其他已授权模块仍可使用业务所需的参考名称 |
| 资金账户、资金流水、往来和对账 | Tab 构建时直读资金和往来 Repository | FUND、RECEIVABLE_PAYABLE、PURCHASE、SALES 按子页所用数据分别把关；对账需要资金和往来两个模块 |
| 会计凭证 | `findByStatus` 直接读已过账凭证 | 进入构建分支前检查 REPORT_FINANCE/BROWSE |
| 退货、退款、质量 | 退货、退款和质量子页一起加载 | 按 PURCHASE、SALES、RECEIVABLE_PAYABLE、INVENTORY 切开。质量读再绑定会话和 DETAIL 仓范围 |

采购/销售订单金额属于业务交易金额。库存数量、库存成本、导出分别由 OVERVIEW、COST、EXPORT 保护。当前工作台首页没有新增毛利、成本趋势、经营趋势或库存占用报表。

工作台仍有受 UI 门禁保护的旧订单、资金、凭证及参考资料 Repository 调用。R4 没有将这些存量业务全部改造成统一会话感知服务。详见遗留事项。
