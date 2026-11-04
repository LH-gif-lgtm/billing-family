# P2 CORE TEST REPORT — V4 单据 / V5 进销存 / V6 往来资金

- 日期：2026-11-04
- 起点：`fee6505`（schema v3 / 34 表 / 1046 tests）
- 结果：**P2 核心纵向切片通过本地测试；P2 全量阶段尚未完成**
- 分支：`feature/trade-fusion`

## 1. 最终全量回归

```text
mvn -B clean verify
Tests run: 1057, Failures: 0, Errors: 0, Skipped: 2
BUILD SUCCESS
Total time: 03:44 min
```

- 新增测试：**11 项**（V4 schema 1 + 业务闭环 10）；
- Schema：**v4**，总表 **50**（V3 34 + V4 16）；
- `target/billing.jar` SHA-256：`d40723583c45c566b2f9c59753600236b6610f90a86ffe0c11ccca6950d7cbe3`。

## 2. V4 交付

| 能力 | 实现 | 测试 |
| --- | --- | --- |
| 16 张 V4 表 | 操作员/权限/期间/编号/单据/行/状态历史/关联/库存/结存/待成本/待制证/应收/收款/核销/资金 | `TradeSchemaV3Test` 7 |
| 单据状态机 | DRAFT→SUBMITTED→APPROVED→POSTED→VOIDED | `TradeBusinessFlowTest` |
| 编号 | 按类型+年月序列，`PK-202611-00001` | 同上 |
| 权限 | Service 层 `TradeAuthorizationService.require` | 权限正反例 |
| 过账 | 事务、期间、库存、应收、事件、审计、幂等 | 采购/销售/退货 |
| 待成本/待制证 | `biz_cost_pending` / `biz_journal_pending` | 状态可查询，未冒充完成 |
| 撤销 | 采购撤销回退库存；已收款销售撤销拒绝 | 撤销测试 |

## 3. V5 交付

- 采购收货：库存 IN、结存增加、流水、待成本、待制证；
- 销售出库：库存 OUT、结存减少、应收形成；
- 负库存：Service 预检 + SQLite CHECK/UPDATE 双重拦截；
- 重复过账：相同幂等键不重复入库/出库；
- 草稿：不产生库存/应收；
- 采购退货/销售退货：必须来源单/来源行，`RETURN_OF` link，累计退货数量上限；
- 销售退货（未收款）：库存回增、应收减少；已收款退货登记为未实现退款流程；
- 撤销：采购库存回退、销售库存回增/应收撤销（有收款则拒绝）。

## 4. V6 交付

- 销售过账唯一应收（`document_id UNIQUE`）；
- 收款单独立编号/状态/资金流水；
- 部分核销；
- 一笔收款核销多张应收；
- 多笔收款核销一张应收（通过不同 payment 的分配行）；
- 未分配收款保留；
- 核销上限：<= 收款未分配额、<= 应收余额；
- 重复核销由 `UNIQUE(payment_id, receivable_id)` 拦截；
- 收款/核销/AR/资金流水同事务；
- 重启后库存/应收/收款分配保持一致。

## 5. 测试覆盖

| 测试 | 数量 | 结果 |
| --- | ---: | --- |
| `TradeBusinessFlowTest` | 10 | 10/10 PASS |
| `TradeSchemaV3Test`（含 V3→V4、V2→V4） | 7 | 7/7 PASS |
| `TradeMasterDataRepositoryTest` | 7 | 7/7 PASS |
| `TradeMasterDataServiceTest` | 2 | 2/2 PASS |
| `IdempotencyServiceTest` | 7 | 7/7 PASS |
| `TradeAuditServiceTest` | 4 | 4/4 PASS |
| `DbSnapshotConcurrencyTest` | 1 | 1/1 PASS |
| `TradeBusyLockTest` | 1 | 1/1 PASS |
| 既有 Billing 回归 | 1046 | 0 failures/errors |

> 最终 1057 = P1-V3 的 1046 + 本次新增/扩展 11 项。

## 6. 失败与修复（如实）

| 尝试 | 结果 | 说明 |
| --- | --- | --- |
| 定向 | 6/10 FAIL | 库存 `UPSERT` 对负 delta 先触发 CHECK；改为负数走受控 UPDATE |
| 定向 | 10/10 PASS | 修正缩放数量/金额断言与撤销测试数据 |
| full1 | 1057/0/1/2 FAIL | `ArchitectureTest` 发现编号服务含 SQL |
| 修复 | — | 编号 SQL 移到 `TradeDocumentSequenceRepository` |
| full2 | **1057/0/0/2 PASS** | 3 分 44 秒；最终门禁 |

未通过修改断言/跳过测试制造 PASS。

## 7. 2 项 skipped

- `BackupPathMigrationReconciliationTest.t12ExternalSymbolicLinkWithMatchingShaIsRejected`
- `BackupPathMigrationReconciliationTest.t12InternalSymbolicLinkWithMatchingShaIsRejected`

原因：当前 Windows 权限/文件系统无法创建符号链接。应在支持符号链接的 CI/管理员环境补测，不能视为通过。

## 8. 明确未完成

- 采购订单与采购入库未拆分为独立单据/状态；
- 销售订单与销售出库未拆分为独立单据/状态；
- 17 类单据中只有采购/销售及其退货子类型可过账，其余类型仅能建草稿；
- 应付/付款/采购核销未实现；
- 销售退货已收款退款、收款撤销/退款未实现；
- 移动加权平均/FIFO 成本、销售毛利、正式会计凭证未实现；
- 调拨/盘点/报损/领料/调价等库存业务未实现；
- 商贸 UI、报表、导入迁移、安装交付未实现；
- 473 条旧资产：6 条采购/销售收货退货 `IN_PROGRESS`，467 条 `NOT_STARTED`，0 条 `ACCEPTED`。

## 9. 数据不变量已验证

- 草稿不改变库存/应收；
- 销售出库不允许负库存；
- 相同幂等键不重复过账；
- 采购/销售退货不超过来源行数量；
- 核销不超过收款未分配额和应收余额；
- 重复核销被唯一约束拒绝；
- 库存结存与流水净额一致（测试样本）；
- 重启后库存/应收/核销状态一致；
- 已收款销售撤销被拒绝；
- 业务事件/审计与过账同事务。
