# P2-R-FINAL F3 / P3 准入测试报告

- 日期：2026-11-05
- 分支：`feature/trade-fusion`
- 起点：F2 检查点 `4b0e737`
- 结论：**F3 多事件与 P3 准入代码门禁通过**；P3 会计/成本/总账未开始，不能宣称复式会计完成。

## 1. 门禁结果

```text
mvn -B clean verify
Tests run: 1096, Failures: 0, Errors: 0, Skipped: 2
BUILD SUCCESS
```

F3 定向：

```text
TradeAccountingEventTest
Tests run: 7, Failures: 0, Errors: 0, Skipped: 0
```

F2 回归未退化：`TradeF2Test` 19、`TradeF2MigrationTest` 1、`TradePayableRefundTest` 4、
`TradeSchemaV3Test` 8，全部 PASS。

## 2. 覆盖明细

| 场景 | 断言 | 结果 |
| --- | --- | --- |
| 两行采购过账 | 生成 2 条事件；父事件=document.post 事件；金额/数量=行快照 | PASS |
| 退货过账 | `SALE_RETURN.line`；source document/line 指向原销售行 | PASS |
| 幂等重放 | 同键重放不新增事件；异键被状态机拒绝，事件数不变 | PASS |
| 撤销 | 2 条原事件 + 2 条 `.reversal`；`reversal_of_event_id` 指向原事件 | PASS |
| 过账原子性 | 预置第二行重复事件 → 过账失败；单据仍 APPROVED、库存未出、AR 未建、无部分事件 | PASS |
| 故障恢复 | 删除冲突事件后同幂等键重试成功；2 条事件/AR/库存正确 | PASS |
| 撤销契约 | 删除原事件后撤销被拒绝，单据保持 POSTED，不伪造撤销事件 | PASS |
| P3 准入 | 2 条 `biz_cost_pending` + 1 条 `biz_journal_pending` 保持 PENDING，无 READY | PASS |

## 3. 事务验证

- `TradeAccountingEventService` 自己使用 `TxManager.inTransaction`；被 `post`/`voidPosted`
  调用时复用外层事务；
- 事件唯一键 `(document, line, event_type, payload_version)` 是重复生成的第二道防线；
- 故障注入测试先提交一条冲突事件（模拟并发/历史脏数据），再执行过账；
  过账在第二行失败，第一行事件、库存、AR、单据状态全部回滚；
- 修复冲突后用同一幂等键重试成功，证明失败事务没有留下 PENDING 幂等记录。

## 4. 保护资产

F3 代码只写 `target/` 与测试临时目录；未打开真实家庭账本、`dist/`、`release-personal/`、
旧系统原件或远程仓库。最终复核结果见 `PROTECTED_ASSETS.md` 第 5.1 节。

## 5. 明确未完成

- P3 科目、借贷、成本、凭证、总账、试算平衡、期间结转；
- F3 历史单据事件 backfill；
- 事件消费/重放/失败重试服务；
- 商贸 UI、报表、旧系统迁移、正式发行替换；
- 因此 **P3 未开始，整个融合工程仍未完成**。
