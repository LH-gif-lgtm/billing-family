# R3_SCHEMA_AUDIT

- 实际 V12：82 张表，84 个用户索引，8 个触发器，2 个视图
- 建库方式：隔离 SQLite 依次执行 V1–V12（`etl_r3.py` 的 `prepare()`）
- 未修改任何迁移脚本或 Schema

## 迁移脚本哈希（实际计算 vs Migrator 固定值）

| 版本 | 文件 | 实际 SHA-256 | 与 Migrator 一致 |
|---|---|---|---|
| V1 | V1__init.sql | `531e490a…66c9e` | YES |
| V2 | V2__family_security.sql | `b071dfe6…d227` | YES |
| V3 | V3__trade_foundation.sql | `6d566ba3…f04ba` | YES |
| V4 | V4__trade_documents.sql | `6774f79d…e4c0d` | YES |
| V5 | V5__p2r_payables_refunds.sql | `2c19aacb…6960e` | YES |
| V6 | V6__orders_stocktake_events.sql | `45bb40a2…05f0` | YES |
| V7 | V7__f2_offsets_transfers_reversals.sql | `ba986905…0e91` | YES |
| V8 | V8__p3_operation_events.sql | `bd11ca06…3bf0` | YES |
| V9 | V9__p3_cost_engine.sql | `3899e75e…0096` | YES |
| V10 | V10__p3_vouchers_ledger.sql | `ea57b9ac…3879` | YES |
| V11 | V11__p3_voucher_lifecycle.sql | `691a44e0…ff21` | YES |
| V12 | V12__p3_cost_correction_basis.sql | `d8a9f625…8f14` | YES |

## 关键表结构（实际）

### 单据

`biz_document`：

```text
document_no UNIQUE, document_type, document_subtype, status
(DRAFT/SUBMITTED/APPROVED/POSTED/VOIDED)
document_date, posting_date, party_id, warehouse_id, currency,
total_amount_minor >= 0, total_quantity_scaled >= 0,
operator_id NOT NULL, business_event_id, posted_at, posted_by, version
```

`biz_document_line`：

```text
document_id, line_no > 0, sku_id, unit_id,
conversion_numerator/denominator > 0,
quantity_scaled > 0, unit_price_scaled >= 0, amount_minor >= 0,
tax_rate_bp 0..10000, UNIQUE(document_id,line_no)
```

> 重要：`total_amount_minor` 和 `amount_minor` 都要求非负。旧库退货用负数量/负金额表示，R3 ETL 用 `SALE_RETURN/PURCHASE_RETURN` + 绝对值 + 方向翻转，而不是把负数硬塞进 V12。

### 往来（V7 生效结构）

`biz_receivable` / `biz_payable` 在 V7 后新增：

```text
gross_amount_minor, original_amount_minor,
received_minor/paid_minor, returned_minor, offset_minor,
balance_minor, status
```

R3 ETL 已按实际列插入，未使用 V4 初始结构。

### 资金

`biz_fund_account.account_type` 只允许 `CASH/BANK/WECHAT/ALIPAY/OTHER`；旧库无类型字段，R3 按名称“现/公”推断并记录 `type inferred from name`。

`biz_payment` 与 `biz_disbursement` 都要求 `operator_id`、`business_event_id`；R3 使用唯一系统迁移账号，不伪造历史操作员。

## 结论

```text
V12 结构：PASS（82 表，与迁移脚本一致）
迁移脚本完整性：PASS（12/12 SHA 匹配）
V12 修改：NONE
V13：NOT INTRODUCED
Schema 对旧退货/负数的兼容：需 ETL 变换，不能原样写入
```
