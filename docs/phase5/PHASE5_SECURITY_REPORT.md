# PHASE 5 安全报告

> 状态：P5-0/P5-1/P5-3 安全回归；非第三方安全认证。
> 约束：不声称 Mimosa 通过；既有扫描仍 partial/inconclusive。

## 1. 已修复

### 1.1 导入资源边界（P5-0）

- 预览只解析 actor 可见账户；
- 文件账户列不能解析到他人 PRIVATE；
- 写入前逐行复核账户可见性；
- 每笔导入交易建立 `resource_access`（家庭账户 FAMILY，其他 PRIVATE，owner=actor）；
- ADMIN + 近期二次验证；普通成员不能调用特权导入。
- 详见 [P5-0 导入安全修复](P5-0-IMPORT-SECURITY-FIX.md)。

### 1.2 授权筛选单值缺陷（P5-3）

`AuthorizedTxnRepository.bindEnums` 曾用 NULL 补槽；SQLite `IN (..., NULL)` 经 `IFNULL` 会变成“不过滤”，
导致“只看支出/只看正常”可能带入收入或作废账单。修复为有效值 + 空字符串补槽，并新增 `AuthorizedTxnFilterTest`。

### 1.3 报表权限

- 报表/导出/打印全部复用 `ReportQueryService` 的 actor 授权结果；
- 管理员不自动看他人 PRIVATE；
- 账户流只汇总可见交易，不使用余额减法；
- 报表导出/打印前校验当前 actor 与结果包 metadata actor 一致；
- 新增 `ReportAuthorizationTest`（管理员/成员私人数据、失效会话）。

## 2. 验证

- `mvn -B clean verify`：937 / 0 / 0 / 2（P5-3/P5-4 阶段）；
- `ImportAuthorizationTest` 4；`ReportAuthorizationTest` 1；`AuthorizedTxnFilterTest` 1；
- `ExportActorBindingTest`、`FamilyFinanceAuthorizationTest`、`SessionRaceSecurityTest` 等既有安全测试继续通过；
- CSV 报表公式注入防护有单元断言。

## 3. 残余

1. 历史孤立导入记录未回填（需只读诊断 + 用户确认修复）。
2. 账户流未做隐藏交易完整性布尔检查；当前 `periodComplete=false`。
3. T12-A/T12-B 符号链接 NOT TESTED。
4. Mimosa 全量扫描仍 partial/inconclusive；不能称安全认证通过。
5. 打印无自动测试（系统对话框）；人工打印验收未做。
6. 10 万笔性能基线已测，但未做内存/CPU 峰值认证。

## 4. 结论

**未发现当前生产普通成员/访客可直接利用的未授权报表/导出路径；P5-0 导入边界已修复；P5-3 授权筛选缺陷已修复。**
历史孤立导入、账户完整性和扫描覆盖仍是明确残余，不能写成“安全通过”。
