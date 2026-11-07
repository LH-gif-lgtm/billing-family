# R5_WAL_RECOVERY_REPORT

- 结论：**WAL 主文件单独复制不是一致备份；必须使用 SQLite backup API 或一致性快照**
- 环境：staging 副本；未触碰生产

## 1. 测试

```text
1. 复制 staging.db
2. PRAGMA journal_mode=WAL
3. INSERT biz_operator 999999，commit
4. 不 checkpoint
5. 只复制主 .db（不带 -wal）
6. 用 SQLite backup API 生成一致备份
```

## 2. 结果

```text
main_only_has_row: 0
backup_api_has_row: 1
main_only_integrity: ok
```

- 主文件单独复制：完整性 ok，但**丢失已提交的 WAL 记录**。
- `Connection.backup()`：包含 WAL 中已提交记录。
- 这说明“复制 .db 文件”不能保证最新一致备份。

## 3. 恢复

- 主文件单独复制后的库可以打开，但业务记录少 1。
- backup API 备份可以恢复，记录完整。
- 未测试 WAL 文件损坏/半写/并发 checkpoint。

## 4. 要求

生产备份必须：

```text
使用 SQLite backup API 或停止写入后 checkpoint + 文件复制
或使用一致性文件系统快照
并记录 SHA-256、Schema 版本、记录数
```

不能只复制主 `.db` 文件。

## 5. 结论

```text
WAL 一致性风险：已证实
backup API：PASS
主文件单独复制：NOT SUFFICIENT
生产 WAL 备份：需实现/验证
```
