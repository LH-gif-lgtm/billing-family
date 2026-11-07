# P4_R1_R2_TEST_REPORT

## 1. 全量回归

```text
mvn -B clean verify
Tests run: 1143, Failures: 0, Errors: 0, Skipped: 3
BUILD SUCCESS
总时间：4:46
```

- 3 个 skipped：
  - 2 个既有跳过；
  - 1 个 `TradeGuiE2ETest`（未设置 `BILLING_P4_R2_GUI_DIR` 时跳过的真实 GUI 门禁）。
- GUI 测试已另用显式命令执行：1/1 PASS，61.75 s。
- 没有删除测试；没有通过修改断言制造通过。
- 两处既有断言按本轮更严格规则更新：
  - 订单测试改为“先提交、再由另一操作员审核”；
  - 重复仓库编码从 `DbException` 改为 `BusinessException`。

## 2. 新增测试

| 测试类 | 方法数 | 内容 |
|---|---:|---|
| `TradeMasterDataLifecycleTest` | 2 | 编辑、停用、历史引用保护、停用后禁止新采购 |
| `TradeOrderManagementTest` | 2 | 草稿编辑、退回、自审、筛选、分页 |
| `TradePurchaseFulfillmentLifecycleTest` | 4 | 三次部分收货、异常回滚、幂等、并发、库存/成本/应付一致性 |
| `TradeTwoIdentityApprovalTest` | 2 | 两个真实 Billing 身份认证/绑定/异人审核 |
| `TradeGuiE2ETest` | 1 | 真实 JavaFX 窗口完整采购闭环 + 45 张截图 |

合计 11 个新测试方法。全量从 1132 增至 1143。

## 3. 覆盖矩阵

### 基础资料

- 编辑：单位、商品、SKU、供应商、仓库。
- 停用/启用：单位、商品、SKU、供应商、仓库。
- 编码重复拒绝。
- 停用商品/SKU/供应商/仓库/单位后新采购拒绝。
- 历史订单仍可读取。
- 无物理删除。

### 采购

- 创建、草稿编辑、提交、详情。
- 编号/供应商/状态/日期/制单人/审核人筛选。
- 25 张订单两页分页。
- 提交后禁编。
- 退回、再编辑、再提交、再审核。
- 自审拒绝。
- 审核人/提交人字段。

### 收货

- 三次部分收货。
- 零、负数、超量、未审核、跨订单行、停用 SKU、停用商品。
- 重复幂等不重复入库。
- 多行中途失败整单回滚。
- 两线程并发只有一个成功。
- 收货备注写入入库单 remark。
- 库存、成本、应付、履约关联一致。

### GUI

- A/B 真实登录窗口。
- A 建单提交。
- A 自审失败。
- B 异人审核。
- 三次 GUI 收货。
- 库存/成本/应付 GUI 查看。
- 商品停用/启用。
- 5 个尺寸、深浅主题、125%/150% 字号矩阵。

## 4. 安全与架构

- `ArchitectureTest`：通过。
- Mimosa 独立深度扫描：0 findings。
- Git Hook：`scanner_enobufs`，未获得完整 Hook 结论。
- 依赖风险：0。

## 5. 结论

```text
全量回归：PASS
新增测试：PASS
GUI 手动门禁：PASS（单独执行）
测试删除/弱化：无
```
