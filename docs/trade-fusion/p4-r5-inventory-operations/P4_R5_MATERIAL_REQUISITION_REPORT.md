# P4_R5_MATERIAL_REQUISITION_REPORT

## 1. 实现

- 母单 `MATERIAL_ISSUE`，部门/项目/用途写入 `biz_document` 追加列。
- 发料：子 `OTHER_ISSUE` 从来源仓 OUT，按当前成本；进度 `issued_scaled`。
- 退料：子 `OTHER_RECEIPT` 回原仓，按原发料成本；进度 `returned_scaled`，不得超过已发料。
- 累计发料不得超过批准数量；全部发料后母单 POSTED。
- 不生成应收、销售收入或客户应收。

## 2. 测试

`InventoryOperationsTest.materialIssueAndReturn`：

```text
申请 4 → 发料 2 + 1 → 退料 1 → 发料 1
库存 20 → 18 → 19 → 18（数量）
超发/超退拒绝
母单 POSTED
```

通过。

## 3. GUI

- 库存 → 领料：新建申请、提交、审核、发料、退料。
- 表单包含部门/项目/用途。

## 4. 边界

- 退料成本按已发料平均单位成本，可能产生分币舍入；成本层未建立独立“退料层”。
- 未做领料 GUI E2E。
- 未生成正式会计凭证；只保留经营成本归集信息。
