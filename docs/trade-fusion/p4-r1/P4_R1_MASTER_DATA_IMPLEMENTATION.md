# P4_R1_MASTER_DATA_IMPLEMENTATION

## 已实现（服务层）

`TradeMasterDataService` 新增：

| 方法 | 内容 | 事务/审计 |
|---|---|---|
| `createUnit` | 单位编码/名称/小数位 | 同事务 + 审计 |
| `createGoods` | 商品 + SKU + 基础单位 + 条码 | 同事务 + 审计 |
| `createParty` | 客户/供应商 + 角色 | 同事务 + 审计 |
| `createFundAccount` | 资金账户 | 同事务 + 审计 |
| `createWarehouse` | 已有 | 同事务 + 审计 |

## 规则

- 商品/单位/往来/账户编码重复 → `BusinessException`，事务回滚。
- 商品创建 1:1 生成 SKU，SKU 编码=商品编码。
- 条码可选；有值时写默认条码。
- 往来单位必须指定 `CUSTOMER` 或 `SUPPLIER`。
- 单位修改不会改历史单据（历史单据保存 unit_id/换算快照）。

## 测试

`TradeMasterDataCrudTest`：

```text
创建单位/商品/SKU/供应商/仓库        PASS
重复商品编码失败且无半条 SKU         PASS
```

## UI 状态

工作台“基础资料”Tab 仍是只读列表。  
**新增/编辑/停用表单未实现**，因此 P4-R1-B 不能标 PASS。

```text
服务层 CRUD：PASS
UI CRUD：NOT_IMPLEMENTED
P4-R1-B：PARTIAL
```
