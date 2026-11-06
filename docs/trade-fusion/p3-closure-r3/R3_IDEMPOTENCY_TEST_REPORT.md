# R3_IDEMPOTENCY_TEST_REPORT

## 1. 首次迁移

```text
batch R3-20261106-193646
status COMPLETED
inserted_rows 24,361
```

## 2. 相同数据复跑

```text
batch R3-20261106-193831
status COMPLETED
inserted_rows 0
SKIPPED_IDEMPOTENT 7,110
```

目标行数不变；无重复 `biz_document` / `biz_document_line` / `biz_payment`。

## 3. 同主键内容变化

在 staging 副本中把一条 `a_charge` 的 sidecar `source_hash` 改为 `deadbeef`，复跑：

```text
inserted_rows 0
SOURCE_HASH_CHANGED 1
```

拒绝覆盖，并进入异常队列。

## 4. 不同批次

复跑使用新 `batch_id`，但唯一键是 `(source_database_id, source_table, source_pk)`，与批次无关；不会因批次变化重复导入。

## 5. 并发

两个进程同时写同一 staging：

```text
A COMPLETED 24,361
B database is locked
```

单写者，无重复。

## 6. 结论

```text
同数据重跑：PASS（0 新增）
不同批次重跑：PASS（0 新增）
同主键内容变化：PASS（拒绝覆盖）
并发写：PASS（第二写者被锁拒绝）
```

未测试：映射版本变化、部分批次失败后继续、多线程同进程。上述为 NOT_VERIFIED。
