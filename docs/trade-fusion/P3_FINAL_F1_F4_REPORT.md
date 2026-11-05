# P3-FINAL F1-F4 实施报告 — 凭证生命周期、手工凭证、成本更正、政策边界

- 日期：2026-11-05
- 起点：`6e9f1ec` / schema v10 / 79 表 / 1117 tests
- 当前：schema v12 / 82 表 / 1125 tests
- 结论：**F1-F4 代码门禁通过；正式会计政策/税务/历史成本/法定报表仍未确认，P3 整体验收不通过。**

## 1. 门禁

```text
mvn -B clean verify
Tests run: 1125, Failures: 0, Errors: 0, Skipped: 2
BUILD SUCCESS
```

新增/定向：

- `TradeVoucherLifecycleTest` 6/6
- `TradeVoucherLifecycleMigrationTest` 1/1
- `TradeCostEngineTest` 11/11（含 FIFO 来源层替代、跨期更正）
- 既有 F2/F3/总账/关账/报表全部回归通过

## 2. V11：凭证生命周期

`biz_voucher` 受控重建，新增：

- 状态：`DRAFT / PENDING_APPROVAL / APPROVED / POSTED / REJECTED / REVERSED`
- 类型：`AUTO / MANUAL / OPENING / ADJUSTMENT`
- 工作流：`DIRECT / SEPARATION`
- 制单人、提交人/时间、审核人/时间、退回人/原因、过账人/时间
- 控制科目标记、原因、冲销关联
- `biz_voucher_status_history`
- `biz_voucher_attachment`（附件元数据接口）
- `biz_accounting_setting`（工作流模式、政策版本/状态）

行为：

- **DIRECT**：自动/手工凭证创建后直接过账，记录 `CREATE → POSTED` 历史；
- **SEPARATION**：自动凭证留在 DRAFT，必须提交；审核人不能是制单人；审核通过后才能过账；
- 支持退回、撤回、修改草稿、冲销；
- 已过账凭证不能修改；冲销生成反向凭证，原凭证在反向凭证过账后置 `REVERSED`；
- 历史 V10 POSTED 凭证迁移后：
  - 保持 POSTED；
  - `approved_by/submitted_at/submitted_by` 为空；
  - 状态历史 0 条；
  - **不伪造审核人和审核时间**（有迁移测试）。

## 3. F2：手工/期初/调整凭证

- 多借多贷、借贷平衡、科目有效性、期间 OPEN、凭证编号；
- 手工、期初、调整三种类型；
- 草稿修改只允许制单人、仅 DRAFT；
- 已过账自动凭证不能手工修改；
- 控制科目（1001/1002/1101/1201/1301/2001/2101）要求原因 + FUND/EXECUTE；
- 手工凭证只写总账，不修改库存数量、实际银行余额、核销事实；控制科目差异由总账对账暴露；
- 附件元数据接口；
- 审核/过账/冲销沿用 F1 生命周期；
- 权限、审计、幂等创建。

## 4. F3：成本复杂更正

- FIFO 来源采购层已被销售消耗时：
  - 不创建负数层；
  - 来源层可用部分按来源成本；
  - 不足部分按当前 FIFO 层逐层计价；
  - 成本分录记录 `cost_basis=CURRENT_FIFO` + `fallback_reason`；
  - 若当前层仍不足，整笔拒绝；
  - 测试：采购 A 2×5、B 10×7，销售 2 消耗 A，采购退货 2 从 A → 成本 1400（2×7），池/层守恒。
- 已结账期间成本差异：
  - 不允许改原期间；
  - 当前 OPEN 期间生成受控差额调整，原因保留来源期间；
  - 测试：2026-10 已关闭，2026-11 调整成功且池金额正确。
- 成本分录固化算法/版本/成本依据，不覆盖历史。
- 仍禁止负成本层；不足即失败。

## 5. F4：政策边界

- `TradeAccountingPolicyService` 三态：`TEST / MANAGEMENT / CONFIRMED`；
- 当前 `TEST_POLICY_V1 / TEST`；
- `requireConfirmedForStatutory()` 在非 CONFIRMED 时拒绝；
- 报表仍明确为 TEST_POLICY 通用报表，不冒充法定报表。

## 6. 明确未完成

1. 正式准则/地区、科目表、税务规则未确认；
2. 历史期初成本/余额、真实账套不可逆结转仍禁止；
3. FIFO 成本层“重建/重算版本”未实现；当前只做受控替代和原分录追溯；
4. 手工凭证控制科目的授权目前复用 FUND/EXECUTE + 原因，不是独立审批矩阵；
5. 手工凭证不能修改库存数量/银行实际余额，这是刻意限制；
6. 现金流量表仍只是现金/银行净变动；
7. 凭证附件只存元数据，不存文件内容；
8. UI、旧系统 ETL、正式发行未开始。

P3 整体验收仍被正式政策、历史证据、税务、法定报表和外部授权阻断。
