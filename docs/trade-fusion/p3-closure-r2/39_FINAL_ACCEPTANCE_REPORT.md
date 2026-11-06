# 39 — R2 最终验收报告

- 任务：P3-CLOSURE-R2 历史账务全量重建、业务证据核验与数据迁移准入审计
- 执行日期：2026-11-06
- 实际 HEAD：`a407459a948016f05804eb8f0a6f08573f902bd7`
- 分支：`feature/trade-fusion`
- 执行性质：只读审计；未修改业务代码/Schema/真实账本/旧原件；未执行迁移
- **最终结论：BLOCKED（有条件部分通过，不得生产迁移，不得宣称会计/税务合规）**

## 1. 交付物

`docs/trade-fusion/p3-closure-r2/` 下 39 个指定文件：

```text
01_BASELINE_RECHECK.md
02_SOURCE_DATABASE_SCOPE.md
03_SKU_MASTER_AUDIT.csv
04_SKU_WAREHOUSE_INVENTORY.csv
05_STOCK_MOVEMENT_TRACE.csv
06_INVENTORY_DIFFERENCE_REGISTER.csv
07_PURCHASE_COST_TRACE.csv
08_SALES_COGS_TRACE.csv
09_RETURN_COST_TRACE.csv
10_COST_RECONCILIATION.csv
11_CUSTOMER_MASTER_AUDIT.csv
12_SUPPLIER_MASTER_AUDIT.csv
13_AR_CUSTOMER_RECONCILIATION.csv
14_AP_SUPPLIER_RECONCILIATION.csv
15_SETTLEMENT_TRACE.csv
16_FUND_ACCOUNT_MASTER.csv
17_FUND_TRANSACTION_TRACE.csv
18_FUND_ACCOUNT_RECONCILIATION.csv
19_DATABASE_SCOPE_REGISTER.csv
20_DATABASE_VERSION_COMPARISON.csv
21_BACKUP_INTEGRITY_REGISTER.csv
22_ATTACHMENT_REFERENCE_REGISTER.csv
23_LEGACY_TO_BILLING_MAPPING.csv
24_MAPPING_EXCEPTION_REGISTER.csv
25_ACCOUNTING_POLICY_MATRIX.md
26_TAX_POLICY_BLOCKERS.md
27_ACCOUNTING_CHART_REVIEW.md
28_STATUTORY_REPORT_BLOCKERS.md
29_CROSS_MODULE_RECONCILIATION.md
30_ACCOUNTING_BUSINESS_CONSISTENCY.csv
31_INVARIANT_AUDIT.csv
32_RECONCILIATION_TEST_REPORT.md
33_DATA_QUALITY_TEST_REPORT.md
34_MIGRATION_ACCEPTANCE_GATE.md
35_ZERO_LOSS_MIGRATION_PLAN.md
36_ROLLBACK_DESIGN.md
37_EXCEPTION_REGISTER.csv
38_USER_CONFIRMATION_REQUIRED.md
39_FINAL_ACCEPTANCE_REPORT.md
```

辅助证据（不计入 39 个交付物）：`R2_SQL_EVIDENCE/extract_r2.py`、`verify_r2.py`、`mvn-verify-r2.log`、`legacy-originals-r2.sha256`。

## 2. G0–G9 实际结果

| 门禁 | 结果 | 证据 |
|---|---|---|
| G0 基线 | PASS | HEAD `a407459`；受保护 6 个哈希一致；旧原件 112 文件快照 |
| G1 数据源范围 | PASS | 25 主账套；23 对照；XGJMini 排除；未合并 |
| G2 主数据 | PARTIAL | 44 SKU / 81 客户 / 25 供应商 / 仓库；单位/角色待确认 |
| G3 库存 | PASS | 44/44 差异 0；流水 1,642 行；期末 118 / 1,182.08 |
| G4 成本 | PASS（MAVG） | 采购 330,478.70 = 成本 329,296.62 + 库存 1,182.08 |
| G5 往来 | BLOCKED | AR 27,685.00；AP 330,478.70；期初/付款/核销缺 |
| G6 资金 | BLOCKED | 4 账户；净额 451,627.00；期初缺 |
| G7 政策/税务 | BLOCKED | 制度/科目/税率/含税口径未确认 |
| G8 映射/附件/审计 | PARTIAL | 34 类对象映射初稿；68 附件未链接；操作员未映射 |
| G9 迁移演练/回滚/回归 | BLOCKED（工程回归 PASS） | Maven 1125/0/0/2；回滚未演练；迁移未执行 |

## 3. 关键数字（独立复算）

```text
采购：702 行 / 18,339.0000 / 330,478.70
销售：940 行 / 18,221.0000 / 498,177.50
销售成本：329,296.62
毛利：168,880.88
期末库存：118.0000 / 1,182.08
采购 = 成本 + 库存：330,478.70 = 329,296.62 + 1,182.08
收款：469 笔 / 470,492.50
支出：18,865.50
资金净额：451,627.00
客户应收差额：27,685.00（14/81 非零）
供应商应付：330,478.70（25/25；付款 0）
退货：0（NOT_APPLICABLE）
```

独立脚本 `verify_r2.py` 实际输出：

```text
ALL R2 INDEPENDENT CHECKS PASSED
[PASS] negative control detected: purchase amount +0.01
[PASS] negative control detected: sales quantity 8.5 truncated to 8
[PASS] negative control detected: cost rounded down by 0.01
```

## 4. 工程与安全

- `mvn -B clean verify`：**BUILD SUCCESS**；`Tests run: 1125, Failures: 0, Errors: 0, Skipped: 2`；耗时 4:17。
- Mimosa deep scan：
  - scanId `scan-2026-11-06T04-49-20.315Z-bff4ffb0a1df`
  - seal `sha256:b458b45b4fdc4387fb6e10800c85d1892276b3a8b87173bb41959cf719ce0b86`
  - `findingCount: 0`；依赖扫描 13 包，0 命中。
- 受保护资产：6 个 SHA-256 与基线完全一致（见 01）。
- 旧原件：112 个文件已生成 SHA-256 快照；本轮未写原件，未运行旧程序连接原件。
- 数据库密码只在内存中使用，未进入日志/报告/CSV/Git。

> 安全扫描 0 命中只表示该工具在静态证据边界内未发现问题，不等于绝对安全；测试通过不等于会计合规。

## 5. 阻断项（必须关闭）

| 优先级 | 阻断 | 文件 |
|---|---|---|
| P0 | 期初库存/应收/应付/资金 | 13/14/18/38 |
| P0 | 付款证据缺失（`a_pay` 0 行） | 14/37 X06/X20 |
| P0 | 会计制度/正式科目/含税口径 | 25/26/27/28 |
| P1 | 单据级核销 | 15/37 X21 |
| P1 | 附件-单据引用 | 22/37 X22 |
| P1 | 23.mdb 范围、XGJMini 排除 | 02/37 X25/X26 |
| P1 | 操作员/审计映射 | 23 M33/M34 |
| P2 | 单位换算、客户/供应商角色、disc 语义 | 23/24/37 |
| P2 | 回滚演练、迁移试运行 | 35/36 |

## 6. 结论

```text
R2 审计完成度：39/39 文件
业务主链（数量/金额/成本/库存）：PASS
独立复算与负向控制：PASS
工程回归：PASS
安全扫描：0 命中（非绝对保证）
往来/资金期初：BLOCKED
政策/税务/法定报表：BLOCKED
34 类对象映射：PARTIAL
零丢失迁移：NOT_PROVEN
回滚：NOT_VERIFIED
生产迁移准入：BLOCKED
R2 最终状态：BLOCKED
```

**允许的下一步**：仅限在隔离环境进行只读导出、映射补全和试运行设计；在 `38_USER_CONFIRMATION_REQUIRED.md` 的 P0 项关闭、试运行差异为 0、回滚演练通过前，不得写生产库、不得出具法定报表、不得宣称 P3 验收完成。
