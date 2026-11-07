# R5_POST_CUTOVER_TRANSACTION_TEST

- 环境：`target/r5-rehearsal/cutover/live.db`
- 测试单据：`R5-CUT-0001`，采购入库 1 单位 / 100.00
- 结论：**直接恢复 pre-cutover 会丢失新交易；导出+重放可恢复简单交易，但未产品化**

## 1. 结果

```text
切换后单据数        1
恢复 pre-cutover 后 0（丢失）
重放后              1
integrity_check     ok
库存                 +1（重放后）
```

## 2. 新交易内容

```text
类型：PURCHASE / PURCHASE_RECEIPT
单号：R5-CUT-0001
金额：100.00
数量：1
事件：347a4083-ceae-5e46-8cd5-a69f7a623858
```

## 3. 证明

- 备份恢复不能无声覆盖切换后新交易。
- 导出业务事件/单据后重放，可恢复简单采购入库。
- 未验证：销售、收款、付款、成本层、凭证、跨库家庭账本、并发写入。

## 4. 生产要求

- 新交易先冻结；
- 导出清单 + 幂等键；
- 冲突检测；
- 人工审批；
- 重放顺序：主数据→单据→库存→成本→往来→资金→凭证；
- 重放后再对账。

## 5. 结论

```text
简单重放：PASS（模拟）
生产级重放引擎：NOT_IMPLEMENTED
生产回滚：NOT_VERIFIED
```
