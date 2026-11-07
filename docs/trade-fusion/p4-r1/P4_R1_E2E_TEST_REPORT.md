# P4_R1_E2E_TEST_REPORT

- 目标：登录 → 商贸工作台 → 建商品/供应商/仓库 → 采购订单 → 审核 → 入库 → 库存/成本/应付/事件
- 实际：**未执行完整 GUI E2E**
- 原因：基础资料写表单、采购订单/审核/入库页面未实现

## 已完成的服务/单元测试

- 身份绑定：4 项 PASS
- 基础资料 CRUD：2 项 PASS
- 既有采购/入库/成本/应付服务测试：未在本轮重跑定向，但全量回归将覆盖

## 未执行

| 流程 | 状态 |
|---|---|
| 流程 A 基础资料 GUI | NOT_VERIFIED |
| 流程 B 采购 GUI | NOT_VERIFIED |
| 流程 C 安全反例 GUI | NOT_VERIFIED |
| 部分收货 | NOT_VERIFIED |
| 超量/重复/停用供应商 | NOT_VERIFIED |
| 库存/成本/应付 GUI 核对 | NOT_VERIFIED |

## 结论

```text
服务层：已有
GUI E2E：NOT_VERIFIED
P4-R1-E：BLOCKED
```

不得用单元测试或 FXML 加载成功替代 GUI E2E。
