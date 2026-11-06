# R4_F_BACKUP_RESTORE_REPORT

- 范围：R4 staging 数据库（`target/r4-staging/db/staging.db`）
- 不涉及生产库
- 结论：**备份/恢复 PASS（staging）；生产恢复 NOT_VERIFIED**

## 1. 备份

```text
源 staging.db SHA-256   08359f3714527160f242a9bd6719e3432d08b246d4d4a2bfccd4706329740b68
备份 staging-backup.db  08359f3714527160f242a9bd6719e3432d08b246d4d4a2bfccd4706329740b68
备份 audit-backup.db    同源 sidecar
```

- 备份为文件级复制；复制后 SHA 一致。
- 同时备份 `staging_audit.db`。

## 2. 恢复

```text
恢复 staging.db SHA-256  08359f3714527160f242a9bd6719e3432d08b246d4d4a2bfccd4706329740b68
```

| 检查 | 源 | 备份 | 恢复 |
|---|---:|---:|---:|
| integrity_check | ok | ok | ok |
| 表数 | 82 | 82 | 82 |
| 单据 | 2,446 | 2,446 | 2,446 |
| 单据行 | 3,404 | 3,404 | 3,404 |
| 库存流水 | 3,404 | 3,404 | 3,404 |
| 收款 | 880 | 880 | 880 |
| 付款 | 6 | 6 | 6 |
| 应付 | 1,085 | 1,085 | 1,085 |
| 应收 | 1,352 | 1,352 | 1,352 |
| 库存数量 | 162.0000 | 162.0000 | 162.0000 |

## 3. 损坏备份

复制备份并翻转中间一个字节：

```text
integrity_check: row 1234 missing from index sqlite_autoindex_biz_cost_entry_1
corrupt_detected: true
```

- 损坏备份能被 `PRAGMA integrity_check` 检出。
- 不能把“备份文件存在”当作“可恢复”；必须实际恢复并校验。

## 4. 写入失败

以 SQLite `mode=ro` 打开后插入：

```text
REJECTED: OperationalError (attempt to write a readonly database)
```

## 5. 结论

```text
staging 备份：PASS
staging 恢复：PASS（SHA/表数/行数/库存一致）
损坏备份检出：PASS
只读写入拒绝：PASS
生产备份/恢复：NOT_VERIFIED
```

生产恢复必须另行在用户指定环境演练；本轮未触碰生产库。
