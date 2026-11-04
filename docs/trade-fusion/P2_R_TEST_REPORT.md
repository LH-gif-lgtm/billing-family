# P2-R TEST REPORT — 反向业务、应付付款、退款与事件契约

- 日期：2026-11-04
- 起点：`4cc2d25`（schema v4 / 50 表 / 1057 tests）
- 结果：**R1 退款/反向与 R2 应付/付款通过本地测试；R3 订单与 R4 库存特殊单据未完成，P2-R 未整体验收**
- 分支：`feature/trade-fusion`

## 1. 最终全量回归

```text
mvn -B clean verify
Tests run: 1062, Failures: 0, Errors: 0, Skipped: 2
BUILD SUCCESS
Total time: 03:23 min
```

- Schema：**v5**，总表 **56**（V4 50 + V5 6）；
- 新增/扩展测试：**5 项**（退款/应付 4 + schema 1）；
- `target/billing.jar` SHA-256：`39aed89e77cf9fb4f39c8753af0fc77780229ceaba0cf4c06735faa1f0103a73`。

## 2. R1 反向业务/退款

已实现：

- 销售退货不再一律直接冲减应收：
  - 计算新原额/新已收额；
  - 多收部分生成 `biz_refund` PENDING 退款义务；
  - 未多收时只调整应收。
- 退款执行独立于退货：
  - `biz_refund_fund_ledger` 写资金 OUT；
  - 支持部分退款、全额退款；
  - 退款金额超过可退余额拒绝；
  - 重复退款/超额退款拒绝；
  - 退款失败整体回滚。
- 采购撤销同步撤销未付款应付（`biz_payable.status=VOID`），保留原额供审计；
- 采购退货冲减未付款应付；
- 采购退货撤销恢复应付；
- 已付款采购退货直接冲减被拒绝（需退款/冲正流程）。

## 3. R2 应付/付款

新增：

- `biz_payable`：采购应付，`document_id UNIQUE`；
- `biz_disbursement`：供应商付款；
- `biz_payable_allocation`：付款→应付分配，`UNIQUE(disbursement,payable)`；
- `biz_disbursement_fund_ledger`：付款资金 OUT。

已验证：

- 采购过账生成唯一应付；
- 部分付款/全额付款；
- 付款未分配余额；
- 核销不超付款未分配额/应付余额；
- 重复核销唯一约束拦截；
- 超额核销拒绝；
- 采购退货调整未付款应付；
- 已付款应付直接退货拒绝。

**未实现**：预付款自动分配到未来采购、人工应收应付抵销、付款撤销/冲正。

## 4. P3 事件契约

`biz_business_event` 追加：

- `payload_version`（默认 1）；
- `source_document_id`、`source_line_id`；
- `cost_status`、`journal_status`（默认 PENDING）；
- `reversal_of_event_id`；
- `event_payload`。

过账事件写入版本化 payload 与来源单据；成本/制证保持 PENDING，不伪造正式成本/凭证。

**限制**：当前一个过账事件覆盖整张单据；P3 若需按行多事件，需进一步拆分。事件契约字段已具备，但完整多事件模型未完成。

## 5. 测试覆盖

| 测试 | 数量 | 结果 |
| --- | ---: | --- |
| `TradePayableRefundTest` | 4 | 4/4 PASS |
| `TradeBusinessFlowTest` | 10 | 10/10 PASS |
| `TradeSchemaV3Test`（V2/V3/V4→V5） | 8 | 8/8 PASS |
| 既有 Billing + P2 核心回归 | 1057 | 0 failures/errors |

> 最终 1062 = P2 核心 1057 + 本轮新增/扩展 5 项。

## 6. 2 项 skipped

- `BackupPathMigrationReconciliationTest.t12ExternalSymbolicLinkWithMatchingShaIsRejected`
- `BackupPathMigrationReconciliationTest.t12InternalSymbolicLinkWithMatchingShaIsRejected`

原因：当前 Windows 权限/文件系统无法创建符号链接。应在支持环境补测，不能视为通过。

## 7. 明确未完成

- 采购订单/销售订单与入库/出库拆分；
- 部分收货/发货、订单关闭；
- 调拨、盘点、报损报溢、其他收发货、领料、调价；
- 预付款自动分配到未来应付、预收款自动分配到未来应收；
- 人工应收应付抵销；
- 付款撤销/冲正、退款撤销；
- 已付款采购退货退款；
- FIFO/移动加权成本、销售毛利；
- 正式会计凭证/总账/期间；
- 商贸 UI/报表/迁移/安装交付。

P2-R 整体验收**未通过**，因为 R3/R4 仍是明确缺口。

## 8. 已验证不变量

- 退货与退款分离；
- 退款不重复冲减收入；
- 退款/付款金额受可退/未分配余额约束；
- 已过账原记录保留；
- 采购撤销同步撤销未付款应付；
- 应付/应收核销不超额；
- 未分配收款/付款可保留；
- 过账/退款/付款均使用事务 + 幂等；
- 权限在 Service 层强制；
- 成本/制证未完成只保留 PENDING。
