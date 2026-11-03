# A1 — 金额正确性与账本一致性

时间：2026-11-03
结论：**PASS（本轮定向测试 + 独立数据库算术 + 报表/导出交叉核对）。**

## 1. 定向测试

本轮实际执行（`mvn -Dtest=... test`）：

| 测试类 | Tests | 结果 |
| --- | --- | --- |
| MoneyTest | 31 | 0 failures / 0 errors |
| LedgerEffectsTest | 17 | PASS |
| ConsistencyFuzzTest | 2 | PASS |
| ReportAggregationParityTest | 1 | PASS |
| StatsReportTest | 13 | PASS |
| ReportQueryServiceTest | 1 | PASS |
| ReportStructuralTest | 3 | PASS |
| ReportExportServiceTest | 1 | PASS |
| ImportExportServiceTest | 23 | PASS |
| ImportExportUiTest | 10 | PASS |
| TxnAuthorizationChainTest | 3 | PASS |

合计 105 tests，0 failures / 0 errors。

覆盖：

- 整数分/两位小数/0.01/大额/负数/非法格式/精度；
- 收入、支出、转账、作废/撤销；
- 导入成功/失败/撤销；
- 收入−支出=结余、分类汇总、年度/月度、结构分解、预算；
- 报表聚合与导出。

## 2. 独立合成账本

`ReleaseReadinessFixture` 通过真实 Service 创建（非手工 SQL 写业务表）：

| 账户 | 初始 | 交易 | 期望余额 | 数据库余额 |
| --- | --- | --- | --- | --- |
| 家庭共同账户 | 5,000.00 | 支出 50.00 | 4,950.00 | 4,950.00 |
| 管理员私人账户 | 1,000.00 | 支出 99.99 | 900.01 | 900.01 |
| MEMBER-A 私人账户 | 1,000.00 | 支出 123.45 + 67.89 | 808.66 | 808.66 |
| MEMBER-B 私人账户 | 1,000.00 | 支出 88.88 | 911.12 | 911.12 |
| 现金 | 0 | 无 | 0 | 0 |

独立 Python 计算：

```
EXPECTED {1: 0, 2: 495000, 3: 90001, 4: 80866, 5: 91112}
PERSISTED {1: 0, 2: 495000, 3: 90001, 4: 80866, 5: 91112}
MATCH True
```

`BillingCli check --full`：20 表 / 34 索引 / 8 触发器 / 2 视图，结构指纹一致，数据体检通过。

## 3. 报表 / CSV / XLSX 交叉核对

MEMBER-B 在授权后：

- 报表支出：¥206.77 = 67.89 + 88.88 + 50.00；
- CSV 含 `206.77`，含 `67.89`；
- 撤销授权后报表：¥138.88 = 88.88 + 50.00；
- 撤销后 CSV 不含 `67.89` / `206.77`，含 `138.88`；
- 撤销后 XLSX 不含 `TXN-A-PRIVATE-102` / `67.89`。

## 4. 判定

金额计算、余额、报表、CSV/XLSX 相互可核对；未发现浮点误差、重复舍入或无法解释的差额。A1 **PASS**。

未在本轮逐一手工执行：大额边界、非法金额输入的 GUI 表单；由 Money/MoneyInput/MoneyField 测试覆盖。
