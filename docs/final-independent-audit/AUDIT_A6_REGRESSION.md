# A6 — 全量回归与独立克隆

时间：2026-11-03
HEAD：`b219c6c`（代码 `909a2dc`）
本轮未修改源码。

## 主工作区

```
mvn -B clean verify
Tests run: 970, Failures: 0, Errors: 0, Skipped: 2
BUILD SUCCESS
Surefire XML: 108
```

## 独立克隆

`git clone --local` → `b219c6c`：

```
Tests run: 970, Failures: 0, Errors: 0, Skipped: 2
BUILD SUCCESS
```

## Skipped

`BackupPathMigrationReconciliationTest` T12-A/T12-B：

- Windows 无法创建符号链接；
- 保留 SKIPPED；
- 未改为 PASS，未删除测试。

## 定向审计测试

本轮额外运行：

- 财务/金额/报表/导出/导入：105 tests，0 failures；
- 隐私/授权/会话：46 tests，0 failures；
- 备份/恢复/完整性：34 tests，0 failures。

这些包含在 970 总数内，不重复累计。

## 判定

A6 **PASS**。
