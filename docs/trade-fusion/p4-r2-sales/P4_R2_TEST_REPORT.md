# P4_R2_TEST_REPORT

## 1. 全量回归

```text
mvn -B clean verify
Tests run: 1150, Failures: 0, Errors: 0, Skipped: 4
BUILD SUCCESS
总时间: 5:02
```

4 个 skipped：

- 2 个既有跳过；
- 采购 GUI E2E（未设置 env）；
- 销售 GUI E2E（未设置 env）。

两个 GUI 方法均已单独执行：

```text
采购：1/1 PASS，62.42 s
销售：1/1 PASS，58.21 s
```

## 2. 新增测试

| 测试类 | 方法数 | 内容 |
|---|---:|---|
| `SalesOrderManagementTest` | 1 | 草稿、退回、自审、异人审核、筛选、分页、停用客户 |
| `SalesFulfillmentLifecycleTest` | 3 | 三次出库、异常、幂等、并发、库存/成本/应收 |
| `ReceiptAllocationTest` | 2 | 两次收款、多应收核销、跨客户、并发、资金一致性 |
| `TradeGuiE2ETest` 销售方法 | 1 | 真实 JavaFX 双身份销售闭环 |

新增 6 个 Service 测试方法 + 1 个 GUI 方法。

全量从 1143 增至 1150。

## 3. 覆盖矩阵

### 销售订单

- 创建、草稿编辑、提交、详情。
- 编号/客户/状态/日期/制单人/审核人筛选。
- 25 张订单 20+5 分页。
- 退回、再编辑、再提交。
- 自审拒绝。
- 第二身份审核。
- 停用客户拒绝新订单。
- 历史订单保留。

### 销售出库

- 三次部分出库。
- 未审核、零、负数、超量、跨订单行。
- 停用 SKU、库存不足。
- 多行中途失败回滚。
- 重复幂等键。
- 两线程并发。
- 库存、成本、应收、履约关联一致。

### 应收/收款/核销

- 出库过账生成应收。
- 三次出库三张应收。
- 两次收款。
- 部分核销。
- 一笔收款核销多张应收。
- 一张应收多次收款。
- 超额、零、负数、跨客户拒绝。
- 并发核销。
- 资金净额、应收余额、未分配收款一致。
- 收款备注审计。

### GUI

- A/B 真实登录窗口。
- A 创建提交自审失败。
- B 异人审核。
- 三次出库。
- 库存/成本/应收查看。
- 两次收款、四次核销。
- 重新登录持久化。
- 销售视觉矩阵 8 张。

## 4. 采购回归

销售改动后重新执行采购 GUI E2E：

```text
Tests run: 1, Failures: 0, Errors: 0, Skipped: 0
Time elapsed: 62.42 s
```

采购闭环测试全部继续通过。

## 5. 安全与架构

- `ArchitectureTest`：通过。
- Mimosa 独立深度扫描：0 findings。
- 依赖风险：0。
- Git Hook：提交前返回 `scanner_enobufs`，未获得完整 Hook 结论，不宣称 Hook 通过。

## 6. 结论

```text
全量回归：PASS
新增 Service 测试：PASS
销售 GUI 手动门禁：PASS（单独执行）
采购 GUI 回归：PASS
测试删除/弱化：无
```
