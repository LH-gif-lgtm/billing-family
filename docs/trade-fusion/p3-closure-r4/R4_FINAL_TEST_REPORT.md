# R4_FINAL_TEST_REPORT

- 执行日期：2026-11-06
- 结论：**工程回归 PASS；staging 迁移/备份/恢复 PASS；生产 NOT_VERIFIED**

## 1. Maven 全量

```text
mvn -B clean verify
BUILD SUCCESS
Tests run: 1125, Failures: 0, Errors: 0, Skipped: 2
Total time: 4:26 min
```

无删除测试、无修改断言、无扩大跳过。

## 2. R4 ETL

```text
source rows 10,444
migrated 10,437
excluded 7
unprocessed 0
target rows 24,361
```

- 二次运行：0 新增、7,110 跳过。
- `failure-at 100`：0 业务行残留。
- 并发：第二写者 `database is locked`。

## 3. 数据库不变量

```text
14/14 PASS
库存 162 / 1,741.74
25 AR 27,685.00；23 AR 净额 0
25 AP 330,478.70；23 AP 296,764.50
重复来源主键 0
外键错误 0
历史凭证 0
```

## 4. 备份/恢复

```text
源/备份/恢复 SHA 一致：08359f37...b68
表数 82；单据 2,446；行 3,404；库存 162
损坏备份 integrity_check 检出
只读写入拒绝
```

## 5. 附件

```text
48/48 复制 SHA 一致
重复文件 DETECTED
损坏文件 DETECTED
回滚后 48/48 重拷
0 个业务附件关联
```

## 6. 故障注入

`R4_F_FAULT_INJECTION_MATRIX.csv` 15 项：

- PASS：13 项
- PARTIAL：1 项（进程终止用 failure-at 代理）
- NOT_VERIFIED：1 项（磁盘满）

## 7. 未测试

- 生产备份/恢复
- 生产切换/回滚
- 磁盘满
- 真实进程强杀
- 多线程同进程
- 旧程序行为

## 8. 结论

```text
Maven：PASS
staging ETL：PASS
不变量：PASS
备份恢复：PASS（staging）
附件机制：PASS；业务附件：BLOCKED
故障注入：12 PASS / 1 PARTIAL / 1 NOT_VERIFIED
生产：NOT_VERIFIED
```
