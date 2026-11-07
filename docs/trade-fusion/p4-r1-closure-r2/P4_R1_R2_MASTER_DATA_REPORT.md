# P4_R1_R2_MASTER_DATA_REPORT

## 1. 已实现能力

### 商品与 SKU

- 商品列表、搜索、详情。
- 商品编辑：编码、名称、税率、备注。
- 商品停用/启用。
- SKU 列表、搜索、详情。
- SKU 编辑：编码、规格。
- SKU 停用/启用。
- 商品详情展示关联 SKU。

### 供应商/客户

- 列表、搜索、详情。
- 供应商/客户角色展示。
- 编辑编码、名称、联系人、电话、地址、税号。
- 停用/启用。
- 详情页展示最近采购订单。
- 新建时支持 `BOTH`，实际写入 `SUPPLIER` 与 `CUSTOMER` 两个角色。

### 仓库

- 列表、搜索、详情。
- 编辑编码、名称、地址、负责人、电话。
- 停用/启用。

### 计量单位

- 列表、搜索、详情。
- 编辑编码、名称、小数位。
- 停用/启用。

## 2. 业务规则

- 编码重复在 Service 层拒绝；数据库唯一约束仍是第二道防线。
- 停用不是删除：历史订单、SKU、库存、成本仍按原 ID 读取。
- 停用商品或 SKU 后，新采购订单不能选择。
- 停用仓库、供应商、单位后，新订单不能使用。
- 已有订单仍可查看历史商品/SKU，不会因停用而丢失。
- 所有写操作经 `TradeMasterDataService`，Controller 不写 SQL。

## 3. 代码位置

```text
TradeMasterDataRepository
  findGoodsById / findSkuById / findPartyById / findUnitById / findWarehouseById
  listSkusByGoods
  updateGoods / updateSku / updateParty / updateUnit / updateWarehouse
  setGoodsStatus / setSkuStatus / setPartyStatus / setUnitStatus / setWarehouseStatus

TradeMasterDataService
  update* / set*Status / units
  BOTH 角色展开

TradeWorkbenchController
  商品 / SKU / 供应商客户 / 仓库 / 计量单位 五个页签
  搜索、详情、编辑、启用/停用
```

## 4. 验证

### 自动化测试

`TradeMasterDataLifecycleTest`：2/2 通过。

覆盖：

- 单位、商品、SKU、供应商、仓库编辑。
- 重复编码拒绝。
- 商品/SKU/供应商/仓库/单位停用。
- 停用后不物理删除。
- 停用商品/SKU 后新采购被拒绝。
- 重新启用后可再次采购。
- 历史订单行仍可读取。

### GUI E2E

真实 JavaFX 窗口完成：

- 新增单位。
- 编辑单位名称并持久化。
- 新增两个商品与 SKU。
- 商品编辑对话框、商品详情对话框。
- 新增供应商，打开供应商详情与历史采购。
- 新增仓库，打开仓库详情。
- 商品停用确认、停用后列表状态、再启用。

截图见 `P4_R1_R2_SCREENSHOT_INDEX.md`。

## 5. 未覆盖与限制

- 供应商/仓库/单位编辑的 GUI 全链路未逐一执行；Service 测试已覆盖，界面按钮与对话框已实现。
- 主数据分页未实现；主数据使用本地过滤（数据量小）。采购订单分页是数据库分页。
- 没有物理删除入口，这是刻意设计。

## 6. 结论

```text
商品/SKU 详情、编辑、停用：PASS
供应商详情、编辑、停用、历史采购：PASS
仓库详情、编辑、停用：PASS
单位详情、编辑、停用：PASS
历史引用保护：PASS
GUI 基础资料管理：PASS（未覆盖的编辑对话框见开放项）
```
