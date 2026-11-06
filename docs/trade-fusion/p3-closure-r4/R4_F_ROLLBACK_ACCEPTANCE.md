# R4_F_ROLLBACK_ACCEPTANCE

- 环境：独立 `target/r4-staging/failrun`
- 方法：ETL `--fresh --failure-at 100`
- 结论：**staging 事务回滚 PASS；生产回滚 NOT_VERIFIED**

## 1. 执行

```text
status FAILED
error INJECTED_FAILURE_AT_100
inserted_rows 100（内存计数，未提交）
```

## 2. 回滚后

```text
schema tables 82
biz_operator 0
biz_document 0
biz_document_line 0
biz_party 0
```

- 目标库无半成品业务数据。
- sidecar `run.status=FAILED` 保留失败证据。

## 3. 备份恢复回滚

- staging 备份/恢复 SHA 一致；恢复后 82 表、2,446 单据、3,404 行、库存 162 一致。
- 损坏备份被 integrity_check 检出，不能恢复。

## 4. 生产回滚

未执行：

- 未连接生产库；
- 未替换发行文件；
- 未做生产备份恢复演练；
- 未验证生产进程切换。

```text
staging 回滚：PASS
生产回滚：NOT_VERIFIED
生产授权：NO
```

## 5. 验收

| 项 | 结果 |
|---|---|
| 事务原子性 | PASS |
| 失败无残留 | PASS |
| 失败记录 | PASS |
| 备份恢复 | PASS（staging） |
| 损坏备份拒绝 | PASS |
| 生产恢复 | NOT_VERIFIED |
