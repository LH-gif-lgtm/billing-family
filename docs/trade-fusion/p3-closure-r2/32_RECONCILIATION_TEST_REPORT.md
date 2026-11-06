# 32 — 对账测试报告

- 执行日期：2026-11-06
- 数据源：`DATA\25\25.mdb` 的独立临时只读副本
- 脚本：
  - `R2_SQL_EVIDENCE/extract_r2.py`（只读提取，运行后删除临时副本）
  - `R2_SQL_EVIDENCE/verify_r2.py`（独立复算 + 负向控制）
- 实际执行：`python -I verify_r2.py` → **ALL R2 INDEPENDENT CHECKS PASSED**
- 说明：本轮未重新执行完整 Maven 套件；工程回归属于 G9 最终门禁，见 `39_FINAL_ACCEPTANCE_REPORT.md`

## 1. 正向检查（实际输出）

```text
[PASS] purchase lines: 702
[PASS] sales lines: 940
[PASS] purchase qty: 18339.0000
[PASS] sales qty: 18221.0000
[PASS] purchase amount: 330478.70
[PASS] sales amount: 498177.50
[PASS] sales cost: 329296.62
[PASS] stock qty: 118.0000
[PASS] stock amount: 1182.08
[PASS] qty conservation: 0.0000
[PASS] amount conservation: 0.00
[PASS] AR difference: 27685.00
[PASS] AP difference: 330478.70
[PASS] fund net: 451627.00
[PASS] inventory difference register rows: 0
[PASS] per-SKU cost delta: 0.00
[PASS] SKU 0001..0044 cost delta: 0.00（44/44）
```

## 2. 负向控制（实际输出）

为证明检查脚本不是“永远通过”，故意引入三类误差，脚本均能检出：

```text
[PASS] negative control detected: purchase amount +0.01 (delta=0.01)
[PASS] negative control detected: sales quantity 8.5 truncated to 8 (delta=0.5000)
[PASS] negative control detected: cost rounded down by 0.01 (delta=0.01)
```

这三类分别对应：
1. 金额尾差；
2. 早期 `int()` 截断小数数量（曾导致 SKU 39 假差异）；
3. 成本四舍五入方向错误。

## 3. 覆盖范围

| 检查 | 覆盖 | 结果 |
|---|---|---|
| 采购行数/数量/金额 | 702 行 | PASS |
| 销售行数/数量/金额 | 940 行 | PASS |
| 销售成本 | 940 行 | PASS |
| 库存快照/理论库存 | 44 SKU×仓库 | PASS |
| SKU 成本恒等 | 44/44 | PASS |
| 客户应收期间差额 | 81 客户 | PASS（期初 BLOCKED） |
| 供应商应付期间差额 | 25 供应商 | PASS（付款 BLOCKED） |
| 资金账户净额 | 4 账户 | PASS（期初 BLOCKED） |
| 退货 | 0 行 | NOT_APPLICABLE |
| 复式凭证 | 无历史凭证 | NOT_APPLICABLE |

## 4. 未覆盖/未验证

- 期初余额：无数据，不能计算期末余额。
- 付款：`a_pay` 0 行，不能验证应付减少。
- 单据级核销：旧库未直接暴露，账龄无法验证。
- 税额：无税率/税额字段。
- 附件引用：68 个附件未建立单据映射。
- 23.mdb：仅结构对照，未做行级重算。
- 19 个 MJP：未做恢复测试。
- 旧程序行为：未运行旧程序连接原件。

## 5. 结论

```text
期间数量/金额/成本主链：PASS
独立复算：PASS
负向控制：PASS
期初/AR/AP/税务/附件：BLOCKED
对账测试总体：PARTIAL
```

主链数字可重复、可复核；但不能据此宣称历史账务已全部重建或迁移零丢失。
