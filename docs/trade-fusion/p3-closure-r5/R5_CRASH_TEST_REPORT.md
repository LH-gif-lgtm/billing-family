# R5_CRASH_TEST_REPORT

- 测试：真实子进程终止（非 `failure-at` 异常）
- 子进程：`crash_run_r5.py`，在插入 100 行后写 marker 并 sleep
- 控制进程：`crash_test_r5.py` 检测 marker 后 `kill()`
- 结论：**staging 真实进程终止可恢复；不等于断电/OS 崩溃验证**

## 1. 结果

```text
marker_seen: true
killed: true
child_exit: 1
```

终止后重新打开目标库：

```text
integrity_check: ok
biz_document: 0
biz_document_line: 0
biz_party: 0
biz_stock_ledger: 0
```

- 未提交事务未留下业务行。
- SQLite 完整性检查通过。
- 重启（fresh）后完整迁移 24,361 行。

## 2. 恢复

```text
retry_exit: 0
inserted_rows: 24,361
MIGRATED: 10,437
EXCLUDED: 7
```

## 3. 边界

- 这是进程 `kill`，不是断电、蓝屏、磁盘控制器故障。
- 未测试“提交后响应前终止”“两批次之间”“报告生成前”全部细分点。
- 当前 ETL 是全量单事务，没有“部分批次提交”状态；重试是 fresh 重跑，不是断点续传。

## 4. 结论

```text
真实进程终止：PASS（staging）
完整性：PASS
重启后全量迁移：PASS
断电持久性：NOT_VERIFIED
```

不得把本测试称为“已验证真实断电恢复”。
