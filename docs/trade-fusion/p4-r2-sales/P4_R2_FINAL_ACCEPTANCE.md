# P4_R2_FINAL_ACCEPTANCE

- 日期：2026-11-07
- 分支：`feature/trade-fusion-p4-r1-closure`
- 起始 HEAD：`9fd3f39a8696e1ed2b1e45a2335c306d72d09ffc`
- 实现提交：`63ff8e9 feat(p4): add sales order fulfillment and receivable UI`
- 测试提交：`ed48517 test(p4): add sales and receivable lifecycle GUI coverage`
- 文档提交：`b01a0aa docs(p4): record sales vertical slice acceptance`
- Schema：V13 / 82 表（未升级）
- 全量回归：`1150 / 0 / 0 / 4`，BUILD SUCCESS，5:02
- 销售 GUI E2E：1/1 PASS，58.21 s
- 采购 GUI 回归：1/1 PASS，62.42 s
- 截图：51 张
- 独立 Mimosa：0 findings
- 保护资产：6/6 未变；旧原件 112/112；根日志未变

## 1. 逐项判定

| 验收项 | 结果 |
|---|---|
| 客户列表/详情/新增/编辑/停用/搜索 | PASS |
| 客户历史销售记录 | PASS |
| 停用客户后禁止新销售 | PASS |
| 商品/SKU/仓库/单位校验 | PASS |
| 销售订单创建 | PASS |
| 多明细 | PASS |
| 草稿编辑 | PASS |
| 订单详情 | PASS |
| 搜索/筛选 | PASS |
| 数据库分页 | PASS |
| 独立销售审核页 | PASS |
| 双 Billing 身份真实登录 | PASS |
| A 提交、B 审核 | PASS |
| A 自审拒绝 | PASS |
| 退回修改 | PASS（Service + UI 入口） |
| 三次部分出库 | PASS（GUI + Service） |
| 未审核/零/负数/超量/跨订单行 | PASS |
| 停用 SKU/库存不足 | PASS |
| 重复出库幂等 | PASS |
| 并发出库 | PASS（两线程） |
| 出库事务回滚 | PASS |
| 库存扣减 | PASS |
| 成本结转 | PASS |
| 应收生成时点 | PASS（出库过账） |
| 三张分批应收 | PASS |
| 两次收款 | PASS（GUI + Service） |
| 部分核销 | PASS |
| 一笔收款多应收 | PASS |
| 一张应收多次收款 | PASS |
| 超额/跨客户/负数核销 | PASS（拒绝） |
| 并发核销 | PASS |
| 资金/应收/收款一致 | PASS |
| 真实 JavaFX 窗口 | PASS |
| 截图 | PASS（51） |
| 视觉矩阵 | PASS（销售订单 8 张） |
| 全量回归 | PASS |
| 采购回归 | PASS |
| 独立安全扫描 | PASS（0） |
| 保护资产 | PASS |

## 2. 关键业务结果

```text
销售订单：SO-202611-00001
SKU-A：10 × 10.00 = 100.00
SKU-B：20 × 12.00 = 240.00
订单金额：340.00
状态：COMPLETED

出库：
SS-202611-00001：3/5，应收 90.00
SS-202611-00002：4/10，应收 160.00
SS-202611-00003：3/5，应收 90.00

库存：SKU-A 10，SKU-B 10
成本：出库 50.00 + 140.00；剩余池 50.00 + 70.00
应收：340.00 -> 收款 200.00 + 140.00 -> 核销 340.00 -> 0.00
资金账户净额：340.00
收款：2 张，均 ALLOCATED
提交人：A（商贸用户 1）
审核人：B（商贸用户 2）
```

## 3. 证据

- `P4_R2_GUI_E2E_REPORT.md`
- `P4_R2_SCREENSHOT_INDEX.md`
- `P4_R2_TEST_REPORT.md`
- `P4_R2_SECURITY_REVIEW.md`
- `P4_R2_ASSET_AUDIT.md`
- `P4_R2_OPEN_ISSUES.md`

## 4. 明确边界

1. GUI E2E 是 JavaFX 控件级自动化，不是 OS 鼠标/人工点击。
2. 正常 `mvn verify` 跳过两个 GUI 测试；两个方法均已单独执行并通过。
3. OS 级 125%/150% DPI 未切换；使用根字号缩放。
4. 销售视觉矩阵只覆盖销售订单页。
5. 销售退回的 GUI 主链路未执行；Service 测试覆盖。
6. 收款方式使用资金账户类型；收款备注存审计摘要。
7. 退款、冲正、付款撤销、正式凭证/税务/报表不在本轮范围。
8. Git Hook 返回 `scanner_enobufs`，未获得完整 Hook 结论；独立 Mimosa 为 0 findings。

## 5. 最终状态

```text
P4-R2-SALES-VERTICAL-SLICE：PASS
```

更精确：

```text
销售订单 GUI：PASS
销售双身份审核：PASS
三次部分出库：PASS
库存/成本：PASS
应收生成：PASS
收款/核销：PASS
重新登录持久化：PASS
采购回归：PASS
GUI 证据级别：控件级自动化；人工点击 NOT_PERFORMED
```
