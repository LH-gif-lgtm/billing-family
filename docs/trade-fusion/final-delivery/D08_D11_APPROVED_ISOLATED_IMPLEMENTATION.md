# D-08～D-11 已选政策的隔离实现与回归

日期：2026-11-13  
用户决策：**D-08=A、D-09=A、D-10=A、D-11=B（开票账龄与到期逾期双口径）**  
实现：`p5-modern/billing-integration/.../finance/ApprovedFinancePolicy.java`  
测试：`p5-modern/billing-integration/src/test/java/com/billing/integration/ApprovedFinancePolicyTest.java`

## 1. 状态与边界

- 验收状态：**USER_SELECTED / ISOLATED_IMPLEMENTATION_VERIFIED**（实现枚举为 `APPROVED_ISOLATED`；正式会计未批准）。
- 不是 `FORMAL_APPROVED`；正式会计适用性仍需另行验证。
- 未接入正式报表、正式 Service/Repository、真实账本或生产默认。
- 未修改 Schema V17、历史成本或已结期间；不自动核销、不自动生成坏账凭证。
- 所有结果显式携带 `APPROVED_ISOLATED` 与“formal accounting applicability is pending”说明。
- 未删除任何迁移代码；旧 MDB 范围变更见 `TARGET_SCOPE_AND_RELEASE_DECISIONS.md`。

## 2. D-08=A：成本按过账期，退货/冲正负向恢复

公式：

```text
COGS(period) = Σ SALE(postingDate∈period)
             − Σ RETURN(postingDate∈period)
             − Σ REVERSAL(postingDate∈period)
```

- 跨期退货在退货过账期负向恢复，不追溯已结期间。
- 历史成本不静默重算；报表脚注必须显示口径。
- 案例：1 月销售 4×10=40；2 月退货 1×10 → 1 月 40.00、2 月 -10.00。

实现：`salesCostByPostingPeriod(entries, from, to)`，复用 `FinanceMetrics.salesCost` 的成本台账口径。

详细契约：`salesCostDetailed(movements, from, to)`：

- 销售必须带 `outboundRecordId`、`costVoucherId`；退货/冲正必须带原销售单
  与原出库记录，且 `unitCost` 等于原出库成本（`currentUnitCost` 可变化但不参与）；
- 退货类型必须为 `NORMAL_RESALABLE` / `INSPECTION` / `SCRAP`，结果按类型汇总；
- `periodClosed=true` 的普通退货/冲正抛 `ClosedPeriodException`；
- `majorCorrection=true` 抛 `UnsupportedOperationException`，走独立审批；
- 重复 `documentId+lineId` 抛 `DuplicateCostMovementException`；
- 先完整校验再计算，任一失败不返回部分结果。

## 3. D-09=A：净销售额 − 销售成本；税不进毛利，运费单列

公式：

```text
netSales = grossSales − discounts − returns
grossProfit = netSales − salesCost
freightExpense = Σ freight        （单列，不进入成本）
taxExcluded = Σ tax               （仅披露，不进入毛利）
```

- 退货冲减退货发生期；不重算历史。
- 案例：销售 1000、折扣 50、退货 100、税 130、成本 600、运费 20
  → 净销售 850、毛利 250、运费费用 20、税 130 不计入毛利。
- 多组成交聚合：折扣/退货/税/运费分别汇总后计算。

实现：`grossProfit(List<SalesComponents>, salesCost)`。

- `purchaseFreightInCost` 仅披露，假定已包含在成本台账的销售成本中，不二次扣减；
- `operatingContribution = grossProfit − salesFreightExpense`，明确不是净利润；
- 无 COST 权限时 `grossProfit(..., hasCostPermission=false)` 抛
  `CostAccessDeniedException`，不读取/推断成本与毛利。

## 4. D-10=A：平均库存=（期初+期末）/2；期间显式

公式：

```text
averageInventory = (openingInventory + closingInventory) / 2
turnover = COGS / averageInventory
days = daysInPeriod / turnover
```

- 期间必须显式；支持按天数或起止日期（含首尾）。
- 平均库存为零时 `defined=false`，周转与天数输出 0，不静默补零。
- 案例：COGS 1200、期初 100、期末 300、365 天
  → 平均 200、周转 6.0000、天数 60.83。

实现：`inventoryTurnover(cogs, opening, closing, days)` 与
`inventoryTurnover(cogs, opening, closing, periodStart, periodEnd)`。

详细契约：`inventoryTurnoverPolicy(cogs, valuation, periodType, start, end, cogsBasis, method)`：

- `PeriodType` 支持 `MONTH` / `QUARTER` / `YEAR` / `CUSTOM`；
- `InventoryValuation.transferInTransit` 仅披露，不进入期初/期末平均，避免跨仓
  调拨重复计算；
- 销售成本与库存成本 `CostBasis` 必须一致，否则拒绝；
- 估值不可靠或平均库存为零时 `defined=false`、`turnover=null`、
  `daysInPeriod=null`，reason 分别为 `DATA_INSUFFICIENT` /
  `AVERAGE_INVENTORY_ZERO`，不伪造零周转；
- `AverageMethod.DAILY_WEIGHTED` 仅保留未来扩展位，当前明确拒绝。

## 5. D-11=B：开票账龄与到期逾期双口径

同一批未结应收同时输出两套分桶：

### 5.1 开票账龄

```text
invoiceAgeDays = cutoff − invoiceDate      （自然日）
桶：0-30 / 31-60 / 61-90 / 90 天以上
```

### 5.2 到期逾期

```text
dueDate ≥ cutoff        → 未到期
dueDate < cutoff        → overdueDays = cutoff − dueDate
桶：逾期 1-30 / 31-60 / 61-90 / 90 天以上
dueDate 缺失            → 无到期日（单列，不推算）
```

- 只统计 `remaining > 0`；截止日与起算日必须有效。
- 到期日等于截止日算“未到期”，不算逾期。
- 自然日，不做节假日/工作日顺延。
- 不自动核销、不自动坏账；坏账只能人工确认后另行处理。
- 报表/导出必须同时显示截止日与两套口径，不能只写“账龄”。

案例（截至 2026-04-15）：

| 应收 | 开票日 | 到期日 | 未结 | 开票账龄桶 | 到期逾期桶 |
|---|---|---|---|---|---|
| 甲 | 2026-01-15 | 2026-03-15 | 100 | 61-90 天（90 天） | 逾期 31-60 天（31 天） |
| 乙 | 2026-02-01 | 2026-05-01 | 50 | 61-90 天（73 天） | 未到期 |
| 丙 | 2026-01-10 | 无 | 30 | 90 天以上（95 天） | 无到期日 |
| 丁 | 2026-01-01 | 2026-02-01 | 0 | 不计入 | 不计入 |

实现：`receivableAgingDual(List<Receivable>, cutoff)`，返回
`DualAgingResult(invoiceAging, overdueAging)`。

活动口径：`receivableAgingDualFromActivity(List<ReceivableActivity>, cutoff)`：

- `PARTIAL_PAYMENT` / `ALLOCATION` / `CREDIT_NOTE` 减少未结；
- `REFUND` 增加未结（退客户信用）；
- 同一 activity 的重复 `movementId` 或重复 `activityId` 拒绝；
- 负余额（客户信用）超出账龄契约，明确拒绝，需由信用台账处理；
- 报表预览 `renderDualAgingPreview` 同时显示开票口径、到期口径、截止日与
  “不自动核销或坏账”。

### 5.3 隔离业务服务

`ReceivableAgingService` 通过只读 `Port` 读取合成/隔离的未结应收活动：

- `generate(cutoff)` → `DualAgingResult`；
- `preview(cutoff)` → 双报表文本；
- `exportCsv(cutoff)` → UTF-8 BOM 两节 CSV；
- 端口返回 null/截止日为空/开票日晚于截止日均拒绝；
- 不直接访问正式数据库，不自动核销/坏账。

## 6. 测试与回归

新增 `ApprovedFinancePolicyTest` 25 项 + `ReceivableAgingServiceTest` 3 项：

- 元数据为 `APPROVED_ISOLATED`，不是正式会计批准；
- D-08 跨期退货 1 月 40 / 2 月 -10；跨年（2025-12 → 2026-01）同口径；
- D-08 详细：正常可售/待检/报损三类退货分别汇总；退货恢复原出库成本
  （`currentUnitCost` 变化不影响）；必须有原销售单/原出库记录/出库与成本凭证；
- D-08 拒绝：已结期间普通退货、重复退货行、缺失关联、退货成本与原成本不一致、
  重大差错更正；
- D-09 净销售 850 / 毛利 250 / 运费 20 / 税 130 单列；多组成交聚合；
  折扣与退货不双重扣减；采购运费披露但不二次扣减；经营贡献 230 不等于净利润；
- D-09 无 COST 权限时抛 `CostAccessDeniedException`，不读取/推断成本与毛利；
- D-10 期初期末平均、周转 6.0000、天数 60.83、日期与天数等价；
- D-10 月/季/年三种期间；调拨在途 50 不计入平均；平均为零/估值不可靠时
  `defined=false`、周转与天数为 `null`，不伪造零周转；成本口径不一致拒绝；
  日加权仅保留扩展位并明确拒绝；
- D-11 双口径分桶、无到期日单列、零余额排除、到期日等于截止日不算逾期、
  开票日晚于截止日拒绝；
- D-11 活动口径：部分收款、多次核销、贷项冲抵、退款；重复 movementId /
  重复 activityId 拒绝；负余额（客户信用）明确不在账龄契约；
- D-11 跨年与 30/31/60/61/90/91 天边界；重复回调结果确定；
- D-11 双报表预览同时显示开票口径、到期口径、截止日与“不自动核销或坏账”；
- D-11 业务服务：端口注入、部分收款/贷项/退款、空截止日/null 端口/非法开票日拒绝。

实测：

```text
mvn -o -B -f p5-modern/pom.xml -pl billing-integration -am test \
  -Dtest=ApprovedFinancePolicyTest -Dsurefire.failIfNoSpecifiedTests=false
Tests run: 25, Failures: 0, Errors: 0, Skipped: 0

P5_PROTOTYPE_STAGE=true mvn -o -B -f p5-modern/pom.xml verify
UI Kit 2 / 共享 11 / 集成 143 / 原型 48 = 204，0 fail / 0 error / 0 skip
```

## 7. 报表与历史影响

- 报表影响：销售成本、毛利、毛利率、商品/客户排行、库存周转、应收账龄与催收清单。
- 跨期：D-08 退货在退货过账期；D-09 退货冲减退货发生期；D-10 期间显式；
  D-11 起算/截止日显式；均不追溯重算已结期间。
- 历史重算：**不做**；如未来正式会计要求重算，需单独批准与审计方案。
- 正式会计验证仍需：科目映射、税额口径、期间结账、审计留痕、报表披露与
  真实样本对账。本隔离实现不替代这些验证。

## 8. 未做

- 未接入 `ReportGateway` 正式数据源或正式 Service/Repository。
- 未修改 `FinanceMetrics` 的 `FORMULA_TESTED` 默认状态。
- 未删除或改写迁移代码。
- 未读取真实账本、旧 MDB、`%LOCALAPPDATA%\Billing` 或发行物。
