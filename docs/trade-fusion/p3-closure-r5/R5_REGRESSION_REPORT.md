# R5_REGRESSION_REPORT

- 命令：`mvn -B clean verify`
- HEAD：`3b8eaa9`（本轮起始；R5 文档未提交时执行）
- 环境：Windows 10.0.26100，Java 21.0.11，Maven 3.9.9
- 结果：

```text
BUILD SUCCESS
Tests run: 1125, Failures: 0, Errors: 0, Skipped: 2
Total time: 4:18 min
```

## 跳过

```text
t12InternalSymbolicLinkWithMatchingShaIsRejected
t12ExternalSymbolicLinkWithMatchingShaIsRejected
```

- 原因：当前用户无创建符号链接权限（WinError 1314）。
- 未修改/删除测试；标记 NOT_VERIFIED。
- 见 `R5_SYMBOLIC_LINK_TEST_REPORT.md`。

## 定向测试

| 项 | 结果 |
|---|---|
| R5 ETL 首次 | 24,361 行 |
| R5 二次运行 | 0 新增 / 7,110 跳过 |
| failure-at 100 | 0 业务行 |
| 真实 kill | 0 业务行 / 重跑 24,361 |
| 备份恢复 | SHA/行数一致 |
| 不变量 | 14/14 PASS |

## 结论

```text
全量回归：PASS（1125/0/0/2）
符号链接门禁：NOT_VERIFIED
不得声称所有安全测试通过
```
