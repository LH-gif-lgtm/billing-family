# R3_ETL_DESIGN

## 1. 目标与边界

- 目标：把 23/25 的已审业务事实迁移到**独立 staging**，证明可重复、可对账、可回滚。
- 不做：生产库写入、正式凭证导入、旧库修改、V12 Schema 修改、附件复制。
- 路径：`target/r3-staging/staging.db`；审计 sidecar：`staging_audit.db`。
- 代码：`R3_EVIDENCE/etl_r3.py`（Python 参考实现，不是产品 Java 模块）。

## 2. 模块

| 模块 | 实现 | 职责 |
|---|---|---|
| Source Reader | `Source` | 临时复制 23/25，ADO `Mode=Read`，内存取密码 |
| Snapshot Validator | `Source.__init__` | 原件/副本 SHA-256 必须一致 |
| Schema Mapper | `DEFS` | 固定白名单表/列，不接受动态标识符 |
| Data Transformer | `minor/scaled/day/iso` | 金额 2 位、数量 4 位、单价 6 位、日期文本 |
| Identity Resolver | `party/good/warehouse/account` | 按账套隔离；目标编码加 `23-`/`25-` 前缀，不跨库复用 |
| Duplicate Detector | `Audit.seen/changed` | 来源主键 + 内容哈希；变更拒绝覆盖；不按编码跨库去重 |
| Migration Planner | `one_db` | 主数据→单据→行→库存→收付款 |
| Staging Writer | `Staging.insert` | 固定 SQL；单事务 |
| Reconciliation Engine | `reconcile_r3.py` | 行数/金额/数量/关联对账 |
| Rollback Manager | `run()` | 任一失败回滚 staging + audit 事务 |
| Audit Reporter | `report()` + sidecar | 批次、来源、目标、状态、异常 |

## 3. 数据流

```text
23.mdb/25.mdb
  -> temp copy (hash verified)
  -> ADO read-only
  -> normalize Decimal/date
  -> master dedupe (code)
  -> documents + lines
  -> stock ledger + cost entry
  -> receivable/payable
  -> payment/disbursement + fund ledger
  -> stock balance
  -> staging V12 (single transaction)
  -> sidecar source_record (same transaction)
```

## 4. 关键映射

| 来源 | 目标 | 规则 |
|---|---|---|
| `B_goods` | `biz_goods` + `biz_sku` | 1:1；目标编码 `23-0001` / `25-0001`，避免同码不同物 |
| `B_Client` | `biz_party` + role | `isclientorsup=1` 客户，0 供应商；目标编码加账套前缀 |
| `p_purchase`/`p_purchasepart` | `biz_document`/line | 只迁 state=1；单头金额不用；行金额为准 |
| `s_sale`/`s_salepart` | 同上 | 只迁 state=1；`reamount` 不作为销售额；退货 subtype |
| `bill_goods` | `biz_stock_ledger` + `biz_cost_entry` | qty/amount 取绝对值；负数量翻转方向 |
| `a_charge` | `biz_payment` + `biz_fund_ledger` | 客户收款，不强制发票核销 |
| `a_pay` | `biz_disbursement` + fund ledger | 供应商付款；25 为 0 |
| `B_FNAccounts` | `biz_fund_account` | 目标编码 `db-code`；类型按名称推断，标注 |

## 5. 金额/数量规则

```text
金额：Decimal -> 2 位 HALF_UP -> integer minor
数量：Decimal -> 4 位 HALF_UP -> scaled integer
单价：Decimal -> 6 位 HALF_UP -> scaled integer
日期：yyyy-MM-dd / yyyy-MM-dd HH:mm:ss
```

禁止 float；所有合计用 Decimal 或整数 minor/scaled。

## 6. 事务与幂等

- 目标库和 sidecar 各一个 `BEGIN IMMEDIATE`，全部成功后一起 commit。
- 失败：两边 rollback；sidecar `run` 记录 FAILED。
- 幂等键：`(source_database_id, source_table, source_pk)`；唯一约束。
- 同数据重跑：`SKIPPED_IDEMPOTENT`，0 新增。
- 同主键内容变化：`SOURCE_HASH_CHANGED`，拒绝覆盖并进异常。
- 并发：SQLite 写锁；第二个进程在 `INSERT run` 阶段 `database is locked`，未产生重复。

## 7. 未实现/边界

| 项 | 状态 |
|---|---|
| 附件复制/引用 | 未实现（仅登记） |
| 发票级核销 | 未实现（旧库无分配表） |
| 成本层/FIFO | 未实现（无旧层） |
| 正式凭证 | 未实现（旧库无凭证） |
| 旧操作员身份 | 未实现（统一系统迁移账号） |
| 生产切换编排 | 未实现（仅 staging） |

## 8. 结论

```text
隔离 staging ETL：IMPLEMENTED
生产迁移：NOT AUTHORIZED
V12 修改：NONE
```
