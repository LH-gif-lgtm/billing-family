# P4_R4_FINAL_ACCEPTANCE

- 日期：2026-11-07
- 分支：`feature/trade-fusion-p4-r1-closure`
- 起始 HEAD：`06993376b711c28bdbd7d45d95caca49b36fc5cc`
- 实现提交：`970c9fb feat(p4): add return center, quality disposition, and refunds`
- 测试提交：`04d2549 test(p4): cover return refund lifecycle and real GUI`
- 视觉矩阵提交：`af4e680 test(p4): expand return visual acceptance matrix`
- 文档提交：`19b70e5 docs(p4): record returns and refunds acceptance`
- Schema：V13 / 82 表（未升级）
- 全量回归：`1164 / 0 / 0 / 6`，BUILD SUCCESS，4:32
- R4 GUI E2E：1/1 PASS，59.99 s
- 采购/销售/付款 GUI 回归：3/3 PASS
- R4 截图：36 张
- 独立 Mimosa：0 findings
- 保护资产：6/6 未变；旧原件 112/112；根日志未变

## 1. 逐项判定

| 验收项 | 结果 |
|---|---|
| 采购退货 GUI 闭环 | PASS |
| 采购退货部分/多次/多行 | PASS（Service + GUI 部分退货） |
| 采购退货审核分离 | PASS |
| 采购退货库存/成本/应付/事件/审计 | PASS |
| 销售退货 GUI 闭环 | PASS |
| 销售退货质量处置（可售/待检/破损/不可售） | PASS（处置仓隔离；非持久化枚举） |
| 销售退货库存/原成本/应收/事件/审计 | PASS |
| 供应商退款（IN，独立于退货） | PASS |
| 供应商部分退款/未退余额/历史 | PASS |
| 客户退款（OUT，独立于退货） | PASS |
| 客户部分退款/未退余额/历史 | PASS |
| 退货冲正（采购/销售） | PASS |
| 退款冲正 | PASS |
| 不删除、只反向事实 | PASS |
| 期间控制 | PASS（服务校验） |
| 退款已执行时禁止冲正退货 | PASS |
| 退货/退款异常测试 | PASS |
| 真实 JavaFX GUI E2E | PASS |
| 独立对账/不变量 | PASS（测试场景） |
| 客户收款列表 DB 分页 | PASS（Service 25 笔） |
| 金额右对齐 | PARTIAL（R4 列） |
| 125%/150% 视觉矩阵 | PARTIAL（小屏 150% 截断） |
| 1000 行资金流水 GUI/内存 | NOT_VERIFIED |
| GUI 大数据分页点击 | NOT_VERIFIED |
| 期初余额 | OPENING_BALANCE_UNCONFIRMED |
| Hook `scanner_enobufs` | NOT_VERIFIED |
| 独立 Mimosa | PASS（0） |
| 保护资产 | PASS |

## 2. 关键业务结果

```text
采购 20 @ 5.00，付款 100.00，采购退货 3
→ 库存 17（采购退货后）
→ AP 原额 85.00，已付 85.00，供应商退款义务 15.00

销售 10 @ 10.00，收款 100.00，销售退货 3
→ 库存 10
→ AR 原额 70.00，已收 70.00，客户退款义务 30.00

供应商退款 10.00 → 未退 5.00
客户退款 30.00 → 冲正 → PENDING
销售退货冲正 → 库存 7，AR 恢复 100.00/100.00/0
客户退款义务 → CANCELLED
资金净额 → +10.00
```

## 3. 证据

- `P4_R4_PURCHASE_RETURN_REPORT.md`
- `P4_R4_SALES_RETURN_REPORT.md`
- `P4_R4_SUPPLIER_REFUND_REPORT.md`
- `P4_R4_CUSTOMER_REFUND_REPORT.md`
- `P4_R4_REVERSAL_REPORT.md`
- `P4_R4_INVENTORY_COST_REPORT.md`
- `P4_R4_AR_AP_REPORT.md`
- `P4_R4_RECONCILIATION_REPORT.md`
- `P4_R4_GUI_E2E_REPORT.md`
- `P4_R4_SCREENSHOT_INDEX.md`
- `P4_R4_TEST_REPORT.md`
- `P4_R4_SECURITY_REVIEW.md`
- `P4_R4_ASSET_AUDIT.md`
- `P4_R4_OPEN_ISSUES.md`

## 4. 明确边界

1. GUI 是 JavaFX 控件级自动化，不是 OS 鼠标/人工点击。
2. 普通 `mvn verify` 跳过 4 个 GUI E2E；均已单独执行。
3. 质量处置用独立仓，不新增质量字段；一单一个处置。
4. 一张退货一条退款义务；不支持合并多张退货退款。
5. 1280×720/1440×900 的 150% 需滚动，存在截断。
6. 1000 行资金流水 GUI 与内存未测。
7. 未连接真实账本；期初余额未确认。
8. Hook `scanner_enobufs` 未验证；独立 Mimosa 0。

## 5. 最终状态

```text
P4-R4-RETURNS-REFUNDS：PARTIAL
```

说明：核心退货、质量隔离、退款、冲正和真实 GUI 闭环已通过；视觉矩阵、大数据 GUI 性能、合并退款等明确缺口未完成，因此不标记 PASS。

## 6. 文档提交

本文档所在文档提交：`19b70e5 docs(p4): record returns and refunds acceptance`。收尾提交见 `git log`。
