# P5-0 R5：权限专项回归

隔离 Windows 工作目录及 SQLite，原有凭据和真实数据未导入。认证走真实家庭服务并切换真实 `AccessContext`，不替换授权实现。

`mvn -o -B "-Dtest=InventorySourceLinkAuthorizationTest,InventoryLedgerTest,InventoryOperationsTest,InventoryTransitCostTest,QualityWorkflowTest,ArchitectureTest,TradeLedgerCloseTest,TradePurchaseFulfillmentLifecycleTest" test`

**80 项，失败 0，错误 0，跳过 0，BUILD SUCCESS（01:11）。** 这是独立专项，不与完整回归相加。

| 用例 | 实际断言 |
| --- | --- |
| A-only / B-only（2 个参数用例） | 本仓各 1 条目标流水，数量分别为调出 5 / 调入 2；母/子/明细/质量/来源 ID、编号、备注、成本不由受限行返回；猜测单号 COUNT=0；超页仍只统计本仓已授权事实 |
| 双仓 | 保留母、调出及调入，能按授权母单号检索；在途 3；撤销 INVENTORY/BROWSE 后详情被拒且检索不命中 |
| 无仓与同会话撤权 | 无数量、成本、文件和原单结果；同一已登录身份在管理员撤权后立即重新查询被拒 |
| 跨入口 | SKU 卡片近期及在途，调拨列表计数、子单/进度/移动/审计、成本单据行、库存 CSV 及全局复算权限 |
| 质量及文件服务 | 质量事件存在时允许合法访问；撤仓后查/数/详情/报损剩余量拒绝；既有 CSV 文件覆盖/锁/失败回滚、授权复查和未授权不生成文件回归 |

没有把 XLSX 或原生保存交互伪装为通过：库存没有此 XLSX 入口，原生异常矩阵也不属于本轮复测。架构守卫修复了旧正则对长 Java SQL 文本块的栈溢出，既有断言与检查对象保留，显式解析文本块和普通字面量。采购三批收货的历史 6 条流水仍直接对实际隔离数据库断言。
