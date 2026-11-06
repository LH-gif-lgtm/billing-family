# R3_ETL_IMPLEMENTATION_REPORT

- 工具：`R3_EVIDENCE/etl_r3.py`
- 目标：`target/r3-staging/staging.db`（V12，82 表）
- 批次：`R3-20261106-193646`
- 原则：**23 与 25 作为两个独立账套写入；不按编码跨库合并**
- 结论：**隔离 staging 迁移通过；生产迁移仍 BLOCKED**

## 1. 首跑结果

```text
status          COMPLETED
inserted_rows   24,361
scope           23, 25
```

| 目标表 | 行数 |
|---|---:|
| biz_operator | 1 |
| biz_warehouse | 2 |
| biz_unit | 8 |
| biz_goods | 92 |
| biz_sku | 92 |
| biz_sku_unit | 92 |
| biz_party | 194 |
| biz_party_role | 194 |
| biz_fund_account | 9 |
| biz_business_event | 6,736 |
| biz_document | 2,446 |
| biz_document_line | 3,404 |
| biz_payable | 1,085 |
| biz_receivable | 1,352 |
| biz_stock_ledger | 3,404 |
| biz_cost_entry | 3,404 |
| biz_payment | 880 |
| biz_fund_ledger | 880 |
| biz_disbursement | 6 |
| biz_disbursement_fund_ledger | 6 |
| biz_stock_balance | 74 |

状态：

```text
MIGRATED  10,437
EXCLUDED       7
```

7 个排除 = 3 张未审单据（1 采购、2 销售）+ 4 行明细；全部登记，无静默丢弃。

## 2. 为什么不做跨库去重

23 与 25 的编码相同不代表同一实体：

```text
客户/供应商：23 88 个，25 106 个；88 个编码在 25 中都存在，
但只有 13 个同名同角色；75 个编码对应不同名称/角色。
例：23 的 00061=红湾(供应商)，25 的 00061=飞子同学(客户)。
商品：23 48 个，25 44 个；仅 9 个名称完全一致。
```

因此 ETL 给目标编码加 `23-`/`25-` 前缀，保留两套主数据。合并需先做**名称/身份解析**并由用户确认，不能按编码自动合并。

## 3. 目标金额/数量（两账套合计，不是合并余额）

| 指标 | 目标值 | 说明 |
|---|---:|---|
| 采购行金额 | 629,407.70 | 23 298,929.00 + 25 330,478.70 |
| 销售行金额 | 963,842.90 | 含退货 225 的绝对值 |
| 入库金额 | 629,572.70 | 采购 + 退货入库 165 |
| 出库成本 | 627,830.96 | 含退货成本 165 |
| 库存净额 | 1,741.74 | 23 559.66 + 25 1,182.08 |
| 库存数量 | 162.0000 | 23 44 + 25 118 |
| 收款 | 935,707.90 | 23 465,215.40 + 25 470,492.50 |
| 付款 | 2,164.50 | 23 6 笔；25 0 |
| 应付余额 | 627,243.20 | 23 296,764.50 + 25 330,478.70 |
| 应收原额 | 963,842.90 | 未做发票级核销 |

> 这些是“两账套合计”，不是同一账套的合并余额。23 与 25 能否合并尚未确认。

## 4. 幂等

第二次相同运行：

```text
inserted_rows 0
SKIPPED_IDEMPOTENT 7,110
```

目标行数不变；无重复单据/行/收付款。

## 5. 故障注入

`--failure-at 100`：

```text
status FAILED
INJECTED_FAILURE_AT_100
```

回滚后：`biz_operator=0`、`biz_document=0`、`biz_document_line=0`、`biz_party=0`、`source_record=0`。

## 6. 并发

两个进程同时写同一 staging：

```text
A COMPLETED 24,361
B sqlite3.OperationalError: database is locked
```

单写者，无重复。

## 7. 来源漂移

改一条 `a_charge` 的 sidecar hash 后复跑：

```text
inserted_rows 0
SOURCE_HASH_CHANGED 1
```

拒绝覆盖。

## 8. 未覆盖

- 附件复制/链接
- 发票级核销
- 成本层/FIFO
- 旧操作员身份
- 生产切换/回滚

## 9. 结论

```text
隔离 staging：PASS
账套隔离：PASS（23/25 编码加前缀）
幂等：PASS
事务回滚：PASS
并发锁：PASS
生产迁移：BLOCKED
```
