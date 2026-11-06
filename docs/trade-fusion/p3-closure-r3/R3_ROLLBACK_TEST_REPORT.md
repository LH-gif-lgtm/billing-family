# R3_ROLLBACK_TEST_REPORT

## 1. 测试方法

在独立目录 `target/r3-staging-failure` 执行：

```text
etl_r3.py --staging-dir target/r3-staging-failure --fresh --failure-at 100
```

ETL 在插入第 100 行后主动抛 `INJECTED_FAILURE_AT_100`。目标库和 sidecar 各一个事务；异常路径同时 rollback。

## 2. 结果

```text
ETL status      FAILED
inserted_rows   100（内存计数，未提交）
error           INJECTED_FAILURE_AT_100
```

回滚后实际目标库：

```text
schema tables   82
biz_operator    0
biz_document    0
biz_document_line 0
biz_party       0
```

sidecar：

```text
run.status      FAILED
source_record   0
```

## 3. 结论

```text
单事务原子性：PASS
失败后无半成品：PASS
失败证据保留：PASS（run FAILED）
旧原件影响：NONE
```

## 4. 边界

- 本测试是“插入过程中异常”，不是进程被强杀/断电。
- 未测试“批次提交后报告生成失败”；该场景数据已提交，报告缺失，需靠 sidecar 追溯。
- 未测试磁盘满、文件锁、Windows 进程终止。
- 生产回滚仍为设计稿（`36_ROLLBACK_DESIGN.md` 为 R2；R3 未做生产库恢复演练）。

```text
staging 回滚：PASS
生产回滚：NOT_VERIFIED
```
