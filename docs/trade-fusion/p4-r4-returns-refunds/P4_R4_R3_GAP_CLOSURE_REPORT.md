# P4_R4_R3_GAP_CLOSURE_REPORT

## 1. 客户收款列表数据库分页

- 页面：`往来资金 → 收款`。
- 查询：`TradeSettlementService.searchPayments/countPayments`，SQL `LIMIT/OFFSET`，绑定参数。
- 测试：`ReceiptAllocationTest.receiptListUsesDatabasePagination` 插入 25 笔收款；偏移 0 返回 20，偏移 20 返回 5。
- 结论：PASS（Service + DB 分页）。GUI 只做了控件接线，未用 25 笔数据点击下一页。

## 2. AP/AR/付款/资金/往来 GUI 分页

| 页面 | 状态 | 证据 |
|---|---|---|
| 应付 | PASS（R3 已落 DB 分页） | `P4_R3_AP_MANAGEMENT_REPORT` |
| 应收 | PASS（R3 已落 DB 分页） | `P4_R3_AR_INTEGRATION_REPORT` |
| 付款 | PASS（R3 已落 DB 分页） | `P4_R3_SUPPLIER_PAYMENT_REPORT` |
| 资金流水 | PASS（R3 统一 CTE + 分页） | `P4_R3_FUND_CENTER_REPORT` |
| 往来中心 | PASS（R3） | `P4_R3_PARTY_CENTER_REPORT` |
| 收款列表 | PASS（本阶段新增 DB 分页） | 本文第 1 节 |
| 退货/退款列表 | PASS（本阶段新增 DB 分页） | `TradeWorkbenchController.returnTab/refundTab` |

真实 GUI 点击“下一页”的大数据验收：`NOT_VERIFIED`。R3/R4 的 GUI 页数据量不足 20 行；Service 已覆盖 25 笔收款。

## 3. 来源链追踪

- 退货单保存 `source_document_id`；退货行保存 `source_line_id`。
- 过账前校验来源行属于来源单据，并累计 `postedReturnedQuantity`。
- 页面和详情显示“来源单据”。
- 采购订单 → 入库 → 应付 → 付款 → 核销的完整链：R3 已覆盖入库/应付/付款/核销；R4 未重新跑“订单关联入库”的 GUI 链，`NOT_VERIFIED`。

## 4. 金额右对齐

- R4 退货列表“金额”、退款列表“退款义务/已退款/未退款”使用 `moneyColumn`，`CENTER-RIGHT`。
- 其他历史页面金额列未全部改造；全系统右对齐：`PARTIAL`。

## 5. 125%/150% 与深色矩阵

- 生成 16 张 R4 矩阵截图：5 个分辨率浅色/深色，1280/1920 浅色 125%/150%，1440 深色 125%/150%。
- 1920×1080、125%/150% 可用；1280×720 与 1440×900 在 150% 下需要纵向滚动，部分卡片文字截断。
- 结论：`PARTIAL`，详见 `P4_R4_OPEN_ISSUES.md`。

## 6. 1000 笔资金流水 GUI 首开与内存

`NOT_VERIFIED`。本阶段没有新增 1000 行 GUI 性能测试，也没有 JVM 堆内存测量。R3 已有 5000 应收/5000 应付/1000 资金流水分页 Service 基线（5/3/2 ms）。
