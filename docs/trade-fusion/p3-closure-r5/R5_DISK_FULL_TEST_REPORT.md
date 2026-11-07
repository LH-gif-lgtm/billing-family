# R5_DISK_FULL_TEST_REPORT

- 结论：**SQLite `SQLITE_FULL` 受控模拟 PASS；真实文件系统磁盘满 NOT_VERIFIED**
- 未填满用户真实磁盘，未影响生产

## 1. 受控 SQLite FULL

```text
测试库：target/r5-rehearsal/storage/diskfull.db
PRAGMA max_page_count=10
表：t(x BLOB)
结果：第 8 次插入失败
错误：OperationalError: database or disk is full
```

- 证明 SQLite 写入失败会抛错，不会静默写入。
- 不是“文件系统真的没有空间”，是受控页数上限。

## 2. 未验证

| 场景 | 状态 |
|---|---|
| 文件系统磁盘满 | NOT_VERIFIED |
| 备份空间不足 | NOT_VERIFIED |
| 临时目录空间不足 | NOT_VERIFIED |
| 日志写入失败 | NOT_VERIFIED |
| 附件复制空间不足 | NOT_VERIFIED |
| 恢复目标空间不足 | NOT_VERIFIED |

原因：未使用受限虚拟盘/测试文件系统；不允许填满真实系统盘。

## 3. 影响

- SQLite FULL 路径可检出并回滚。
- 文件系统级满盘仍可能影响日志/备份/附件，生产前需在隔离虚拟机验证。

## 4. 结论

```text
SQLITE_FULL：PASS（模拟）
文件系统满盘：NOT_VERIFIED
生产磁盘风险：未关闭
```
